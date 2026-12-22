// Run: node --test backend/test/app.test.mjs
import { test } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import http from "node:http";
import { randomBytes } from "node:crypto";
import { createServer } from "../server.mjs";
import { writeAdmin } from "../lib/auth.mjs";
import { selectMemories, usedMemories, MAX_MEMORY_ITEMS } from "../lib/memory.mjs";

const listen = (s) => new Promise((r) => s.listen(0, "127.0.0.1", () => r(s.address().port)));

/** Fake Ollama: streams `reply` for /api/chat stream:true, returns `complete` for stream:false. */
async function fakeOllama({ reply = "Hello there.", complete = "NONE", fail = false } = {}) {
  const seen = [];
  const server = http.createServer(async (req, res) => {
    let raw = "";
    for await (const c of req) raw += c;
    const body = raw ? JSON.parse(raw) : {};
    seen.push(body);
    if (fail) {
      res.writeHead(500, { "Content-Type": "application/json" });
      return res.end(JSON.stringify({ error: "boom" }));
    }
    if (body.stream === false) {
      res.writeHead(200, { "Content-Type": "application/json" });
      return res.end(JSON.stringify({ message: { content: complete } }));
    }
    res.writeHead(200, { "Content-Type": "application/x-ndjson" });
    res.write(JSON.stringify({ message: { content: reply }, done: false }) + "\n");
    res.end(JSON.stringify({ message: { content: "" }, done: true }) + "\n");
  });
  const port = await listen(server);
  return { url: `http://127.0.0.1:${port}`, seen, close: () => server.close() };
}

