import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import http from "node:http";
import { randomBytes } from "node:crypto";
import { createServer } from "../server.mjs";
import { writeAdmin } from "../lib/auth.mjs";

export const listen = (s) => new Promise((r) => s.listen(0, "127.0.0.1", () => r(s.address().port)));

/** A fake model server. `reply(body)` returns the content string, or throws/returns {status} to fail. */
export async function fakeModel(reply) {
  const seen = [];
  const server = http.createServer(async (req, res) => {
    let raw = "";
    for await (const c of req) raw += c;
    const body = raw ? JSON.parse(raw) : {};
    seen.push({ url: req.url, body });
    const out = await reply(body, seen.length);
    if (out && typeof out === "object" && out.status) {
      res.writeHead(out.status, { "Content-Type": "application/json" });
      return res.end(JSON.stringify({ error: out.error ?? "boom" }));
    }
    res.writeHead(200, { "Content-Type": "application/json" });
    if (req.url.startsWith("/api/chat")) res.end(JSON.stringify({ message: { role: "assistant", content: out } }));
    else res.end(JSON.stringify({ choices: [{ message: { content: out } }] })); // OpenAI shape
  });
  const port = await listen(server);
  return { url: `http://127.0.0.1:${port}`, seen, close: () => server.close() };
}

export const goodTurn = (over = {}) => JSON.stringify({
  scene: "Adrian steps closer, curious.",
  speaker: "Prince Adrian",
  dialogue: "Flowers for the festival? Then you'll need to show me where they go.",
  suggestions: ["Follow me, Your Highness.", "I can manage alone.", "Do princes usually carry flowers?"],
  stage: 1,
  completed: false,
  ...over,
});

export async function start(t, { model, openai, settings, signups = 50 } = {}) {
  const dataDir = await fs.mkdtemp(path.join(os.tmpdir(), "kindred-test-"));
  const server = createServer({
    dataDir,
    ollamaUrl: model?.url ?? "http://127.0.0.1:9",
    openaiKey: openai ? "test-key" : "",
    openaiUrl: openai?.url,
    signupsPerAddressPerDay: signups,
    settings,
  });
  const port = await listen(server);
  t.after(async () => {
    server.close();
    server.db.close();
    model?.close();
    openai?.close();
    await fs.rm(dataDir, { recursive: true, force: true });
  });
  const base = `http://127.0.0.1:${port}`;
  const call = async (p, { method = "GET", body, token, cookie, headers = {} } = {}) => {
    const res = await fetch(base + p, {
      method,
      headers: {
        ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(cookie ? { Cookie: cookie } : {}),
        ...headers,
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
    const text = await res.text();
    let data = null;
    try { data = JSON.parse(text); } catch { data = text; }
    return { status: res.status, data, headers: res.headers };
  };
  const onboard = async (over = {}) => {
    const r = await call("/v1/onboarding", { method: "POST", body: { firstName: "Mira", birthDate: "1995-05-05", genres: ["royal-romance"], ...over } });
    return r.data.token;
  };
  const adminCookie = async () => {
    const pass = randomBytes(10).toString("hex");
    await writeAdmin(dataDir, "admin", pass);
    const r = await call("/admin/api/login", { method: "POST", body: { username: "admin", password: pass } });
    return r.headers.get("set-cookie").split(";")[0];
  };
  return { base, call, onboard, adminCookie, dataDir, db: server.db };
}

export function adultBirthDate() {
  return "1990-01-01";
}

export function teenBirthDate() {
  const d = new Date();
  return `${d.getUTCFullYear() - 15}-01-01`;
}
