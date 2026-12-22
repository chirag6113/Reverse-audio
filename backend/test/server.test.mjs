// Run: node --test backend/test
import { test } from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { createServer, buildMessages } from "../server.mjs";

// Each proxy gets its own throwaway data folder (users, reports).
function makeProxy(opts) {
  return createServer({ ...opts, dataDir: fs.mkdtempSync(path.join(os.tmpdir(), "kindred-proxy-")) });
}

function listen(server) {
  return new Promise((resolve) => server.listen(0, "127.0.0.1", () => resolve(server.address().port)));
}

/** A stand-in for Ollama's /api/chat that records the request and replies as configured. */
function fakeOllama(handler) {
  const seen = [];
  const server = http.createServer(async (req, res) => {
    let raw = "";
    for await (const c of req) raw += c;
    seen.push({ url: req.url, body: raw ? JSON.parse(raw) : null });
    handler(req, res);
  });
  return { server, seen };
}

function parseSse(text) {
  return text
    .split("\n\n")
    .filter(Boolean)
    .map((block) => {
      const ev = { event: "message", data: null };
      for (const line of block.split("\n")) {
        if (line.startsWith("event: ")) ev.event = line.slice(7);
        if (line.startsWith("data: ")) ev.data = JSON.parse(line.slice(6));
      }
      return ev;
    });
}

async function postChat(port, body) {
  const session = await fetch(`http://127.0.0.1:${port}/session`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ name: "Tester" }),
  }).then((r) => r.json());
  const res = await fetch(`http://127.0.0.1:${port}/chat/stream`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${session.token}` },
    body: JSON.stringify(body),
  });
  return { status: res.status, type: res.headers.get("content-type"), text: await res.text() };
}

const character = { id: "aria", name: "Aria Vance", description: "A sharp detective." };

test("streams Ollama chunks as SSE tokens and ends with done", async (t) => {
  const { server: ollama, seen } = fakeOllama((req, res) => {
    res.writeHead(200, { "Content-Type": "application/x-ndjson" });
    res.write(JSON.stringify({ message: { content: "Hello" }, done: false }) + "\n");
    res.write(JSON.stringify({ message: { content: " there" }, done: false }) + "\n");
    res.end(JSON.stringify({ message: { content: "" }, done: true }) + "\n");
  });
  const ollamaPort = await listen(ollama);
  const proxy = makeProxy({ ollamaUrl: `http://127.0.0.1:${ollamaPort}`, model: "test-model" });
  const port = await listen(proxy);
  t.after(() => { proxy.close(); ollama.close(); });

  const r = await postChat(port, {
    character,
    history: [
      { sender: "CHARACTER", text: "You're late." },
      { sender: "USER", text: "Sorry!" },
    ],
    message: "What did you find?",
  });

  assert.equal(r.status, 200);
  assert.match(r.type, /text\/event-stream/);
  const events = parseSse(r.text);
  assert.deepEqual(events.filter((e) => e.event === "message").map((e) => e.data.t), ["Hello", " there"]);
  assert.equal(events.at(-1).event, "done");

  // The upstream request carries the model, the persona and the conversation in order.
  const sent = seen[0].body;
  assert.equal(seen[0].url, "/api/chat");
  assert.equal(sent.model, "test-model");
  assert.equal(sent.stream, true);
  assert.equal(sent.messages[0].role, "system");
  assert.match(sent.messages[0].content, /Aria Vance/);
  assert.deepEqual(sent.messages.slice(1).map((m) => [m.role, m.content]), [
    ["assistant", "You're late."],
    ["user", "Sorry!"],
    ["user", "What did you find?"],
  ]);
});

test("reports a missing model as an error event with a pull hint", async (t) => {
  const { server: ollama } = fakeOllama((req, res) => {
    res.writeHead(404, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ error: "model 'test-model' not found" }));
  });
  const ollamaPort = await listen(ollama);
  const proxy = makeProxy({ ollamaUrl: `http://127.0.0.1:${ollamaPort}`, model: "test-model" });
  const port = await listen(proxy);
  t.after(() => { proxy.close(); ollama.close(); });

  const events = parseSse((await postChat(port, { character, message: "hi" })).text);
  assert.equal(events.length, 1);
  assert.equal(events[0].event, "error");
  assert.match(events[0].data.message, /not found/);
  assert.match(events[0].data.message, /ollama pull test-model/);
});

test("reports an unreachable Ollama as an error event", async (t) => {
  // Grab a free port, then close it so nothing is listening there.
  const dead = http.createServer();
  const deadPort = await listen(dead);
  await new Promise((r) => dead.close(r));

  const proxy = makeProxy({ ollamaUrl: `http://127.0.0.1:${deadPort}`, model: "m" });
  const port = await listen(proxy);
  t.after(() => proxy.close());

  const events = parseSse((await postChat(port, { character, message: "hi" })).text);
  assert.equal(events[0].event, "error");
  assert.match(events[0].data.message, /Can't reach Ollama/);
});

test("rejects a request without a message", async (t) => {
  const proxy = makeProxy({ ollamaUrl: "http://127.0.0.1:9", model: "m" });
  const port = await listen(proxy);
  t.after(() => proxy.close());

  const r = await postChat(port, { character, message: "   " });
  assert.equal(r.status, 400);
});

test("buildMessages keeps only the most recent history", () => {
  const history = Array.from({ length: 50 }, (_, i) => ({ sender: i % 2 ? "USER" : "CHARACTER", text: `m${i}` }));
  const msgs = buildMessages({ character, history, message: "now" }, 10);
  assert.equal(msgs.length, 1 + 10 + 1);
  assert.equal(msgs[1].content, "m40");
  assert.equal(msgs.at(-1).content, "now");
});
