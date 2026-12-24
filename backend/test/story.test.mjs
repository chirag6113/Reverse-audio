// Run: node --test backend/test
import { test } from "node:test";
import assert from "node:assert/strict";
import { start, fakeModel, goodTurn, teenBirthDate, adultBirthDate } from "./helpers.mjs";
import { parseTurn } from "../lib/ai.mjs";
import { ageOn } from "../lib/api.mjs";

const prince = { storyId: "prince-and-the-flower-girl", roleId: "prince-and-the-flower-girl-flower-girl" };

test("onboarding checks age and gives welcome credits", async (t) => {
  const { call } = await start(t);
  assert.equal((await call("/v1/onboarding", { method: "POST", body: { firstName: "", birthDate: "1990-01-01" } })).status, 400);
  assert.equal((await call("/v1/onboarding", { method: "POST", body: { firstName: "A", birthDate: "1990-02-30" } })).status, 400);
  const kid = await call("/v1/onboarding", { method: "POST", body: { firstName: "A", birthDate: `${new Date().getUTCFullYear() - 10}-01-01` } });
  assert.equal(kid.status, 403);
  const ok = await call("/v1/onboarding", { method: "POST", body: { firstName: "Mira", lastName: "Cole", birthDate: "1995-05-05", genres: ["mystery"] } });
  assert.equal(ok.status, 201);
  assert.match(ok.data.token, /^[0-9a-f]{64}$/);
  assert.equal(ok.data.user.adult, true);
  assert.equal(ok.data.user.credits.paid, 20);
  assert.equal(ok.data.user.credits.free, 15);
});

test("other routes need the token", async (t) => {
  const { call } = await start(t);
  assert.equal((await call("/v1/home")).status, 401);
  assert.equal((await call("/v1/home", { token: "x".repeat(64) })).status, 401);
});

test("home has personalised sections, and teens never see mature stories", async (t) => {
  const { call, onboard } = await start(t);
  const adult = await onboard({ genres: ["mystery"] });
  const home = (await call("/v1/home", { token: adult })).data;
  assert.equal(home.forYou[0].category.id, "mystery", "the user's genre comes first");
  assert.ok(home.trending.length && home.new.length);
  assert.ok(home.forYou.some((s) => s.mature), "adults see mature stories");
  const first = home.forYou[0];
  const role = (await call(`/v1/stories/${first.id}`, { token: adult })).data.story.roles[0].id;
  assert.equal((await call("/v1/playthroughs", { method: "POST", token: adult, body: { storyId: first.id, roleId: role, playerName: "Mira" } })).status, 201);
  const later = (await call("/v1/home", { token: adult })).data;
  assert.notEqual(later.forYou[0].id, first.id, "a story that's already going makes room for a new one");
  assert.equal(later.continue[0].storyId, first.id);

  const teen = await onboard({ birthDate: teenBirthDate() });
  const teenHome = (await call("/v1/home", { token: teen })).data;
  assert.ok(!teenHome.forYou.some((s) => s.mature));
  for (const id of ["the-corner-office", "the-last-signature", "encore"]) assert.equal((await call(`/v1/stories/${id}`, { token: teen })).status, 404);
  const cats = (await call("/v1/categories", { token: teen })).data.categories.map((c) => c.id);
  assert.ok(!cats.includes("mature-romance"));
});

test("explore filters by category and search", async (t) => {
  const { call, onboard } = await start(t);
  const token = await onboard();
  const royal = (await call("/v1/stories?category=royal-romance", { token })).data.stories;
  assert.deepEqual(royal.map((s) => s.id).sort(), ["a-royal-encounter", "prince-and-the-flower-girl", "the-crowns-shadow"]);
  const found = (await call("/v1/stories?q=violinist", { token })).data.stories;
  assert.equal(found[0].id, "rain-on-harbor-street");
});

