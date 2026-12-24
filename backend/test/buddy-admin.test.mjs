import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import fs from "node:fs";
import path from "node:path";
import { start } from "./helpers.mjs";
import { openDb } from "../lib/db.mjs";

const LONG_AGO = "2020-01-01T00:00:00.000Z";
const SECTIONS = ["eggs", "stages", "bond", "rewards", "activities", "milestones", "lines"];

async function admin(s) {
  const cookie = await s.adminCookie();
  return (method, path, body) => s.call(`/admin/api/${path}`, { method, cookie, body: method === "GET" ? undefined : body ?? {} });
}

test("companion settings need an admin session, for reading and for writing", async (t) => {
  const s = await start(t);
  const token = await s.onboard();
  for (const auth of [{}, { token }]) {
    assert.equal((await s.call("/admin/api/buddy/eggs", auth)).status, 401);
    assert.equal((await s.call("/admin/api/buddy/stats", auth)).status, 401);
    assert.equal((await s.call("/admin/api/buddy/rewards", { ...auth, method: "PUT", body: { key: "chat", xp: 500 } })).status, 401);
    assert.equal((await s.call("/admin/api/buddy-remove/lines", { ...auth, method: "POST", body: { key: "hello-1" } })).status, 401);
  }
});

test("every section loads, and saving it unchanged changes nothing", async (t) => {
  const s = await start(t);
  const call = await admin(s);
  const tables = { eggs: "buddy_eggs", stages: "buddy_stages", bond: "buddy_bond_levels", rewards: "buddy_rewards", activities: "buddy_activities", milestones: "buddy_milestones", lines: "buddy_templates" };
  for (const id of SECTIONS) {
    const { status, data } = await call("GET", `buddy/${id}`);
    assert.equal(status, 200, id);
    assert.ok(data.items.length && data.fields.length && data.columns.every((c) => data.fields.some((f) => f.id === c)), id);
    const dump = () => s.db.prepare(`SELECT * FROM ${tables[id]} ORDER BY 1`).all().map((r) => Object.fromEntries(Object.entries(r).map(([k, v]) => [k, ["colors", "traits", "story", "content"].includes(k) ? JSON.parse(v) : v])));
    const before = dump();
    for (const item of data.items) {
      const r = await call("PUT", `buddy/${id}`, item);
      assert.equal(r.status, 200, `${id} ${item.key}: ${r.data.error}`);
    }
    assert.deepEqual(dump(), before, id);
  }
  assert.equal((await call("GET", "buddy/users")).status, 404);
  assert.equal((await call("GET", "buddy/__proto__")).status, 404);
});

test("what an admin changes is what players get", async (t) => {
  const s = await start(t);
  const call = await admin(s);
  const item = async (id, key) => (await call("GET", `buddy/${id}`)).data.items.find((i) => i.key === key);
  const token = await s.onboard();
  const app = (method, p, body) => s.call(`/v1/buddy${p}`, { method, token, body: method === "GET" ? undefined : body ?? {} });

  await call("PUT", "buddy/eggs", { ...(await item("eggs", "love")), name: "Rose Egg", colors: { main: "#ff0000", deep: "#110000", glow: "#ffaaaa" } });
  await call("PUT", "buddy/eggs", { ...(await item("eggs", "crystal")), enabled: false });
  const eggs = (await app("GET", "/eggs")).data.eggs;
  assert.equal(eggs.length, 5);
  assert.equal(eggs[0].name, "Rose Egg");
  assert.deepEqual([eggs[0].colors.main, eggs[0].colors.spark], ["#FF0000", "hearts"], "the particle shape survives an edit");
  assert.equal((await app("POST", "/egg", { eggId: "crystal" })).status, 404);

  await call("PUT", "buddy/rewards", { ...(await item("rewards", "hatched")), xp: 40 });
  await call("PUT", "buddy/stages", { ...(await item("stages", 3)), min_xp: 40, name: "Tiny Explorer" });
  await app("POST", "/egg", { eggId: "love" });
  s.db.prepare("UPDATE companions SET nest_at = ?").run(LONG_AGO);
  const born = (await app("POST", "/hatch")).data.buddy;
  assert.equal(born.growth.ready, true);
  assert.equal(born.growth.next.name, "Tiny Explorer");
  assert.equal((await app("POST", "/evolve", { to: 3 })).data.buddy.stage.name, "Tiny Explorer");
});

