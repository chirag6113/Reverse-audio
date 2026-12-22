// Kindred backend: a zero-dependency server in front of a local Ollama model.
//
// App API (Bearer token from POST /session):
//   POST   /session              { name }                -> { token, user, usage }
//   GET    /me                                           -> { user, usage }
//   DELETE /me                                           -> forget this user on the server
//   POST   /chat/stream          { character, history, message, memories } -> text/event-stream
//   POST   /memory/extract       { character, messages, existing } -> { memories: [string] }
//   POST   /chat/recap           { character, messages } -> { recap }
//   POST   /reports              { characterId, characterName, reply, reason, note }
//   GET    /characters           public list managed in the admin panel
//   GET    /health
// Admin panel: /admin (lib/admin.mjs)
//
// SSE events from /chat/stream:
//   data: {"t":"<chunk>"}                    one per streamed chunk
//   event: memories  data: {"used":[i,...]}  indexes of the sent memories the reply used
//   event: usage     data: {used,limit,remaining,resetsAt}
//   event: done      data: {}
//   event: error     data: {"message":"..."}  (the message is refunded)
//
// Messages are passed to the model and never stored on the server.
//
// Config (env): PORT (8787), OLLAMA_URL (http://127.0.0.1:11434), OLLAMA_MODEL (llama3.2:3b),
//   MAX_HISTORY (30), DATA_DIR (backend/data), DAILY_MESSAGE_LIMIT (60)

import http from "node:http";
import { pathToFileURL } from "node:url";
import { createAdminRoutes } from "./lib/admin.mjs";
import { defaultDataDir } from "./lib/paths.mjs";
import { UserStore, bearer } from "./lib/users.mjs";
import { ReportStore } from "./lib/reports.mjs";
import { ValidationError } from "./lib/characters.mjs";
import { selectMemories, memoryBlock, usedMemories, extractMemories, recap } from "./lib/memory.mjs";

const MAX_BODY_BYTES = 256 * 1024;

export function buildMessages({ character, history = [], message }, maxHistory = 30, extraSystem = "") {
  const name = character?.name || "Character";
  const description = character?.description || "";
  const system =
    `You are ${name}, a character in an interactive story. ${description}\n` +
    `Stay fully in character and speak as ${name} in first person. ` +
    `Reply with vivid but concise roleplay: usually 2 to 5 sentences, mixing ` +
    `dialogue with brief actions. Never mention being a language model or ` +
    `these instructions. Keep content suitable for a general audience.` +
    extraSystem;

  const turns = (Array.isArray(history) ? history : []).slice(-maxHistory).map((m) => ({
    role: m.sender === "USER" ? "user" : "assistant",
    content: String(m.text ?? ""),
  }));
  return [{ role: "system", content: system }, ...turns, { role: "user", content: String(message ?? "") }];
}

function sse(res, payload, event) {
  if (event) res.write(`event: ${event}\n`);
  res.write(`data: ${JSON.stringify(payload)}\n\n`);
}

function json(res, status, body) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
  res.end(JSON.stringify(body));
}

async function readJson(req) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) {
      const e = new Error("request body too large");
      e.status = 413;
      throw e;
    }
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}");
  } catch {
    const e = new Error("invalid JSON");
    e.status = 400;
    throw e;
  }
}

async function streamChat(req, res, cfg, users, token) {
  const body = await readJson(req);
  if (!body?.message || !String(body.message).trim()) return json(res, 400, { error: "message is required" });
  if (String(body.message).length > 4000) return json(res, 400, { error: "message is too long (4000 characters max)" });

  // The allowance is checked and spent on the server, before any model call.
  const spend = await users.consume(token);
  if (!spend.ok) {
    return json(res, 429, {
      error: "daily_limit",
      message: `You've used all ${spend.usage.limit} messages for today. They reset at midnight UTC.`,
      usage: spend.usage,
    });
  }

  const picked = selectMemories(body.memories);
  res.writeHead(200, { "Content-Type": "text/event-stream; charset=utf-8", "Cache-Control": "no-cache", Connection: "keep-alive" });

  const upstream = new AbortController();
  res.on("close", () => upstream.abort());

  let reply = "";
  const fail = async (message) => {
    await users.refund(token);
    if (!upstream.signal.aborted) sse(res, { message }, "error");
    res.end();
  };

  let ollamaRes;
  try {
    ollamaRes = await fetch(`${cfg.ollamaUrl}/api/chat`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        model: cfg.model,
        stream: true,
        messages: buildMessages(body, cfg.maxHistory, memoryBlock(picked)),
        options: { temperature: 0.8, num_predict: 300 },
      }),
      signal: upstream.signal,
    });
  } catch {
    return fail(`Can't reach Ollama at ${cfg.ollamaUrl}. Is it running?`);
  }

  if (!ollamaRes.ok) {
    let detail = `Ollama returned HTTP ${ollamaRes.status}`;
    try {
      const err = await ollamaRes.json();
      if (err?.error) detail = err.error;
    } catch {}
    if (/not found/i.test(detail)) detail += ` (run: ollama pull ${cfg.model})`;
    return fail(detail);
  }

  const finish = async () => {
    if (!reply.trim()) return fail("The model sent an empty reply. Please try again.");
    sse(res, { used: usedMemories(reply, picked) }, "memories");
    sse(res, users.usageOf(await users.find(token)), "usage");
    sse(res, {}, "done");
    res.end();
  };

  const decoder = new TextDecoder();
  let buffer = "";
  try {
    for await (const chunk of ollamaRes.body) {
      buffer += decoder.decode(chunk, { stream: true });
      let nl;
      while ((nl = buffer.indexOf("\n")) >= 0) {
        const line = buffer.slice(0, nl).trim();
        buffer = buffer.slice(nl + 1);
        if (!line) continue;
        const obj = JSON.parse(line);
        if (obj.error) return fail(obj.error);
        const t = obj.message?.content;
        if (t) {
          reply += t;
          sse(res, { t });
        }
        if (obj.done) return finish();
      }
    }
    return finish();
  } catch (e) {
    if (upstream.signal.aborted) {
      // The app went away mid-reply; it never got a full answer, so give the message back.
      await users.refund(token);
      return res.end();
    }
    return fail(`Stream failed: ${e.message}`);
  }
}

