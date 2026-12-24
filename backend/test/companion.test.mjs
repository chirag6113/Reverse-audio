import test from "node:test";
import assert from "node:assert/strict";
import { start, fakeModel, goodTurn, teenBirthDate } from "./helpers.mjs";

const foli = (over = {}) => JSON.stringify({ reply: "Hello there, reader!", mood: "happy", story: "", ...over });

test("hints need a signed-in player and a known screen", async (t) => {
  const s = await start(t);
  assert.equal((await s.call("/v1/companion/hint?screen=home")).status, 401);
  const token = await s.onboard();
  assert.equal((await s.call("/v1/companion/hint?screen=nowhere", { token })).status, 400);
});

test("home hint suggests a story first, then the one in progress", async (t) => {
  const s = await start(t);
  const token = await s.onboard({ firstName: "Lily" });
  const first = (await s.call("/v1/companion/hint?screen=home", { token })).data.hint;
  assert.equal(first.action.type, "open_story");
  assert.match(first.text, /Lily/);
  assert.equal((await s.call(`/v1/stories/${first.action.id}`, { token })).status, 200);

  const p = (await s.call("/v1/playthroughs", { method: "POST", token, body: { storyId: "rain-on-harbor-street", roleId: "rain-on-harbor-street-partner", playerName: "Lily" } })).data.playthrough;
  const next = (await s.call("/v1/companion/hint?screen=home", { token })).data.hint;
  assert.deepEqual([next.action.type, next.action.id], ["continue_story", p.id]);
});

test("story, play, library and empty-credit hints match the situation", async (t) => {
  const s = await start(t, { settings: { signup_credits: 0, free_credits_daily: 1 } });
  const token = await s.onboard();
  const hint = async (q) => (await s.call(`/v1/companion/hint?${q}`, { token })).data.hint;
  assert.equal((await hint("screen=library")).id, "library-empty");
  assert.match((await hint("screen=story&storyId=a-royal-encounter")).text, /2 roles/);
  assert.equal((await hint("screen=story&storyId=lab-partners")).id, "story-free");
  assert.equal(await hint("screen=story&storyId=does-not-exist"), null);
  const p = (await s.call("/v1/playthroughs", { method: "POST", token, body: { storyId: "lab-partners", roleId: "lab-partners-student", playerName: "Mira" } })).data.playthrough;
  assert.equal((await hint(`screen=play&playthroughId=${p.id}`)).id, "play-first");
  s.db.prepare("UPDATE users SET free_credits = 0, paid_credits = 0").run();
  const empty = await hint("screen=home");
  assert.equal(empty.mood, "worried");
  assert.equal(empty.action.type, "credits");
});

test("home hint runs to the nest when the egg is ready, and to the buddy when it can grow", async (t) => {
  const s = await start(t);
  const token = await s.onboard();
  const hint = async () => (await s.call("/v1/companion/hint?screen=home", { token })).data.hint;
  await s.call("/v1/buddy/egg", { method: "POST", token, body: { eggId: "love" } });
  assert.equal((await hint()).action.type, "open_story"); // still warming: nothing to hurry for
  s.db.prepare("UPDATE companions SET warm_touch = 40, warm_wish = 20, warm_story = 40").run();
  assert.deepEqual([(await hint()).action.type, (await hint()).mood], ["buddy", "excited"]);
  await s.call("/v1/buddy/hatch", { method: "POST", token });
  await s.call("/v1/buddy/name", { method: "POST", token, body: { name: "Pip" } });
  assert.equal((await hint()).action.type, "open_story");
  s.db.prepare("UPDATE companions SET growth_xp = 130").run();
  assert.match((await hint()).text, /Pip/);
  s.db.prepare("UPDATE companions SET growth_xp = 0").run();
  const p = (await s.call("/v1/playthroughs", { method: "POST", token, body: { storyId: "lab-partners", roleId: "lab-partners-student", playerName: "Mira" } })).data.playthrough;
  const both = await hint();
  assert.match(both.text, /^Pip and I kept your page/);
  assert.equal(both.action.id, p.id);
});

test("quick questions are answered from real data without the AI and don't count", async (t) => {
  const model = await fakeModel(() => foli());
  const s = await start(t, { model, settings: { companion_daily_messages: 3 } });
  const token = await s.onboard();
  for (const quick of ["pick", "next", "credits", "how"]) {
    const r = await s.call("/v1/companion/chat", { method: "POST", token, body: { quick } });
    assert.equal(r.status, 200);
    assert.ok(r.data.reply.length > 10);
    assert.equal(r.data.left, 3);
  }
  assert.match((await s.call("/v1/companion/chat", { method: "POST", token, body: { quick: "credits" } })).data.reply, /35 credits/);
  assert.equal((await s.call("/v1/companion/chat", { method: "POST", token, body: { quick: "hack" } })).status, 400);
  assert.equal(model.seen.length, 0);
});