test("the panel refuses settings that would break growth or hurt players", async (t) => {
  const s = await start(t);
  const call = await admin(s);
  const items = async (id) => Object.fromEntries((await call("GET", `buddy/${id}`)).data.items.map((i) => [i.key, i]));
  const refused = async (method, path, body, want) => { const r = await call(method, path, body); assert.equal(r.status, 400, JSON.stringify(r.data)); assert.match(r.data.error, want); };

  const stages = await items("stages"), bond = await items("bond"), eggs = await items("eggs"), rewards = await items("rewards"), acts = await items("activities"), lines = await items("lines");
  await refused("PUT", "buddy/stages", { ...stages[4], min_xp: 100 }, /more than the one before/);
  await refused("PUT", "buddy/stages", { ...stages[2], min_xp: 5 }, /newborn/);
  await refused("PUT", "buddy/bond", { ...bond[2], min_points: 0 }, /more than the one before/);
  assert.equal(s.db.prepare("SELECT min_xp FROM buddy_stages WHERE stage = 4").get().min_xp, 500, "a refused change is rolled back");
  await refused("PUT", "buddy/rewards", { ...rewards.chat, xp: 1.5 }, /whole number/);
  await refused("PUT", "buddy/rewards", { ...rewards.chat, xp: -3 }, /whole number/);
  await refused("PUT", "buddy/eggs", { ...eggs.love, colors: { ...eggs.love.colors, main: "red;x" } }, /colour/);
  await refused("PUT", "buddy/eggs", { ...eggs.love, ai: "" }, /empty/);
  await refused("PUT", "buddy/lines", { ...lines["hello-1"], text: "You abandoned {buddy}." }, /guilty/);
  await refused("POST", "buddy/lines", { kind: "hello", text: "{buddy} is lonely without you", enabled: true }, /guilty/);
  await refused("PUT", "buddy/activities", { ...acts["q-sky"], content: { options: [{ label: "One", trait: "calm" }] } }, /add 2 to 4/);
  await refused("PUT", "buddy/activities", { ...acts["q-sky"], content: { options: [{ label: "Same", trait: "calm" }, { label: "same", trait: "calm" }] } }, /the same/);
  await refused("POST", "buddy/activities", { kind: "game", title: "New", text: "x", min_stage: 2, enabled: true }, /app update/);
  for (const [i, e] of Object.values(eggs).entries()) if (i < 5) assert.equal((await call("PUT", "buddy/eggs", { ...e, enabled: false })).status, 200);
  await refused("PUT", "buddy/eggs", { ...eggs.crystal, enabled: false }, /At least one egg/);
  assert.equal((await call("POST", "buddy-remove/eggs", { key: "love" })).status, 405);
  assert.equal((await call("POST", "buddy/rewards", rewards.chat)).status, 405);
});

test("new questions, stories, milestones and lines can be added and removed", async (t) => {
  const s = await start(t);
  const call = await admin(s);
  const story = { kind: "story", title: "The kind wind", text: "a wind that carries letters", min_stage: 2, enabled: true, content: { opening: "The wind brings a letter with no name on it.", question: "Who is it for?", options: [{ label: "For us", trait: "affection", ending: "It says hello. We say hello back." }, { label: "For the sea", trait: "curiosity", ending: "The sea reads it twice and smiles." }] } };
  const made = await call("POST", "buddy/activities", story);
  assert.equal(made.status, 201);
  assert.deepEqual(made.data.item.content.options, story.content.options);
  assert.deepEqual(JSON.parse(s.db.prepare("SELECT content FROM buddy_activities WHERE title = 'The kind wind'").get().content).options[0], ["For us", "affection", "It says hello. We say hello back."]);
  assert.equal((await call("POST", "buddy/milestones", { title: "First hello", text: "{buddy} said hello.", counter: "messages", at: 1, xp: 5, bond: 1, enabled: true })).status, 201);
  assert.equal((await call("POST", "buddy/lines", { kind: "home_day", text: "Look, {name}, a feather!", enabled: true })).status, 201);
  assert.equal((await call("POST", "buddy-remove/activities", { key: made.data.item.key })).status, 200);
  assert.equal((await call("POST", "buddy-remove/activities", { key: made.data.item.key })).status, 404);
});