async function start(t, { ollama, dailyLimit = 60, sessionsPerAddress = 50 } = {}) {
  const dataDir = await fs.mkdtemp(path.join(os.tmpdir(), "kindred-app-"));
  const server = createServer({
    ollamaUrl: ollama?.url ?? "http://127.0.0.1:9",
    model: "m",
    dataDir,
    userOptions: { dailyLimit, sessionsPerAddress },
  });
  const port = await listen(server);
  t.after(async () => {
    server.close();
    ollama?.close();
    await fs.rm(dataDir, { recursive: true, force: true });
  });
  const base = `http://127.0.0.1:${port}`;
  const call = (p, { method = "GET", body, token, headers = {} } = {}) =>
    fetch(base + p, {
      method,
      headers: {
        ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...headers,
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  const signIn = async (name = "Mira") => (await call("/session", { method: "POST", body: { name } })).json();
  return { base, dataDir, call, signIn };
}

function events(text) {
  return text.split("\n\n").filter(Boolean).map((block) => {
    const e = { event: "message", data: null };
    for (const line of block.split("\n")) {
      if (line.startsWith("event: ")) e.event = line.slice(7);
      if (line.startsWith("data: ")) e.data = JSON.parse(line.slice(6));
    }
    return e;
  });
}

const character = { id: "sora", name: "Sora", description: "A wanderer." };

test("signing in returns a token and today's allowance; /me needs that token", async (t) => {
  const { call, signIn } = await start(t, { dailyLimit: 5 });
  const s = await signIn("  Mira  ");
  assert.match(s.token, /^[0-9a-f]{64}$/);
  assert.equal(s.user.name, "Mira");
  assert.equal(s.usage.remaining, 5);
  assert.equal((await call("/me")).status, 401);
  assert.equal((await call("/me", { token: "nope" })).status, 401);
  assert.equal((await (await call("/me", { token: s.token })).json()).user.name, "Mira");
});

test("chat needs a signed-in user", async (t) => {
  const { call } = await start(t);
  const r = await call("/chat/stream", { method: "POST", body: { character, message: "hi" } });
  assert.equal(r.status, 401);
});

test("the daily allowance is enforced on the server", async (t) => {
  const ollama = await fakeOllama();
  const { call, signIn } = await start(t, { ollama, dailyLimit: 2 });
  const { token } = await signIn();
  const send = () => call("/chat/stream", { method: "POST", token, body: { character, message: "hi" } });

  const first = events(await (await send()).text());
  assert.deepEqual(first.find((e) => e.event === "usage").data.remaining, 1);
  await (await send()).text();

  const third = await send();
  assert.equal(third.status, 429);
  const body = await third.json();
  assert.equal(body.error, "daily_limit");
  assert.equal(body.usage.remaining, 0);
  assert.equal(ollama.seen.length, 2, "the model is not called once the allowance is used up");
});

test("a failed reply doesn't use up the allowance", async (t) => {
  const ollama = await fakeOllama({ fail: true });
  const { call, signIn } = await start(t, { ollama, dailyLimit: 1 });
  const { token } = await signIn();
  const r = events(await (await call("/chat/stream", { method: "POST", token, body: { character, message: "hi" } })).text());
  assert.equal(r[0].event, "error");
  const me = await (await call("/me", { token })).json();
  assert.equal(me.usage.remaining, 1);
});

test("memories go into the prompt and the reply reports which it used", async (t) => {
  const ollama = await fakeOllama({ reply: "Ah, you're back. Still painting lighthouses by the harbor?" });
  const { call, signIn } = await start(t, { ollama });
  const { token } = await signIn();
  const memories = [
    { text: "They paint lighthouses on weekends.", pinned: true },
    { text: "Their sister is called Odile.", pinned: false },
  ];
  const r = events(await (await call("/chat/stream", { method: "POST", token, body: { character, message: "Guess what I did", memories } })).text());

  const system = ollama.seen[0].messages[0].content;
  assert.match(system, /paint lighthouses on weekends/);
  assert.match(system, /sister is called Odile/);
  assert.deepEqual(r.find((e) => e.event === "memories").data.used, [0]);
  assert.equal(r.at(-1).event, "done");
});

test("memory selection keeps pinned entries first and caps the size", () => {
  const many = Array.from({ length: 30 }, (_, i) => ({ text: `Fact number ${i} about them.`, pinned: i === 3 }));
  const picked = selectMemories(many);
  assert.equal(picked[0].index, 3);
  assert.ok(picked.length <= MAX_MEMORY_ITEMS);
  assert.equal(picked[1].index, 29, "then the newest unpinned");
  assert.deepEqual(usedMemories("Nothing related here.", picked), []);
});

test("memory extraction returns only new facts", async (t) => {
  const ollama = await fakeOllama({ complete: "- They love jazz.\n- They have a cat named Pixel.\n- They love jazz." });
  const { call, signIn } = await start(t, { ollama });
  const { token } = await signIn();
  const r = await call("/memory/extract", {
    method: "POST", token,
    body: { character, messages: [{ sender: "USER", text: "I love jazz and my cat Pixel" }], existing: [{ text: "They love jazz." }] },
  });
  assert.equal(r.status, 200);
  assert.deepEqual((await r.json()).memories, ["They have a cat named Pixel."]);
});

test("recap comes back as plain text", async (t) => {
  const ollama = await fakeOllama({ complete: "You met Sora by the campfire." });
  const { call, signIn } = await start(t, { ollama });
  const { token } = await signIn();
  const r = await call("/chat/recap", { method: "POST", token, body: { character, messages: [{ sender: "USER", text: "hi" }] } });
  assert.deepEqual(await r.json(), { recap: "You met Sora by the campfire." });
});

test("reports are validated, listed for admins and can be resolved in bulk", async (t) => {
  const { call, signIn, dataDir } = await start(t);
  const { token } = await signIn();
  assert.equal((await call("/reports", { method: "POST", token, body: { reply: "x", reason: "bogus" } })).status, 400);
  const made = await call("/reports", { method: "POST", token, body: { characterId: "sora", characterName: "Sora", reply: "Bad reply", reason: "harmful" } });
  assert.equal(made.status, 201);

  const pass = randomBytes(10).toString("hex");
  await writeAdmin(dataDir, "admin", pass);
  const login = await call("/admin/api/login", { method: "POST", body: { username: "admin", password: pass } });
  const cookie = login.headers.get("set-cookie").split(";")[0];

  const overview = await (await call("/admin/api/overview", { headers: { Cookie: cookie } })).json();
  assert.equal(overview.openReports, 1);
  assert.equal(overview.users, 1);
  const { reports } = await (await call("/admin/api/reports", { headers: { Cookie: cookie } })).json();
  assert.equal(reports[0].reply, "Bad reply");
  const res = await call("/admin/api/reports/status", { method: "POST", headers: { Cookie: cookie }, body: { ids: [reports[0].id], status: "resolved" } });
  assert.equal((await res.json()).changed, 1);
  assert.equal((await (await call("/admin/api/overview", { headers: { Cookie: cookie } })).json()).openReports, 0);
  // A normal app user can't reach admin APIs.
  assert.equal((await call("/admin/api/reports", { token })).status, 401);
});

test("deleting my data signs me out on the server", async (t) => {
  const { call, signIn } = await start(t);
  const { token } = await signIn();
  assert.equal((await call("/me", { method: "DELETE", token })).status, 200);
  assert.equal((await call("/me", { token })).status, 401);
});

test("new sign-ins are limited per network per day", async (t) => {
  const { call } = await start(t, { sessionsPerAddress: 2 });
  const make = () => call("/session", { method: "POST", body: { name: "x" } });
  assert.equal((await make()).status, 201);
  assert.equal((await make()).status, 201);
  assert.equal((await make()).status, 429);
});

test("admins can upload a character picture, and only real images are accepted", async (t) => {
  const { call, dataDir, base } = await start(t);
  const pass = randomBytes(10).toString("hex");
  await writeAdmin(dataDir, "admin", pass);
  const login = await call("/admin/api/login", { method: "POST", body: { username: "admin", password: pass } });
  const cookie = login.headers.get("set-cookie").split(";")[0];

  const png = Buffer.from("89504e470d0a1a0a0000000d4948445200000001000000010806000000", "hex");
  const ok = await call("/admin/api/images", { method: "POST", headers: { Cookie: cookie }, body: { dataBase64: png.toString("base64") } });
  assert.equal(ok.status, 201);
  const { image } = await ok.json();
  assert.match(image, /^\/media\/uploads\/[a-z0-9-]+\.png$/);
  const served = await fetch(base + image);
  assert.equal(served.headers.get("content-type"), "image/png");

  const fake = await call("/admin/api/images", { method: "POST", headers: { Cookie: cookie }, body: { dataBase64: Buffer.from("<svg onload=alert(1)>").toString("base64") } });
  assert.equal(fake.status, 400);
  assert.equal((await fetch(base + "/media/uploads/..%2Fadmin.json")).status, 404);
  assert.equal((await fetch(base + "/media/characters/sora.jpg")).status, 200);
});