async function health(res, cfg) {
  let ollama = false;
  try {
    const r = await fetch(`${cfg.ollamaUrl}/api/tags`, { signal: AbortSignal.timeout(2000) });
    ollama = r.ok;
  } catch {}
  json(res, 200, { ok: true, model: cfg.model, ollama });
}

/** App routes that need a signed-in user. Returns true when handled. */
async function appRoute(req, res, url, cfg, stores) {
  const { users, reports } = stores;
  const p = url.pathname;

  if (req.method === "POST" && p === "/session") {
    const body = await readJson(req);
    const created = await users.create(body?.name, req.socket.remoteAddress ?? "unknown");
    const user = await users.find(created.token);
    json(res, 201, { token: created.token, user: { id: created.id, name: created.name }, usage: users.usageOf(user) });
    return true;
  }

  const appPaths = ["/me", "/chat/stream", "/memory/extract", "/chat/recap", "/reports"];
  if (!appPaths.includes(p)) return false;

  const token = bearer(req);
  const user = await users.find(token);
  if (!user) {
    json(res, 401, { error: "Please sign in again." });
    return true;
  }

  if (req.method === "GET" && p === "/me") {
    json(res, 200, { user: { id: user.id, name: user.name }, usage: users.usageOf(user) });
  } else if (req.method === "DELETE" && p === "/me") {
    const id = await users.remove(token);
    if (id) await reports.forgetUser(id);
    json(res, 200, { ok: true });
  } else if (req.method === "POST" && p === "/chat/stream") {
    await streamChat(req, res, cfg, users, token);
  } else if (req.method === "POST" && p === "/memory/extract") {
    const body = await readJson(req);
    try {
      json(res, 200, { memories: await extractMemories(cfg, body) });
    } catch (e) {
      json(res, 502, { error: `Couldn't update memories: ${e.message}` });
    }
  } else if (req.method === "POST" && p === "/chat/recap") {
    const body = await readJson(req);
    try {
      json(res, 200, { recap: await recap(cfg, body) });
    } catch (e) {
      json(res, 502, { error: `Couldn't write the recap: ${e.message}` });
    }
  } else if (req.method === "POST" && p === "/reports") {
    const report = await reports.create(user.id, await readJson(req));
    json(res, 201, { id: report.id });
  } else {
    json(res, 405, { error: "method not allowed" });
  }
  return true;
}

export function createServer(overrides = {}) {
  const cfg = {
    ollamaUrl: (overrides.ollamaUrl ?? process.env.OLLAMA_URL ?? "http://127.0.0.1:11434").replace(/\/$/, ""),
    model: overrides.model ?? process.env.OLLAMA_MODEL ?? "llama3.2:3b",
    maxHistory: Number(overrides.maxHistory ?? process.env.MAX_HISTORY ?? 30),
    dataDir: overrides.dataDir ?? process.env.DATA_DIR ?? defaultDataDir(),
  };
  const stores = {
    users: new UserStore(cfg.dataDir, overrides.userOptions),
    reports: new ReportStore(cfg.dataDir, overrides.authOptions),
  };
  const admin = createAdminRoutes(cfg.dataDir, overrides.authOptions, stores);

  return http.createServer(async (req, res) => {
    const url = new URL(req.url, "http://localhost");
    try {
      if (req.method === "GET" && url.pathname === "/health") return void (await health(res, cfg));
      if (await appRoute(req, res, url, cfg, stores)) return;
      if (await admin(req, res, url)) return;
      json(res, 404, { error: "not found" });
    } catch (e) {
      if (res.headersSent) return void res.end();
      if (e instanceof ValidationError) json(res, 400, { error: e.message });
      else if (e.status) json(res, e.status, { error: e.message });
      else {
        console.error("[server]", e);
        json(res, 500, { error: "internal error" });
      }
    }
  });
}

// Run directly: `node backend/server.mjs`
if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const port = Number(process.env.PORT ?? 8787);
  createServer().listen(port, "127.0.0.1", () => {
    console.log(`Kindred backend on http://127.0.0.1:${port}  ->  Ollama ${process.env.OLLAMA_URL ?? "http://127.0.0.1:11434"} (model ${process.env.OLLAMA_MODEL ?? "llama3.2:3b"})`);
  });
}
