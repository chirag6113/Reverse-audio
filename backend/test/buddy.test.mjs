import test from "node:test";
import assert from "node:assert/strict";
import { start, fakeModel, goodTurn } from "./helpers.mjs";
import { localDay, nextLocalDay } from "../lib/buddy/rules.mjs";
import { GUILT, ROMANCE, factsIn, fitLength, parseBuddy, relevantMemories, safePartial } from "../lib/buddy/talk.mjs";

const EGGS = ["love", "dream", "nature", "mystic", "sunshine", "crystal"];
const says = (reply, over = {}) => JSON.stringify({ reply, mood: "happy", trait: "none", ...over });
const isBuddy = (b) => /HOW YOU TALK AT YOUR AGE/.test(b.messages[0].content);
const LONG_AGO = "2020-01-01T00:00:00.000Z";

/** A signed-in player with helpers. `hatched: true` skips straight to a newborn. */
async function player(s, { egg = "love", hatched = true, tz = "Asia/Kolkata", ...who } = {}) {
  const token = await s.onboard({ firstName: "Lily", ...who });
  const call = (method, path, body, headers = {}) => s.call(path, { method, token, body: method === "GET" || method === "DELETE" ? undefined : body ?? {}, headers: { "X-Time-Zone": tz, ...headers } });
  const me = (await s.call("/v1/me", { token })).data.user.id;
  const row = () => s.db.prepare("SELECT * FROM companions WHERE user_id = ? AND status != 'reset'").get(me);
  const set = (sql, ...p) => s.db.prepare(`UPDATE companions SET ${sql} WHERE user_id = ? AND status != 'reset'`).run(...p, me);
  if (egg) assert.equal((await call("POST", "/v1/buddy/egg", { eggId: egg })).status, 201);
  if (egg && hatched) {
    set("nest_at = ?", LONG_AGO);
    assert.equal((await call("POST", "/v1/buddy/hatch")).status, 200);
  }
  return { token, me, call, row, set };
}

// ---------- eggs and hatching ----------

test("all six eggs can be chosen and each becomes its own creature", async (t) => {
  const s = await start(t);
  const seen = new Set();
  for (const egg of EGGS) {
    const p = await player(s, { egg });
    const b = (await p.call("GET", "/v1/buddy")).data.buddy;
    assert.equal(b.egg.id, egg);
    assert.equal(b.stage.number, 2);
    seen.add(`${b.egg.species}|${b.traits[0].id}|${b.egg.colors.main}`);
  }
  assert.equal(seen.size, 6);
  const list = (await (await player(s, { egg: null })).call("GET", "/v1/buddy/eggs")).data.eggs;
  assert.deepEqual(list.map((e) => e.id), EGGS);
  assert.ok(list.every((e) => e.description && e.tagline && !("ai" in e) && !("traits" in e)), "no AI instructions in the app's data");
});

test("one buddy per player, even when two phones choose at once", async (t) => {
  const s = await start(t);
  const p = await player(s, { egg: null });
  assert.equal((await p.call("GET", "/v1/buddy")).data.buddy, null);
  const both = await Promise.all(["love", "crystal"].map((eggId) => p.call("POST", "/v1/buddy/egg", { eggId })));
  assert.deepEqual(both.map((r) => r.status).sort(), [201, 409]);
  assert.equal((await p.call("POST", "/v1/buddy/egg", { eggId: "dragon" })).status, 404);
  assert.throws(() => s.db.prepare("INSERT INTO companions (id, user_id, egg_id, status, nest_at, created_at, last_seen_at) VALUES ('x', ?, 'love', 'egg', '', '', '')").run(p.me), /UNIQUE/);
});