test("the numbers add up: funnel, retention and stage conversion", async (t) => {
  const s = await start(t);
  const call = await admin(s);
  const hatch = async (days) => {
    const token = await s.onboard();
    const app = (method, p, body) => s.call(p, { method, token, body: method === "GET" ? undefined : body ?? {} });
    await app("POST", "/v1/events", { name: "eggs_viewed" });
    await app("POST", "/v1/buddy/egg", { eggId: "dream" });
    const id = (await app("GET", "/v1/me")).data.user.id;
    s.db.prepare("UPDATE companions SET nest_at = ? WHERE user_id = ?").run(LONG_AGO, id);
    const buddy = (await app("POST", "/v1/buddy/hatch")).data.buddy.id;
    s.db.prepare("DELETE FROM buddy_visits WHERE companion_id = ?").run(buddy);
    for (const ago of days) s.db.prepare("INSERT INTO buddy_visits (companion_id, day) VALUES (?,?)").run(buddy, new Date(Date.now() - ago * 864e5).toISOString().slice(0, 10));
    return buddy;
  };
  const a = await hatch([40, 39, 5]); // back on day 1, 7+ and 30+
  await hatch([10, 9]); //               back on day 1, old enough for 7, not for 30
  await hatch([0]); //                   too new to count
  s.db.prepare("INSERT INTO buddy_evolutions (id, companion_id, from_stage, to_stage, created_at) VALUES ('e', ?, 2, 3, '')").run(a);
  const { data } = await call("GET", "buddy/stats");
  assert.deepEqual(data.funnel.map((f) => f.people), [3, 3, 3, 0, 1, 0, 0]);
  assert.deepEqual(data.retention, [{ days: 1, eligible: 2, returned: 2 }, { days: 7, eligible: 2, returned: 1 }, { days: 30, eligible: 1, returned: 1 }]);
  assert.deepEqual(data.byEgg.find((e) => e.id === "dream"), { id: "dream", name: "Dream Egg", species: "Lunabie", chosen: 3, hatched: 3, stage: 2 });
  const users = (await call("GET", "users?q=")).data.users;
  assert.match(users[0].buddy, /Lunabie, newly hatched/i);
});

test("a database from before this feature is upgraded in place, keeping everything", async (t) => {
  const s = await start(t);
  const token = await s.onboard({ firstName: "Mara" });
  const dir = fs.mkdtempSync(path.join(s.dataDir, "old-"));
  s.db.exec(`VACUUM INTO '${path.join(dir, "kindred.db").replaceAll("\\", "/")}'`);
  const old = new DatabaseSync(path.join(dir, "kindred.db"));
  for (const { name } of old.prepare("SELECT name FROM sqlite_master WHERE type = 'table' AND (name LIKE 'buddy_%' OR name IN ('companions','events'))").all().sort((x, y) => (x.name === "companions" || x.name === "buddy_eggs" ? 1 : 0) - (y.name === "companions" || y.name === "buddy_eggs" ? 1 : 0) || (x.name === "buddy_eggs") - (y.name === "buddy_eggs"))) old.exec(`DROP TABLE ${name}`);
  old.exec("PRAGMA user_version = 2");
  old.close();
  const db = openDb(dir);
  assert.equal(db.prepare("SELECT first_name FROM users").get().first_name, "Mara");
  assert.equal(db.prepare("SELECT COUNT(*) n FROM buddy_eggs").get().n, 6);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM stories").get().n, s.db.prepare("SELECT COUNT(*) n FROM stories").get().n);
  assert.equal(db.prepare("PRAGMA foreign_key_check").all().length, 0);
  db.close();
  assert.ok(token);
});
