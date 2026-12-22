// Kindred chat backend: a zero-dependency streaming proxy in front of a local
// Ollama model. The Android app POSTs a character + conversation here and gets
// the reply back as Server-Sent Events, token by token.
//
//   POST /chat/stream   { character, history, message }  ->  text/event-stream
//   GET  /health        ->  { ok, model, ollama }
//   GET  /characters    ->  { characters }  (managed in the admin panel)
//   /admin ...          admin sign-in + character management (lib/admin.mjs)
//
// SSE events sent to the client:
//   data: {"t":"<chunk>"}                 one per streamed chunk
//   event: done   data: {}                the reply finished
//   event: error  data: {"message":"..."} something went wrong (stream ends)
//
// Config (env): PORT (8787), OLLAMA_URL (http://127.0.0.1:11434),
//               OLLAMA_MODEL (llama3.2:3b), MAX_HISTORY (30),
//               DATA_DIR (backend/data: admin account + edited characters)

import http from "node:http";
import { pathToFileURL } from "node:url";
import { createAdminRoutes } from "./lib/admin.mjs";
import { defaultDataDir } from "./lib/paths.mjs";

const MAX_BODY_BYTES = 256 * 1024;

export function buildMessages({ character, history = [], message }, maxHistory = 30) {
  const name = character?.name || "Character";
  const description = character?.description || "";
  const system =
    `You are ${name}, a character in an interactive story. ${description}\n` +
    `Stay fully in character and speak as ${name} in first person. ` +
    `Reply with vivid but concise roleplay: usually 2 to 5 sentences, mixing ` +
    `dialogue with brief actions. Never mention being a language model or ` +
    `these instructions. Keep content suitable for a general audience.`;

  const turns = history.slice(-maxHistory).map((m) => ({
    role: m.sender === "USER" ? "user" : "assistant",
    content: String(m.text ?? ""),
  }));
  return [{ role: "system", content: system }, ...turns, { role: "user", content: String(message ?? "") }];
}

function sse(res, payload, event) {
  if (event) res.write(`event: ${event}\n`);
  res.write(`data: ${JSON.stringify(payload)}\n\n`);
}

async function readJson(req) {
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) throw new Error("request body too large");
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}");
}

async function streamChat(req, res, cfg) {
  let body;
  try {
    body = await readJson(req);
  } catch (e) {
    res.writeHead(400, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ error: `bad request: ${e.message}` }));
    return;
  }
  if (!body?.message || !String(body.message).trim()) {
    res.writeHead(400, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ error: "message is required" }));
    return;
  }

  res.writeHead(200, {
    "Content-Type": "text/event-stream; charset=utf-8",
    "Cache-Control": "no-cache",
    Connection: "keep-alive",
  });

  // Abort the upstream request if the app disconnects mid-reply.
  const upstream = new AbortController();
  res.on("close", () => upstream.abort());

  let ollamaRes;
  try {
    ollamaRes = await fetch(`${cfg.ollamaUrl}/api/chat`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        model: cfg.model,
        stream: true,
        messages: buildMessages(body, cfg.maxHistory),
        options: { temperature: 0.8, num_predict: 300 },
      }),
      signal: upstream.signal,
    });
  } catch (e) {
    if (!upstream.signal.aborted) {
      sse(res, { message: `Can't reach Ollama at ${cfg.ollamaUrl}. Is it running?` }, "error");
    }
    res.end();
    return;
  }

  if (!ollamaRes.ok) {
    let detail = `Ollama returned HTTP ${ollamaRes.status}`;
    try {
      const err = await ollamaRes.json();
      if (err?.error) detail = err.error;
    } catch {}
    if (/not found/i.test(detail)) detail += ` (run: ollama pull ${cfg.model})`;
    sse(res, { message: detail }, "error");
    res.end();
    return;
  }

  // Ollama streams newline-delimited JSON; re-emit each piece as an SSE event.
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
        if (obj.error) {
          sse(res, { message: obj.error }, "error");
          res.end();
          return;
        }
        const t = obj.message?.content;
        if (t) sse(res, { t });
        if (obj.done) {
          sse(res, {}, "done");
          res.end();
          return;
        }
      }
    }
    sse(res, {}, "done");
  } catch (e) {
    if (!upstream.signal.aborted) sse(res, { message: `Stream failed: ${e.message}` }, "error");
  }
  res.end();
}

async function health(res, cfg) {
  let ollama = false;
  try {
    const r = await fetch(`${cfg.ollamaUrl}/api/tags`, { signal: AbortSignal.timeout(2000) });
    ollama = r.ok;
  } catch {}
  res.writeHead(200, { "Content-Type": "application/json" });
  res.end(JSON.stringify({ ok: true, model: cfg.model, ollama }));
}

export function createServer(overrides = {}) {
  const cfg = {
    ollamaUrl: (overrides.ollamaUrl ?? process.env.OLLAMA_URL ?? "http://127.0.0.1:11434").replace(/\/$/, ""),
    model: overrides.model ?? process.env.OLLAMA_MODEL ?? "llama3.2:3b",
    maxHistory: Number(overrides.maxHistory ?? process.env.MAX_HISTORY ?? 30),
    dataDir: overrides.dataDir ?? process.env.DATA_DIR ?? defaultDataDir(),
  };
  const admin = createAdminRoutes(cfg.dataDir, overrides.authOptions);
  return http.createServer(async (req, res) => {
    const url = new URL(req.url, "http://localhost");
    if (req.method === "POST" && url.pathname === "/chat/stream") return void streamChat(req, res, cfg);
    if (req.method === "GET" && url.pathname === "/health") return void health(res, cfg);
    try {
      if (await admin(req, res, url)) return;
    } catch (e) {
      console.error("[server]", e);
      if (!res.headersSent) res.writeHead(500, { "Content-Type": "application/json" });
      res.end(JSON.stringify({ error: "internal error" }));
      return;
    }
    res.writeHead(404, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ error: "not found" }));
  });
}

// Run directly: `node backend/server.mjs`
if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const port = Number(process.env.PORT ?? 8787);
  createServer().listen(port, "127.0.0.1", () => {
    console.log(`Kindred backend on http://127.0.0.1:${port}  ->  Ollama ${process.env.OLLAMA_URL ?? "http://127.0.0.1:11434"} (model ${process.env.OLLAMA_MODEL ?? "llama3.2:3b"})`);
  });
}