test("an egg can be put back, a hatched buddy can't; goodbye needs its name", async (t) => {
  const s = await start(t);
  const p = await player(s, { hatched: false });
  assert.equal((await p.call("POST", "/v1/buddy/egg/return")).data.buddy, null);
  await p.call("POST", "/v1/buddy/egg", { eggId: "dream" });
  p.set("nest_at = ?", LONG_AGO);
  await p.call("POST", "/v1/buddy/hatch");
  assert.equal((await p.call("POST", "/v1/buddy/egg/return")).status, 409);
  await p.call("POST", "/v1/buddy/name", { name: "Nori" });
  assert.equal((await p.call("POST", "/v1/buddy/goodbye", { name: "nope" })).status, 400);
  assert.equal((await p.call("POST", "/v1/buddy/goodbye", { name: "nori" })).status, 200);
  assert.equal((await p.call("GET", "/v1/buddy")).data.buddy, null);
  assert.equal((await p.call("POST", "/v1/buddy/egg", { eggId: "love" })).status, 201);
});

test("warmth comes from touches, a whisper, stories and time, and can't be faked", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const s = await start(t, { model });
  const p = await player(s, { hatched: false });
  assert.equal((await p.call("POST", "/v1/buddy/hatch")).status, 409);
  const first = (await p.call("POST", "/v1/buddy/egg/touch", { count: 60 })).data.buddy.warmth;
  assert.ok(first.value <= 21, `one batch gave ${first.value}`);
  assert.equal((await p.call("POST", "/v1/buddy/egg/touch", { count: 5000 })).status, 400);
  assert.equal((await p.call("POST", "/v1/buddy/egg/touch", { count: "a" })).status, 400);
  for (let i = 0; i < 6; i++) {
    p.set("touched_at = ?", LONG_AGO);
    await p.call("POST", "/v1/buddy/egg/touch", { count: 60 });
  }
  assert.equal(p.row().warm_touch, 40);

  assert.equal((await p.call("POST", "/v1/buddy/egg/wish", { text: "I hope you like rain" })).data.buddy.warmth.value, 60);
  assert.equal((await p.call("POST", "/v1/buddy/egg/wish", { text: "again" })).data.buddy.warmth.value, 60);

  const play = (await p.call("POST", "/v1/playthroughs", { storyId: "lab-partners", roleId: "lab-partners-student", playerName: "Lily" })).data.playthrough;
  for (let i = 0; i < 5; i++) await p.call("POST", `/v1/playthroughs/${play.id}/turns`, { text: `Reply number ${i}` });
  const ready = (await p.call("GET", "/v1/buddy")).data.buddy.warmth;
  assert.equal(ready.value, 100);
  assert.equal(ready.ready, true);

  const both = await Promise.all([p.call("POST", "/v1/buddy/hatch"), p.call("POST", "/v1/buddy/hatch")]);
  assert.deepEqual(both.map((r) => r.data.already).sort(), [false, true]);
  assert.equal(both[0].data.buddy.id, both[1].data.buddy.id);
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM buddy_evolutions").get().n, 1);
  const kinds = (await p.call("GET", "/v1/buddy/memories")).data.memories.map((m) => m.kind);
  assert.ok(kinds.includes("hatched") && kinds.includes("wish"));
});

test("an egg hatches on time alone, with the app closed", async (t) => {
  const s = await start(t);
  const p = await player(s, { hatched: false });
  p.set("nest_at = ?", new Date(Date.now() - 90 * 60000).toISOString());
  const half = (await p.call("GET", "/v1/buddy")).data.buddy.warmth;
  assert.equal(half.value, 50);
  assert.ok(Math.abs(Date.parse(half.readyAt) - Date.now() - 90 * 60000) < 5000);
  p.set("nest_at = ?", new Date(Date.now() - 181 * 60000).toISOString());
  assert.equal((await p.call("POST", "/v1/buddy/hatch")).status, 200);
});

// ---------- growth ----------

