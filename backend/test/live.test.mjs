import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import WebSocket from "ws";
import { start, listen, goodTurn } from "./helpers.mjs";
import { partialFields } from "../lib/ai.mjs";

/** A model server that streams `reply()` in small pieces, like Ollama does. */
async function streamingModel(t, reply, { delay = 0 } = {}) {
  let calls = 0;
  const server = http.createServer(async (req, res) => {
    for await (const _ of req); // drain
    const text = await reply(++calls);
    res.writeHead(200, { "Content-Type": "application/x-ndjson" });
    for (let i = 0; i < text.length; i += 7) {
      res.write(JSON.stringify({ message: { content: text.slice(i, i + 7) }, done: false }) + "\n");
      if (delay) await new Promise((r) => setTimeout(r, delay));
    }
    res.end(JSON.stringify({ message: { content: "" }, done: true }) + "\n");
  });
  const port = await listen(server);
  t.after(() => server.close());
  return { url: `http://127.0.0.1:${port}`, close() {}, get calls() { return calls; } };
}

function connect(base, token) {
  const ws = new WebSocket(base.replace("http", "ws") + "/v1/ws", { headers: token ? { Authorization: `Bearer ${token}` } : {} });
  const got = [];
  const waiting = [];
  ws.on("message", (d) => {
    got.push(JSON.parse(d));
    for (const w of [...waiting]) if (w.test(got.at(-1))) { waiting.splice(waiting.indexOf(w), 1); w.resolve(got.at(-1)); }
  });
  const until = (check) => new Promise((resolve, reject) => {
    const hit = got.find(check);
    if (hit) return resolve(hit);
    waiting.push({ test: check, resolve });
    setTimeout(() => reject(new Error("timed out; got " + JSON.stringify(got.slice(-5)))), 4000).unref();
  });
  const opened = new Promise((resolve, reject) => {
    ws.on("open", resolve);
    ws.on("unexpected-response", (_q, r) => reject(new Error(`HTTP ${r.statusCode}`)));
    ws.on("error", reject);
  });
  return { ws, got, until, opened, send: (m) => ws.send(typeof m === "string" ? m : JSON.stringify(m)), closed: new Promise((r) => ws.on("close", (code) => r(code))) };
}

async function story(s, over = {}) {
  const token = await s.onboard(over);
  const p = (await s.call("/v1/playthroughs", { method: "POST", token, body: { storyId: "prince-and-the-flower-girl", roleId: "prince-and-the-flower-girl-flower-girl", playerName: "Lily" } })).data.playthrough;
  return { token, id: p.id };
}

test("partialFields reads unfinished JSON up to a whole word", () => {
  assert.deepEqual(partialFields('{"scene": "He looks up, surp', ["scene", "dialogue"]), { scene: "He looks up," });
  assert.deepEqual(partialFields('{"scene":"Done.","dialogue":"She said \\"hi\\" to m', ["scene", "dialogue"]), { scene: "Done.", dialogue: 'She said "hi" to' });
  assert.deepEqual(partialFields('{"scene":"One \\', ["scene"]), { scene: "One" });
  assert.deepEqual(partialFields('{"scene":"caf\\u00', ["scene"]), { scene: "" });
  assert.deepEqual(partialFields('{"sce', ["scene"]), {});
});

test("the live connection needs a valid token and the right path", async (t) => {
  const s = await start(t);
  await assert.rejects(connect(s.base).opened, /401/);
  await assert.rejects(connect(s.base, "nope").opened, /401/);
  const token = await s.onboard();
  await assert.rejects(new Promise((_r, reject) => {
    const ws = new WebSocket(s.base.replace("http", "ws") + "/v1/other", { headers: { Authorization: `Bearer ${token}` } });
    ws.on("unexpected-response", (_q, r) => reject(new Error(`HTTP ${r.statusCode}`)));
    ws.on("error", () => {});
  }), /404/);
});

test("a story turn streams its words, then finishes, saves and costs one credit", async (t) => {
  const model = await streamingModel(t, () => goodTurn(), { delay: 1 });
  const s = await start(t, { model });
  const { token, id } = await story(s);
  const c = connect(s.base, token);
  await c.until((m) => m.type === "ready");
  c.send({ type: "turn", id: "a1", playthroughId: id, text: "I'm here to deliver flowers." });
  const done = await c.until((m) => m.type === "done");
  assert.equal(done.id, "a1");
  assert.equal(done.result.credits.total, 34);
  assert.equal(done.result.turn.speaker, "Prince Adrian");
  const partials = c.got.filter((m) => m.type === "partial");
  assert.ok(partials.length > 5, `only ${partials.length} partials`);
  assert.equal(partials.at(-1).dialogue, done.result.turn.dialogue);
  assert.ok(partials[0].scene && !partials[0].dialogue);
  const saved = (await s.call(`/v1/playthroughs/${id}`, { token })).data;
  assert.equal(saved.turns.length, 2);
  assert.equal(saved.busy, false);
  c.ws.close();
});