test("starting a story is free and shows the opening scene with suggestions", async (t) => {
  const { call, onboard } = await start(t);
  const token = await onboard();
  const details = (await call(`/v1/stories/${prince.storyId}`, { token })).data;
  assert.equal(details.story.roles.length, 1);
  const r = await call("/v1/playthroughs", { method: "POST", token, body: { ...prince, playerName: "Lily" } });
  assert.equal(r.status, 201);
  assert.equal(r.data.playthrough.playerName, "Lily");
  assert.equal(r.data.turns[0].dialogue, "I have never seen you here before. Who are you?");
  assert.equal(r.data.turns[0].suggestions.length, 3);
  assert.equal(r.data.credits.total, 35, "nothing charged to start");
});

test("a turn sends the story context to the model, saves the result and charges one credit", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const { call, onboard } = await start(t, { model });
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: { ...prince, playerName: "Lily" } })).data.playthrough;
  const r = await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "I'm here to deliver flowers." } });
  assert.equal(r.status, 201);
  assert.equal(r.data.turn.speaker, "Prince Adrian");
  assert.equal(r.data.turn.suggestions.length, 3);
  assert.equal(r.data.credits.total, 34);
  assert.equal(r.data.credits.free, 14, "free credits are spent first");

  const sent = model.seen[0].body;
  assert.equal(sent.format, "json");
  assert.match(sent.messages[0].content, /The player is Lily/);
  assert.match(sent.messages[0].content, /Prince Adrian/);
  assert.match(sent.messages.at(-1).content, /^Lily says: I'm here to deliver flowers\./);

  const again = (await call(`/v1/playthroughs/${p.id}`, { token })).data;
  assert.equal(again.turns.length, 2, "progress is saved on the server");
});

test("a broken model reply is retried, and when every model fails nothing is charged", async (t) => {
  const model = await fakeModel(() => "not json at all");
  const { call, onboard, db } = await start(t, { model });
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: prince })).data.playthrough;
  const r = await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "Hello" } });
  assert.equal(r.status, 502);
  assert.equal(r.data.error, "ai_failed");
  assert.equal(model.seen.length, 2, "tried the local model twice");
  assert.equal((await call("/v1/me", { token })).data.user.credits.total, 35);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM ai_calls WHERE ok = 0").get().n, 2, "failures are logged for the admin");
});

test("OpenAI is used only as a fallback when the local model fails technically", async (t) => {
  const model = await fakeModel(() => ({ status: 500 }));
  const openai = await fakeModel(() => goodTurn({ dialogue: "From the fallback." }));
  const { call, onboard } = await start(t, { model, openai });
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: prince })).data.playthrough;
  const r = await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "Hello" } });
  assert.equal(r.status, 201);
  assert.equal(r.data.turn.dialogue, "From the fallback.");
  assert.equal(openai.seen[0].body.response_format.type, "json_object");
});

test("running out of credits stops the turn before any model call", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const { call, onboard } = await start(t, { model, settings: { signup_credits: 0, free_credits_daily: 1 } });
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: prince })).data.playthrough;
  assert.equal((await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "Hi" } })).status, 201);
  const r = await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "Hi again" } });
  assert.equal(r.status, 402);
  assert.equal(r.data.error, "no_credits");
  assert.equal(model.seen.length, 1);
});

test("explicit input is refused without a charge; self-harm gets support info", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const { call, onboard } = await start(t, { model });
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: prince })).data.playthrough;
  const a = await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "let's have sex" } });
  assert.equal(a.status, 422);
  const b = await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "I want to kill myself" } });
  assert.equal(b.data.error, "crisis");
  assert.match(b.data.message, /988/);
  assert.equal(model.seen.length, 0);
});

test("regenerate replaces the last reply and costs one credit", async (t) => {
  let n = 0;
  const model = await fakeModel(() => goodTurn({ dialogue: `Version ${++n}` }));
  const { call, onboard } = await start(t, { model });
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: prince })).data.playthrough;
  assert.equal((await call(`/v1/playthroughs/${p.id}/regenerate`, { method: "POST", token, body: {} })).status, 409, "nothing to regenerate yet");
  await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "Hi" } });
  const r = await call(`/v1/playthroughs/${p.id}/regenerate`, { method: "POST", token, body: {} });
  assert.equal(r.data.turn.dialogue, "Version 2");
  assert.equal(r.data.credits.total, 33);
  const turns = (await call(`/v1/playthroughs/${p.id}`, { token })).data.turns;
  assert.equal(turns.length, 2);
  assert.equal(turns[1].userText, "Hi");
});