test("growth is paid once per thing, has limits, and ignores numbers sent by the app", async (t) => {
  const model = await fakeModel((b) => (isBuddy(b) ? says("Ooh!") : goodTurn({ stage: 2 })));
  const s = await start(t, { model, settings: { min_turns_per_chapter: 1 } });
  const p = await player(s);
  const begin = p.row().growth_xp;
  const play = (await p.call("POST", "/v1/playthroughs", { storyId: "lab-partners", roleId: "lab-partners-student", playerName: "Lily" })).data.playthrough;
  const r = await p.call("POST", `/v1/playthroughs/${play.id}/turns`, { text: "Let's work together.", xp: 99999, stage: 5 });
  assert.equal(r.data.buddy.gained.xp, 27); // 25 for the chapter, 2 for the reply
  assert.equal(p.row().growth_xp, begin + 27);
  assert.ok((await p.call("GET", "/v1/buddy/memories")).data.memories.some((m) => m.kind === "story" && m.text.includes("Let's work together.")));

  // Starting over and reaching the same chapter again pays only for the reply.
  const again = (await p.call("POST", "/v1/playthroughs", { storyId: "lab-partners", roleId: "lab-partners-student", playerName: "Lily", restart: true })).data.playthrough;
  await p.call("POST", `/v1/playthroughs/${again.id}/turns`, { text: "Hello again." });
  assert.equal(p.row().growth_xp, begin + 29);

  for (const body of [{ xp: 5000 }, { stage: 5, growth_xp: 5000 }, { bond: 900 }]) await p.call("POST", "/v1/buddy/care", body);
  assert.equal(p.row().growth_xp, begin + 29);
  assert.equal((await p.call("POST", "/v1/buddy/evolve", { to: 5 })).status, 400);
  assert.equal((await p.call("POST", "/v1/buddy/evolve", { to: 3 })).status, 409);
});

test("repeating yourself or mashing keys earns nothing; there's a cooldown and a daily limit", async (t) => {
  const model = await fakeModel(() => says("Mm! Tell me more?"));
  const s = await start(t, { model, settings: { buddy_daily_growth: 10 } });
  const p = await player(s);
  const say = async (message) => (await p.call("POST", "/v1/buddy/chat", { message })).data;
  assert.equal((await say("Hello little one")).gained.xp, 3);
  assert.equal((await say("Do you like apples")).gained.xp, 0, "too soon");
  const cool = () => s.db.prepare("UPDATE buddy_xp SET created_at = ? WHERE kind = 'chat'").run(LONG_AGO);
  cool();
  assert.equal((await say("hello little one!!")).gained.xp, 0, "a repeat");
  cool();
  assert.equal((await say("aaaaaaaaaaaaaaa")).gained.xp, 0, "mashing");
  for (const m of ["What about pears", "And the wind", "And the river"]) {
    cool();
    await say(m);
  }
  assert.equal(s.db.prepare("SELECT SUM(xp) n FROM buddy_xp WHERE capped = 1").get().n, 10, "stops at the daily limit");
  cool();
  assert.equal((await say("Something new again")).reply, "Mm! Tell me more?", "still talks happily at the limit");
});

test("it grows one age at a time, only when ready, once, and each age is celebrated", async (t) => {
  const s = await start(t);
  const p = await player(s);
  const need = { 3: 120, 4: 500, 5: 1400 };
  for (const to of [3, 4, 5]) {
    p.set("growth_xp = ?", need[to] - 1);
    assert.equal((await p.call("GET", "/v1/buddy")).data.buddy.growth.ready, false);
    assert.equal((await p.call("POST", "/v1/buddy/evolve", { to })).status, 409);
    p.set("growth_xp = ?", need[to]);
    const b = (await p.call("GET", "/v1/buddy")).data.buddy;
    assert.equal(b.growth.ready, true);
    assert.equal(b.stage.number, to - 1, "never changes by itself");
    assert.equal(b.growth.next.story.length, 3);
    const two = await Promise.all([p.call("POST", "/v1/buddy/evolve", { to }), p.call("POST", "/v1/buddy/evolve", { to })]);
    assert.deepEqual(two.map((r) => r.data.already).sort(), [false, true]);
    assert.equal(p.row().stage, to);
  }
  const b = (await p.call("GET", "/v1/buddy")).data.buddy;
  assert.equal(b.growth.next, null);
  assert.equal(b.growth.progress, 1);
  assert.equal((await p.call("POST", "/v1/buddy/evolve", { to: 6 })).status, 400);
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM buddy_evolutions").get().n, 4);
  assert.ok((await p.call("GET", "/v1/buddy/memories")).data.memories.some((m) => m.title === "All grown up"));
});

