// Run: node --test backend/test/admin.test.mjs
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { randomBytes } from "node:crypto";
import { createServer } from "../server.mjs";
import { writeAdmin, readAdmin, verifyPassword, MAX_FAILURES, SESSION_TTL_MS } from "../lib/auth.mjs";

const USER = "admin";
const PASS = randomBytes(12).toString("hex"); // throwaway, test-only

let dataDir, server, base, clock;

async function start(dir, authOptions) {
  const s = createServer({ ollamaUrl: "http://127.0.0.1:9", model: "m", dataDir: dir, authOptions });
  await new Promise((r) => s.listen(0, "127.0.0.1", r));
  return { s, base: `http://127.0.0.1:${s.address().port}` };
}

before(async () => {
  dataDir = await fs.mkdtemp(path.join(os.tmpdir(), "kindred-admin-"));
  await writeAdmin(dataDir, USER, PASS);
  clock = { t: Date.now() };
  ({ s: server, base } = await start(dataDir, { now: () => clock.t }));
});

after(async () => {
  server.close();
  await fs.rm(dataDir, { recursive: true, force: true });
});

function req(p, { method = "GET", body, cookie, headers = {} } = {}) {
  return fetch(base + p, {
    method,
    headers: {
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...(cookie ? { Cookie: cookie } : {}),
      ...headers,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
}

async function login(username = USER, password = PASS) {
  const r = await req("/admin/api/login", { method: "POST", body: { username, password } });
  const set = r.headers.get("set-cookie") ?? "";
  return { status: r.status, body: await r.json(), setCookie: set, cookie: set.split(";")[0] };
}

const sample = {
  name: "Captain Rhea",
  tagline: "Commands a ship with no crew",
  description: "A starship captain who lost her crew and talks to anyone who will listen.",
  greeting: "\"Finally, a voice on the comms.\"",
  tags: ["Sci-fi", "Lonely"],
  accentColor: "#123abc",
};

test("stores only a salted hash of the password", async () => {
  const record = await readAdmin(dataDir);
  assert.equal(record.username, USER);
  assert.ok(!JSON.stringify(record).includes(PASS));
  assert.equal(await verifyPassword(PASS, record), true);
  assert.equal(await verifyPassword(PASS + "x", record), false);
});

test("rejects weak passwords and bad usernames at setup", async () => {
  const dir = await fs.mkdtemp(path.join(os.tmpdir(), "kindred-weak-"));
  await assert.rejects(writeAdmin(dir, USER, "short"), /at least/);
  await assert.rejects(writeAdmin(dir, "bad name!", PASS), /Username/);
  await fs.rm(dir, { recursive: true, force: true });
});

test("public /characters serves the seeded list without signing in", async () => {
  const r = await req("/characters");
  assert.equal(r.status, 200);
  const { characters } = await r.json();
  assert.deepEqual(characters.map((c) => c.id), ["aria", "kai", "sora", "nova"]);
});

test("admin API refuses requests without a session", async () => {
  assert.equal((await req("/admin/api/me")).status, 401);
  assert.equal((await req("/admin/api/characters", { method: "POST", body: sample })).status, 401);
});

test("wrong password is refused; right one sets a strict, HttpOnly session cookie", async () => {
  const bad = await login(USER, "definitely-not-it");
  assert.equal(bad.status, 401);
  assert.equal(bad.setCookie, "");

  const ok = await login();
  assert.equal(ok.status, 200);
  assert.match(ok.setCookie, /^kindred_admin=[0-9a-f]{64};/);
  assert.match(ok.setCookie, /HttpOnly/);
  assert.match(ok.setCookie, /SameSite=Strict/);
  const me = await req("/admin/api/me", { cookie: ok.cookie });
  assert.deepEqual(await me.json(), { username: USER });
});

test("signed-in admin can create, edit and delete characters, and the app list follows", async () => {
  const { cookie } = await login();

  const created = await req("/admin/api/characters", { method: "POST", body: sample, cookie });
  assert.equal(created.status, 201);
  const { character } = await created.json();
  assert.equal(character.id, "captain-rhea");
  assert.equal(character.accentColor, "#123ABC");
  assert.equal(character.creator, "@studio");

  let pub = await (await req("/characters")).json();
  assert.ok(pub.characters.some((c) => c.id === "captain-rhea"));

  const edited = await req("/admin/api/characters/captain-rhea", {
    method: "PUT", body: { ...sample, tagline: "Found a crew" }, cookie,
  });
  assert.equal(edited.status, 200);
  pub = await (await req("/characters")).json();
  assert.equal(pub.characters.find((c) => c.id === "captain-rhea").tagline, "Found a crew");

  const dup = await (await req("/admin/api/characters", { method: "POST", body: sample, cookie })).json();
  assert.equal(dup.character.id, "captain-rhea-2");

  assert.equal((await req("/admin/api/characters/captain-rhea", { method: "DELETE", cookie })).status, 200);
  assert.equal((await req("/admin/api/characters/captain-rhea", { method: "DELETE", cookie })).status, 404);
  await req("/admin/api/characters/captain-rhea-2", { method: "DELETE", cookie });
  pub = await (await req("/characters")).json();
  assert.ok(!pub.characters.some((c) => c.id.startsWith("captain-rhea")));
});

test("invalid character data is rejected with the reason", async () => {
  const { cookie } = await login();
  const r = await req("/admin/api/characters", { method: "POST", body: { ...sample, name: "" }, cookie });
  assert.equal(r.status, 400);
  assert.match((await r.json()).error, /name is required/);
  const c = await req("/admin/api/characters", { method: "POST", body: { ...sample, accentColor: "red" }, cookie });
  assert.equal(c.status, 400);
});

test("cross-site and non-JSON writes are refused", async () => {
  const { cookie } = await login();
  const cross = await req("/admin/api/characters", {
    method: "POST", body: sample, cookie, headers: { Origin: "https://evil.example" },
  });
  assert.equal(cross.status, 403);
  const form = await fetch(base + "/admin/api/characters", {
    method: "POST",
    headers: { Cookie: cookie, "Content-Type": "application/x-www-form-urlencoded" },
    body: "name=x",
  });
  assert.equal(form.status, 415);
});

test("sign out ends the session", async () => {
  const { cookie } = await login();
  await req("/admin/api/logout", { method: "POST", body: {}, cookie });
  assert.equal((await req("/admin/api/me", { cookie })).status, 401);
});

test("sessions expire", async () => {
  const { cookie } = await login();
  clock.t += SESSION_TTL_MS + 1;
  assert.equal((await req("/admin/api/me", { cookie })).status, 401);
});

test("too many wrong passwords lock the login, even for the right password", async () => {
  for (let i = 0; i < MAX_FAILURES; i++) await login(USER, "wrong-" + i);
  assert.equal((await login()).status, 429);
  clock.t += 61_000;
  assert.equal((await login()).status, 200);
});

test("without an admin account, sign-in says how to create one", async () => {
  const empty = await fs.mkdtemp(path.join(os.tmpdir(), "kindred-noadmin-"));
  const { s, base: b } = await start(empty);
  const r = await fetch(b + "/admin/api/login", {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ username: "a", password: "b" }),
  });
  assert.equal(r.status, 503);
  assert.match((await r.json()).error, /setup-admin/);
  s.close();
  await fs.rm(empty, { recursive: true, force: true });
});

test("the panel page is served with a strict content security policy", async () => {
  const r = await req("/admin");
  assert.equal(r.status, 200);
  assert.match(r.headers.get("content-type"), /text\/html/);
  assert.match(r.headers.get("content-security-policy"), /default-src 'self'/);
  assert.equal(r.headers.get("x-frame-options"), "DENY");
  assert.match(await r.text(), /Admin sign in/);
});