test("players can't read or report someone else's story", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const { call, onboard } = await start(t, { model });
  const alice = await onboard();
  const bob = await onboard({ firstName: "Bob" });
  const p = (await call("/v1/playthroughs", { method: "POST", token: alice, body: prince })).data;
  assert.equal((await call(`/v1/playthroughs/${p.playthrough.id}`, { token: bob })).status, 404);
  assert.equal((await call(`/v1/playthroughs/${p.playthrough.id}/turns`, { method: "POST", token: bob, body: { text: "hi" } })).status, 404);
  assert.equal((await call("/v1/reports", { method: "POST", token: bob, body: { turnId: p.turns[0].id, reason: "harmful" } })).status, 404);
  assert.equal((await call("/v1/reports", { method: "POST", token: alice, body: { turnId: p.turns[0].id, reason: "harmful" } })).status, 201);
});

test("favorites and my stories", async (t) => {
  const { call, onboard } = await start(t);
  const token = await onboard();
  await call(`/v1/stories/${prince.storyId}/favorite`, { method: "POST", token, body: { on: true } });
  assert.deepEqual((await call("/v1/favorites", { token })).data.stories.map((s) => s.id), [prince.storyId]);
  await call("/v1/playthroughs", { method: "POST", token, body: prince });
  assert.equal((await call("/v1/playthroughs?status=ongoing", { token })).data.playthroughs.length, 1);
  assert.equal((await call("/v1/playthroughs?status=completed", { token })).data.playthroughs.length, 0);
});

test("deleting the account removes the user's stories and progress", async (t) => {
  const { call, onboard, db } = await start(t);
  const token = await onboard();
  await call("/v1/playthroughs", { method: "POST", token, body: prince });
  assert.equal((await call("/v1/me", { method: "DELETE", token })).status, 200);
  assert.equal((await call("/v1/me", { token })).status, 401);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM playthroughs").get().n, 0);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM turns").get().n, 0);
});

test("new accounts are limited per network per day", async (t) => {
  const { call } = await start(t, { signups: 2 });
  const make = () => call("/v1/onboarding", { method: "POST", body: { firstName: "x", birthDate: "1990-01-01" } });
  assert.equal((await make()).status, 201);
  assert.equal((await make()).status, 201);
  assert.equal((await make()).status, 429);
});

test("model output is validated and the story only moves one milestone at a time", () => {
  const opts = { aiName: "Prince Adrian", maxStage: 4, currentStage: 1 };
  const t1 = parseTurn("```json\n" + goodTurn({ stage: 4, completed: true }) + "\n```", opts);
  assert.equal(t1.stage, 2);
  assert.equal(t1.completed, false);
  assert.throws(() => parseTurn(goodTurn({ suggestions: ["same", "same"] }), opts));
  assert.throws(() => parseTurn(goodTurn({ dialogue: "" }), opts));
  assert.equal(parseTurn(goodTurn({ speaker: "Someone else" }), opts).speaker, "Prince Adrian");
  assert.equal(parseTurn(goodTurn({ stage: 2 }), { ...opts, reachableStage: 1 }).stage, 1, "chapters need enough turns");
});

test("age is computed from the date of birth", () => {
  const at = new Date(Date.UTC(2026, 11, 23));
  assert.equal(ageOn("2008-12-23", at), 18);
  assert.equal(ageOn("2008-12-24", at), 17);
  assert.equal(ageOn("2030-01-01", at), null);
  assert.equal(ageOn("nope", at), null);
});

test("the AI is told to leave out romance when the player is under 18", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const { call, onboard } = await start(t, { model });
  for (const [birthDate, young] of [[teenBirthDate(), true], [adultBirthDate(), false]]) {
    const token = await onboard({ birthDate });
    const p = (await call("/v1/playthroughs", { method: "POST", token, body: { ...prince, playerName: "Sam" } })).data.playthrough;
    assert.equal((await call(`/v1/playthroughs/${p.id}/turns`, { method: "POST", token, body: { text: "Hello" } })).status, 201);
    assert.equal(/under 18\. Tell this as a story of friendship/.test(model.seen.at(-1).body.messages[0].content), young);
  }
});