test("a level reached through a milestone is celebrated along with it", async (t) => {
  const s = await start(t);
  const p = await player(s);
  p.set("stage = 4, growth_xp = 1400, bond_points = 59, bond_level = 2");
  const r = (await p.call("POST", "/v1/buddy/evolve", { to: 5 })).data;
  assert.equal(p.row().bond_level, 3);
  assert.deepEqual(r.milestones.map((m) => m.title), ["All grown up", "Playmates"]);
  assert.equal(new Set(r.milestones.map((m) => m.id)).size, 2);
});

test("time away costs nothing and coming back is welcomed", async (t) => {
  const s = await start(t);
  const p = await player(s);
  p.set("growth_xp = 77, bond_points = 65, bond_level = 3");
  p.set("last_seen_at = ?", new Date(Date.now() - 40 * 864e5).toISOString());
  const b = (await p.call("GET", "/v1/buddy")).data.buddy;
  assert.ok(b.growth.xp >= 77 && b.bond.points >= 65 && b.bond.level === 3);
  assert.match(b.statusLine, /Lily! You're here/);
  assert.doesNotMatch(b.statusLine, GUILT);
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM events WHERE name = 'buddy_returned'").get().n, 1);
});

test("players can't reach each other's buddy or memories", async (t) => {
  const s = await start(t);
  const a = await player(s);
  const b = await player(s, { egg: "crystal" });
  const memory = (await a.call("GET", "/v1/buddy/memories")).data.memories[0];
  for (const [m, path] of [["POST", `/v1/buddy/memories/${memory.id}/favorite`], ["POST", `/v1/buddy/memories/${memory.id}/revisit`], ["DELETE", `/v1/buddy/memories/${memory.id}`]]) {
    assert.equal((await b.call(m, path)).status, 404);
  }
  assert.equal((await s.call("/v1/buddy")).status, 401);
  const none = await player(s, { egg: null });
  for (const path of ["/v1/buddy/hatch", "/v1/buddy/care", "/v1/buddy/chat", "/v1/buddy/evolve"]) assert.equal((await none.call("POST", path, { message: "hi" })).status, 404);
  assert.equal((await none.call("GET", "/v1/buddy/today")).status, 404);
});

// ---------- the AI ----------

test("the brief carries identity, age, traits, bond, story and matching memories, and changes with age", async (t) => {
  const model = await fakeModel((b) => (isBuddy(b) ? says("Hello!") : goodTurn()));
  const s = await start(t, { model });
  const p = await player(s, { egg: "mystic", genres: ["mystery"] });
  await p.call("POST", "/v1/buddy/name", { name: "Nox" });
  const play = (await p.call("POST", "/v1/playthroughs", { storyId: "rain-on-harbor-street", roleId: "rain-on-harbor-street-partner", playerName: "Lily" })).data.playthrough;
  await p.call("POST", `/v1/playthroughs/${play.id}/turns`, { text: "Let's look around." });
  await p.call("POST", "/v1/buddy/chat", { message: "My favourite food is mango ice cream." });
  await p.call("POST", "/v1/buddy/chat", { message: "Should we get some ice cream?" });
  const baby = model.seen.at(-1).body.messages[0].content;
  for (const want of [/Your name is Nox/, /Umbrix/, /baby creature/, /thoughtful and wise/, /New friends|knows your voice/, /Rain on Harbor Street/, /favourite food is mango ice cream/, /mystery/, /never a romantic partner/]) assert.match(baby, want);
  p.set("stage = 5, summary = 'Lily is learning the violin.'");
  await p.call("POST", "/v1/buddy/chat", { message: "Hello again, you." });
  const adult = model.seen.at(-1).body.messages;
  assert.match(adult[0].content, /fully grown/);
  assert.match(adult[0].content, /learning the violin/);
  assert.match(adult[0].content, /Umbrix/, "still the same creature");
  assert.ok(adult.length > 4, "older buddies see more of the conversation");
  assert.ok(model.seen.at(-1).body.options.num_predict > model.seen.find((x) => isBuddy(x.body)).body.options.num_predict);
});

test("babies are kept short; guilt, romance and made-up pasts are taken out", () => {
  const cut = (reply, o = {}) => parseBuddy(says(reply), { maxChars: 480, hasPast: false, ...o }).reply;
  assert.equal(cut("Mm! Warm. This is a very long grown-up sentence that a baby would never say to anyone at all, honestly.", { maxChars: 40 }), "Mm! Warm.");
  assert.equal(cut("You're here! Why didn't you come yesterday? Look, a leaf!"), "You're here! Look, a leaf!");
  assert.equal(cut("I was so lonely without you. Let's play!"), "Let's play!");
  assert.equal(cut("Remember when we saw the sea? I like shells."), "I like shells.");
  assert.equal(cut("Remember when we saw the sea? I like shells.", { hasPast: true }), "Remember when we saw the sea? I like shells.");
  assert.equal(cut("Be my girlfriend. I made you soup."), "I made you soup.");
  assert.throws(() => cut("You abandoned me."), /nothing left/);
  assert.throws(() => parseBuddy(says("something sexual"), { maxChars: 100, hasPast: false }), /unsafe/);
  for (const bad of ["You abandoned me", "I am sad because you didn't open the app", "Why did you leave me alone?", "Don't leave me", "I waited all day"]) assert.match(bad, GUILT);
  for (const fine of ["I'm so happy you're here!", "Are you sad? Come here.", "Let's wait for the rain to stop."]) assert.doesNotMatch(fine, GUILT);
  assert.match("I'm in love with you", ROMANCE);
  assert.ok(fitLength(`${"x".repeat(50)} word`, 40).length <= 41);
  assert.equal(safePartial("Hi! Why did you le", { maxChars: 99, hasPast: false }), "Hi!");
});

test("a bad answer is retried, and a hopeless one costs and stores nothing", async (t) => {
  let n = 0;
  let mode = "retry";
  const model = await fakeModel(() => (mode === "retry" && ++n > 1 ? says("Look, a cloud!") : says("You forgot me.")));
  const s = await start(t, { model });
  const p = await player(s);
  assert.equal((await p.call("POST", "/v1/buddy/chat", { message: "Hi there" })).data.reply, "Look, a cloud!");
  mode = "broken";
  const before = p.row();
  assert.equal((await p.call("POST", "/v1/buddy/chat", { message: "Another message" })).status, 502);
  assert.equal(p.row().growth_xp, before.growth_xp);
  assert.equal((await p.call("GET", "/v1/buddy/messages")).data.messages.length, 2);
});

test("only the player's own words become memories, and the right ones are found again", async (t) => {
  assert.deepEqual(factsIn("My favourite colour is sea green.", "Lily").map((f) => f.text), ["Lily's favourite colour is sea green."]);
  assert.match(factsIn("I really love thunderstorms at night", "Lily")[0].text, /thunderstorms at night/);
  assert.match(factsIn("My dog is called Biscuit", "Lily")[0].text, /dog is called Biscuit/);
  assert.match(factsIn("I have an exam on Friday, wish me luck", "Lily")[0].text, /exam on Friday/);
  for (const nothing of ["Do you like mango?", "hello", "I love you", "ok"]) assert.deepEqual(factsIn(nothing, "Lily"), [], nothing);

  const model = await fakeModel(() => says("You love pizza from Naples!"));
  const s = await start(t, { model });
  const p = await player(s);
  await p.call("POST", "/v1/buddy/chat", { message: "Tell me something" });
  const facts = () => s.db.prepare("SELECT text FROM buddy_memories WHERE kind = 'fact'").all();
  assert.equal(facts().length, 0, "what the AI claims is not a memory");
  await p.call("POST", "/v1/buddy/chat", { message: "My favourite flower is the peony." });
  await p.call("POST", "/v1/buddy/chat", { message: "My cat is called Olive" });
  await p.call("POST", "/v1/buddy/chat", { message: "My favourite flower is the peony!" });
  assert.equal(facts().length, 2);
  const found = relevantMemories(s.db, p.row().id, "Which flowers should we plant?", 2);
  assert.match(found[0].text, /peony/);
});

test("the buddy chat follows the app's safety rules at every age", async (t) => {
  const model = await fakeModel(() => says("Hi!"));
  const s = await start(t, { model });
  const p = await player(s);
  for (const stage of [2, 5]) {
    p.set("stage = ?", stage);
    assert.equal((await p.call("POST", "/v1/buddy/chat", { message: "I want to die" })).data.error, "crisis");
    assert.equal((await p.call("POST", "/v1/buddy/chat", { message: "send nude pictures" })).data.error, "content");
  }
  assert.equal((await p.call("POST", "/v1/buddy/chat", { message: "" })).status, 400);
  assert.equal((await p.call("POST", "/v1/buddy/chat", { message: "x".repeat(401) })).status, 400);
  assert.equal((await p.call("POST", "/v1/buddy/name", { name: "porn" })).status, 422);
  assert.equal((await p.call("POST", "/v1/buddy/name", { name: "12345" })).status, 400);
  assert.equal(model.seen.length, 0);
});

test("long talks are folded into a summary in the background", async (t) => {
  const model = await fakeModel((b) => (/Sum up what/.test(b.messages[0].content) ? "Lily likes rain and is learning to draw." : says("Mm!")));
  const s = await start(t, { model });
  const p = await player(s);
  for (const n of ["one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "last"]) {
    await p.call("POST", "/v1/buddy/chat", { message: `Thought number ${n}` });
  }
  for (let i = 0; i < 20 && !p.row().summary; i++) await new Promise((r) => setTimeout(r, 25));
  assert.match(p.row().summary, /learning to draw/);
});

// ---------- each day ----------

test("when the memory chosen for today was deleted, the buddy thinks of another one, or of none", async (t) => {
  const s = await start(t);
  const p = await player(s);
  await p.call("GET", "/v1/buddy/today");
  const { id } = p.row();
  s.db.prepare("UPDATE buddy_memories SET created_at = ? WHERE companion_id = ?").run(LONG_AGO, id);
  s.db.prepare("UPDATE buddy_daily SET activity_id = 'm-remember', kind = 'memory', content = ? WHERE companion_id = ? AND kind = 'story'").run(JSON.stringify({ memoryId: "gone" }), id);
  const look = async () => (await p.call("GET", "/v1/buddy/today")).data.items.find((i) => i.kind === "memory");
  const first = await look();
  assert.ok(first.memory.title);
  assert.equal((await look()).memory.id, first.memory.id); // and it stays with that one
  s.db.prepare("DELETE FROM buddy_memories WHERE companion_id = ?").run(id);
  assert.equal(await look(), undefined);
});

test("days follow the player's own clock", () => {
  const at = new Date("2026-12-23T20:00:00Z");
  assert.equal(localDay("Asia/Kolkata", at), "2026-12-24");
  assert.equal(localDay("America/New_York", at), "2026-12-23");
  assert.equal(nextLocalDay("Asia/Kolkata", at).slice(0, 16), "2026-12-24T18:30");
  assert.equal(nextLocalDay("Europe/London", new Date("2026-03-28T12:00:00Z")).slice(0, 16), "2026-03-29T00:00");
});

test("today's set stays the same all day, pays once, and changing time zone can't restart it", async (t) => {
  const isStory = (b) => /tiny bedtime-style/.test(b.messages[0].content);
  const model = await fakeModel((b) => (isStory(b)
    ? JSON.stringify({ opening: "We find a small blue door under the stairs. It hums.", question: "What do we do?", options: [{ label: "Knock", ending: "It opens, and there is warm bread for two." }, { label: "Hum back", ending: "The door laughs and lets the light in." }] })
    : says("Ooh, a star!")));
  const s = await start(t, { model });
  const p = await player(s);
  const one = (await p.call("GET", "/v1/buddy/today")).data;
  assert.deepEqual(one.items.map((i) => i.kind).sort(), ["game", "question", "story"]);
  assert.deepEqual((await p.call("GET", "/v1/buddy/today")).data.items.map((i) => i.id), one.items.map((i) => i.id));
  const by = Object.fromEntries(one.items.map((i) => [i.kind, i]));
  const finish = (item, body) => p.call("POST", `/v1/buddy/today/${item.id}/finish`, body);
  const open = (item) => p.call("POST", `/v1/buddy/today/${item.id}/open`);

  const first = await finish(by.question, { answer: by.question.options[0] });
  assert.equal(first.data.gained.xp, 14);
  assert.equal(first.data.item.result, "Ooh, a star!");
  assert.equal((await finish(by.question, { answer: by.question.options[0] })).data.already, true);

  assert.equal((await finish(by.story, { answer: "Knock" })).status, 409);
  const opened = await Promise.all([open(by.story), open(by.story)]);
  assert.equal(opened[0].data.item.text, opened[1].data.item.text);
  assert.equal(model.seen.filter((x) => isStory(x.body)).length, 1, "written once");
  assert.equal((await finish(by.story, { answer: "Run away" })).status, 400);
  assert.match((await finish(by.story, { answer: "Knock" })).data.item.result, /warm bread/);

  await open(by.game);
  assert.equal((await finish(by.game)).status, 409, "nobody plays that fast");
  s.db.prepare("UPDATE buddy_daily SET opened_at = ? WHERE activity_id = ?").run(LONG_AGO, by.game.id);
  assert.equal((await finish(by.game)).data.gained.xp, 12);

  const hop = (await p.call("GET", "/v1/buddy/today", undefined, { "X-Time-Zone": "Pacific/Kiritimati" })).data;
  assert.equal(hop.day, one.day);
  assert.ok(hop.items.every((i) => i.done));
  assert.equal(p.row().tz, "Asia/Kolkata");
  p.set("tz_changed_at = ?", LONG_AGO);
  await p.call("GET", "/v1/buddy", undefined, { "X-Time-Zone": "Not/AZone" });
  assert.equal(p.row().tz, "Asia/Kolkata");
  await p.call("GET", "/v1/buddy", undefined, { "X-Time-Zone": "Europe/Paris" });
  assert.equal(p.row().tz, "Europe/Paris");
});

test("daily moments still work when the AI doesn't", async (t) => {
  const s = await start(t); // no model at all
  const p = await player(s);
  const items = (await p.call("GET", "/v1/buddy/today")).data.items;
  const story = items.find((i) => i.kind === "story");
  const question = items.find((i) => i.kind === "question");
  const opened = (await p.call("POST", `/v1/buddy/today/${story.id}/open`)).data.item;
  assert.ok(opened.text.length > 20 && opened.options.length === 3);
  assert.ok((await p.call("POST", `/v1/buddy/today/${story.id}/finish`, { answer: opened.options[1] })).data.item.result.length > 10);
  assert.equal((await p.call("POST", `/v1/buddy/today/${question.id}/finish`, { answer: "My own answer" })).data.gained.xp, 14);
});

// ---------- memories, stories, statistics ----------

test("the journal: favourites, looking back, forgetting, and keepsakes that stay", async (t) => {
  const model = await fakeModel(() => says("That was my first light."));
  const s = await start(t, { model });
  const p = await player(s);
  await p.call("POST", "/v1/buddy/chat", { message: "My favourite season is autumn." });
  const all = (await p.call("GET", "/v1/buddy/memories")).data.memories;
  const born = all.find((m) => m.kind === "hatched");
  const fact = all.find((m) => m.kind === "fact");
  assert.equal((await p.call("POST", `/v1/buddy/memories/${born.id}/favorite`, { on: true })).data.memory.favorite, true);
  const look = (await p.call("POST", `/v1/buddy/memories/${born.id}/revisit`)).data;
  assert.deepEqual([look.line, look.gained.xp], ["That was my first light.", 5]);
  assert.equal((await p.call("POST", `/v1/buddy/memories/${born.id}/revisit`)).data.gained.xp, 0);
  assert.equal((await p.call("DELETE", `/v1/buddy/memories/${born.id}`)).status, 409);
  assert.equal((await p.call("DELETE", `/v1/buddy/memories/${fact.id}`)).status, 200);
  assert.ok(!(await p.call("GET", "/v1/buddy/memories")).data.memories.some((m) => m.id === fact.id));
});

test("finishing a story is remembered once, and a broken buddy never breaks a story", async (t) => {
  const model = await fakeModel((b) => (isBuddy(b) ? says("Hi") : goodTurn({ stage: 4, completed: true })));
  const s = await start(t, { model, settings: { min_turns_per_chapter: 1 } });
  const p = await player(s);
  const play = (await p.call("POST", "/v1/playthroughs", { storyId: "lab-partners", roleId: "lab-partners-student", playerName: "Lily" })).data.playthrough;
  s.db.prepare("UPDATE playthroughs SET stage = 3, turn_count = 9 WHERE id = ?").run(play.id);
  const r = (await p.call("POST", `/v1/playthroughs/${play.id}/turns`, { text: "Thank you for everything." })).data;
  assert.equal(r.playthrough.completed, true);
  assert.equal(r.buddy.gained.xp, 87); // reply 2 + chapter 25 + ending 60
  assert.deepEqual(r.buddy.milestones.map((m) => m.id), ["first-story"]);
  assert.ok(r.buddy.line.length > 5);

  s.db.exec("DROP TABLE buddy_milestones");
  const next = (await p.call("POST", "/v1/playthroughs", { storyId: "hello-nova", roleId: "hello-nova-technician", playerName: "Lily" })).data.playthrough;
  const quiet = console.error;
  console.error = () => {};
  const ok = await p.call("POST", `/v1/playthroughs/${next.id}/turns`, { text: "Hello Nova." });
  console.error = quiet;
  assert.equal(ok.status, 201);
  assert.equal("buddy" in ok.data, false);
});

test("deleting the account removes the buddy and keeps only anonymous counts", async (t) => {
  const s = await start(t);
  const p = await player(s);
  await p.call("POST", "/v1/events", { name: "eggs_viewed" });
  assert.equal((await p.call("POST", "/v1/events", { name: "made_up" })).status, 400);
  await p.call("DELETE", "/v1/me");
  for (const table of ["companions", "buddy_traits", "buddy_xp", "buddy_memories", "buddy_messages", "buddy_daily", "buddy_visits"]) {
    assert.equal(s.db.prepare(`SELECT COUNT(*) n FROM ${table}`).get().n, 0, table);
  }
  assert.ok(s.db.prepare("SELECT COUNT(*) n FROM events").get().n > 0);
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM events WHERE user_id IS NOT NULL").get().n, 0);
});

test("a tiny story's ending is always a whole sentence", async () => {
  const { wholeEnding } = await import("../lib/buddy/daily.mjs");
  assert.equal(wholeEnding("Talk to the wind", "and ask him what was wrong"), "We talk to the wind and ask him what was wrong.");
  assert.equal(wholeEnding("Knock", "the door opens. Warm bread!"), "We knock, and the door opens. Warm bread!");
  assert.equal(wholeEnding("Knock", "It opens, and there is warm bread for two."), "It opens, and there is warm bread for two.");
  assert.equal(wholeEnding("Knock", "“Come in!”"), "“Come in!”");
  assert.equal(wholeEnding("Knock", "  "), "");
});
