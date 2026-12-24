// Kindred backend: AI interactive stories.
//   App API      /v1/...      (lib/api.mjs)      Bearer token from POST /v1/onboarding
//   Admin panel  /admin       (lib/admin.mjs)    cookie session, setup-admin.mjs
//   Media        /media/...   character art and admin uploads
//   Health       /health
//
// Data: SQLite at DATA_DIR/kindred.db (Node's built-in node:sqlite).
// AI: local Ollama model first; OpenAI fallback only when OPENAI_API_KEY is set (never put it in the app).
//
// Env: PORT (8787), HOST (127.0.0.1), DATA_DIR (backend/data), OLLAMA_URL (http://127.0.0.1:11434),
//      OPENAI_API_KEY (optional), OPENAI_URL (https://api.openai.com/v1)

import http from "node:http";
import { pathToFileURL } from "node:url";
import { openDb, getSettings, putSettings } from "./lib/db.mjs";
import { createApi, HttpError } from "./lib/api.mjs";
import { attachLive } from "./lib/live.mjs";
import { wakeModel } from "./lib/ai.mjs";
import { createAdminRoutes } from "./lib/admin.mjs";
import { defaultDataDir } from "./lib/paths.mjs";

const MAX_BODY_BYTES = 64 * 1024;

function json(res, status, body) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store" });
  res.end(JSON.stringify(body));
}

async function readJson(req) {
  let size = 0;
  const chunks = [];
  for await (const c of req) {
    size += c.length;
    if (size > MAX_BODY_BYTES) throw new HttpError(413, "too_large", "Request is too large.");
    chunks.push(c);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}");
  } catch {
    throw new HttpError(400, "invalid", "Invalid JSON.");
  }
}

export function createServer(overrides = {}) {
  const cfg = {
    dataDir: overrides.dataDir ?? process.env.DATA_DIR ?? defaultDataDir(),
    ollamaUrl: (overrides.ollamaUrl ?? process.env.OLLAMA_URL ?? "http://127.0.0.1:11434").replace(/\/$/, ""),
    openaiKey: overrides.openaiKey ?? process.env.OPENAI_API_KEY ?? "",
    openaiUrl: (overrides.openaiUrl ?? process.env.OPENAI_URL ?? "https://api.openai.com/v1").replace(/\/$/, ""),
    signupsPerAddressPerDay: overrides.signupsPerAddressPerDay ?? Number(process.env.SIGNUPS_PER_ADDRESS_PER_DAY ?? 10),
    wakeModel: overrides.wakeModel ?? false,
    playVerifierConfigured: false, // Google Play purchase verification needs a service account; see docs/PROGRESS.md
  };
  const db = overrides.db ?? openDb(cfg.dataDir);
  if (overrides.settings) putSettings(db, overrides.settings);
  const route = createApi(db, cfg);
  const admin = createAdminRoutes(db, cfg, overrides.authOptions);

  const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, "http://localhost");
    try {
      if (req.method === "GET" && url.pathname === "/health") {
        let ollama = false;
        try { ollama = (await fetch(`${cfg.ollamaUrl}/api/tags`, { signal: AbortSignal.timeout(2000) })).ok; } catch {}
        return json(res, 200, { ok: true, ollama, model: getSettings(db).primary_model, fallback: Boolean(cfg.openaiKey) });
      }
      if (url.pathname.startsWith("/v1/")) {
        const handler = route(req.method, url.pathname);
        if (!handler) return json(res, 404, { error: "not_found", message: "Not found." });
        const body = req.method === "POST" || req.method === "PUT" ? await readJson(req) : {};
        const [status, payload] = await handler(req, body, url);
        return json(res, status, payload);
      }
      if (await admin(req, res, url)) return;
      json(res, 404, { error: "not_found", message: "Not found." });
    } catch (e) {
      if (res.headersSent) return void res.end();
      if (e instanceof HttpError) json(res, e.status, { error: e.code, message: e.message, ...e.extra });
      else {
        console.error("[server]", e);
        json(res, 500, { error: "internal", message: "Something went wrong on our side." });
      }
    }
  });
  // Someone opened a chat: make sure the model is loaded by the time they've typed something.
  let wokenAt = 0;
  attachLive(server, route.live, {
    onChatOpened: () => {
      if (!cfg.wakeModel || Date.now() - wokenAt < 5 * 60_000) return;
      wokenAt = Date.now();
      wakeModel(cfg, getSettings(db).primary_model);
    },
  });
  server.db = db;
  return server;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const port = Number(process.env.PORT ?? 8787);
  const host = process.env.HOST ?? "127.0.0.1";
  createServer({ wakeModel: true }).listen(port, host, () => {
    console.log(`Kindred backend on http://${host}:${port}  (admin: /admin)  OpenAI fallback: ${process.env.OPENAI_API_KEY ? "on" : "off"}`);
  });
}