test("chat links only to a real story the reply mentions, and is free", async (t) => {
  const replies = [
    foli({ reply: "You'd love Lab Partners! Rivals with one shared project.", mood: "excited", story: "lab-partners" }),
    foli({ reply: "Try The Vampire Duke, it's wonderful.", story: "the-vampire-duke" }),
    foli({ reply: "Hmm!", mood: "furious" }),
  ];
  const model = await fakeModel((_b, n) => replies[n - 1]);
  const s = await start(t, { model });
  const token = await s.onboard();
  const say = async (message) => (await s.call("/v1/companion/chat", { method: "POST", token, body: { message, screen: "home", history: [{ from: "me", text: "hi" }, { from: "foli", text: "Hello!" }] } })).data;
  const good = await say("something with rivals");
  assert.deepEqual(good.action, { type: "open_story", label: "Open it", id: "lab-partners" });
  assert.equal(good.mood, "excited");
  assert.equal((await say("vampires?")).action, null);
  assert.equal((await say("hm")).mood, "happy");
  assert.equal((await s.call("/v1/me", { token })).data.user.credits.total, 35);
  assert.deepEqual(model.seen[0].body.messages.map((m) => m.role), ["system", "user", "assistant", "user"]);
});

test("under-18s never hear about mature stories", async (t) => {
  const model = await fakeModel(() => foli({ reply: "Try The Corner Office!", story: "the-corner-office" }));
  const s = await start(t, { model });
  const token = await s.onboard({ birthDate: teenBirthDate() });
  const r = await s.call("/v1/companion/chat", { method: "POST", token, body: { message: "office romance?" } });
  assert.equal(r.data.action, null);
  assert.doesNotMatch(model.seen[0].body.messages[0].content, /Corner Office/);
});

test("Foli knows every story by name, and a copied list is asked again instead of shown", async (t) => {
  const replies = [foli({ reply: "Rain on Harbor Street | Rain on Harbor Street | Mystery" }), foli({ reply: "Try The Thirteenth Tuesday!" })];
  const model = await fakeModel((_b, n) => replies[n - 1]);
  const s = await start(t, { model });
  const token = await s.onboard();
  const r = await s.call("/v1/companion/chat", { method: "POST", token, body: { message: "a mystery?" } });
  assert.equal(r.data.reply, "Try The Thirteenth Tuesday!");
  assert.equal(r.data.action.id, "the-thirteenth-tuesday");
  const brief = model.seen[0].body.messages[0].content;
  for (const st of (await s.call("/v1/stories", { token })).data.stories) assert.ok(brief.includes(st.title), st.title);
});

test("chat has a daily limit, checks input, and doesn't count failures", async (t) => {
  let mode = "ok";
  const model = await fakeModel(() => (mode === "ok" ? foli() : "not json"));
  const s = await start(t, { model, settings: { companion_daily_messages: 2 } });
  const token = await s.onboard();
  const say = (message) => s.call("/v1/companion/chat", { method: "POST", token, body: { message } });
  assert.equal((await say("")).status, 400);
  assert.equal((await say("x".repeat(301))).status, 400);
  assert.equal((await say("I want to die")).data.error, "crisis");
  assert.equal((await say("send nude pictures")).data.error, "content");
  mode = "broken";
  assert.equal((await say("hello")).status, 502);
  mode = "ok";
  assert.equal((await say("hello")).data.left, 1);
  assert.equal((await say("hello")).data.left, 0);
  const over = await say("hello");
  assert.deepEqual([over.status, over.data.error], [429, "foli_limit"]);
  const quick = await s.call("/v1/companion/chat", { method: "POST", token, body: { quick: "how" } });
  assert.equal(quick.status, 200);
});

test("the usage count goes away with the account, and stories still work", async (t) => {
  const model = await fakeModel((b) => (/Foli/.test(b.messages[0].content) ? foli() : goodTurn()));
  const s = await start(t, { model });
  const token = await s.onboard();
  await s.call("/v1/companion/chat", { method: "POST", token, body: { message: "hi" } });
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM companion_usage").get().n, 1);
  await s.call("/v1/me", { method: "DELETE", token });
  assert.equal(s.db.prepare("SELECT COUNT(*) n FROM companion_usage").get().n, 0);
});