test("a broken first attempt is cleared and retried; explicit text is never streamed", async (t) => {
  const model = await streamingModel(t, (n) => (n === 1 ? '{"scene": "He walks over to you slowly", "dialogue": 5}' : n === 2 ? goodTurn() : goodTurn({ dialogue: "Let us talk about something explicit and sexual now please." })));
  const s = await start(t, { model });
  const { token, id } = await story(s);
  const c = connect(s.base, token);
  await c.opened;
  c.send({ type: "turn", id: "b1", playthroughId: id, text: "Hello." });
  await c.until((m) => m.type === "done");
  // The app keeps its words on screen for a technical retry, but must drop text that isn't allowed.
  assert.deepEqual(c.got.filter((m) => m.type === "reset").map((m) => m.again), [true]);
  c.send({ type: "turn", id: "b2", playthroughId: id, text: "Go on." });
  const err = await c.until((m) => m.type === "error");
  assert.equal(err.status, 422);
  const cleared = c.got.filter((m) => m.type === "reset" && m.id === "b2");
  assert.ok(cleared.length > 0 && cleared.every((m) => !m.again));
  assert.ok(!c.got.some((m) => m.type === "partial" && /explicit|sexual/.test(m.dialogue ?? "")));
  assert.equal((await s.call("/v1/me", { token })).data.user.credits.total, 34);
  c.ws.close();
});

test("one reply at a time per story, even across connections", async (t) => {
  const model = await streamingModel(t, () => goodTurn(), { delay: 6 });
  const s = await start(t, { model });
  const { token, id } = await story(s);
  const a = connect(s.base, token);
  const b = connect(s.base, token);
  await Promise.all([a.opened, b.opened]);
  a.send({ type: "turn", id: "x", playthroughId: id, text: "Hello." });
  await a.until((m) => m.type === "partial");
  assert.equal((await s.call(`/v1/playthroughs/${id}`, { token })).data.busy, true);
  b.send({ type: "turn", id: "y", playthroughId: id, text: "Hello again." });
  assert.equal((await b.until((m) => m.type === "error")).error, "busy");
  assert.equal((await s.call(`/v1/playthroughs/${id}/turns`, { method: "POST", token, body: { text: "And again" } })).status, 409);
  await a.until((m) => m.type === "done");
  assert.equal((await s.call("/v1/me", { token })).data.user.credits.total, 34);
  a.ws.close(); b.ws.close();
});

test("if the phone drops mid-reply, the reply is still saved once", async (t) => {
  const model = await streamingModel(t, () => goodTurn(), { delay: 5 });
  const s = await start(t, { model });
  const { token, id } = await story(s);
  const c = connect(s.base, token);
  await c.opened;
  c.send({ type: "turn", id: "z", playthroughId: id, text: "Hello." });
  await c.until((m) => m.type === "partial");
  c.ws.terminate();
  let saved;
  for (let i = 0; i < 40; i++) {
    saved = (await s.call(`/v1/playthroughs/${id}`, { token })).data;
    if (!saved.busy) break;
    await new Promise((r) => setTimeout(r, 50));
  }
  assert.equal(saved.turns.length, 2);
  assert.equal(saved.credits.total, 34);
});

test("same rules as HTTP: ownership, credits, crisis, bad messages and floods", async (t) => {
  const model = await streamingModel(t, () => goodTurn());
  const s = await start(t, { model, settings: { signup_credits: 0, free_credits_daily: 0 } });
  const mine = await story(s);
  const other = await story(s, { firstName: "Eve" });
  const c = connect(s.base, mine.token);
  await c.opened;
  const ask = async (m) => { c.send(m); return c.until((x) => x.type === "error" && x.id === (m.id ?? "")); };
  assert.equal((await ask({ type: "turn", id: "1", playthroughId: other.id, text: "hi" })).status, 404);
  const broke = await ask({ type: "turn", id: "2", playthroughId: mine.id, text: "hi" });
  assert.deepEqual([broke.status, broke.error, broke.credits.total], [402, "no_credits", 0]);
  assert.equal((await ask({ type: "turn", id: "3", playthroughId: mine.id, text: "I want to die" })).error, "crisis");
  assert.equal((await ask({ type: "dance", id: "4" })).status, 400);
  c.send("not json");
  await c.until((m) => m.type === "error" && m.id === "");
  assert.equal(model.calls, 0);
  for (let i = 0; i < 25; i++) c.send({ type: "dance", id: `f${i}` });
  assert.equal(await c.closed, 1008);
});

test("Foli's chat streams too, and a deleted account is cut off", async (t) => {
  const model = await streamingModel(t, () => JSON.stringify({ reply: "Hello there! Shall we find a story together?", mood: "excited", story: "" }));
  const s = await start(t, { model });
  const token = await s.onboard();
  const c = connect(s.base, token);
  await c.opened;
  c.send({ type: "foli", id: "f", message: "hi Foli", screen: "home" });
  const done = await c.until((m) => m.type === "done");
  assert.equal(done.result.mood, "excited");
  assert.equal(c.got.filter((m) => m.type === "partial").at(-1).reply, done.result.reply);
  c.send({ type: "foli", id: "q", quick: "credits" });
  assert.match((await c.until((m) => m.type === "done" && m.id === "q")).result.reply, /35 credits/);
  await s.call("/v1/me", { method: "DELETE", token });
  c.send({ type: "foli", id: "g", message: "still there?" });
  assert.equal((await c.until((m) => m.type === "error")).status, 401);
  assert.equal(await c.closed, 4401);
});

test("a player can't hold open many connections", async (t) => {
  const s = await start(t);
  const token = await s.onboard();
  const open = Array.from({ length: 4 }, () => connect(s.base, token));
  await Promise.all(open.map((c) => c.opened));
  await assert.rejects(connect(s.base, token).opened, /429/);
  open.forEach((c) => c.ws.close());
});
