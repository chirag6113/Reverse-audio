// Run: node --test backend/test
import { test } from "node:test";
import assert from "node:assert/strict";
import { start, fakeModel, goodTurn } from "./helpers.mjs";
import { writeAdmin, readAdmin, verifyPassword, MAX_FAILURES } from "../lib/auth.mjs";

const newStory = {
  title: "The Lighthouse Keeper",
  tagline: "A storm, a lighthouse, and a keeper with a secret.",
  intro: "Your boat washes up on a tiny island. The only light belongs to its keeper.",
  categoryId: "mystery",
  background: "A remote island. The storm will last three days.",
  rules: "Gentle mystery. No gore.",
  milestones: ["Shelter from the storm", "The keeper's secret", "The rescue boat"],
  status: "draft",
  roles: [{
    label: "Play as the castaway", playerRole: "A sailor washed ashore", aiName: "Keeper Bram",
    aiPersonality: "Gruff, kind underneath, hiding a sad secret.",
    openingScene: "Lightning shows a figure with a lantern on the rocks.",
    openingLine: "You'll freeze out here. Inside, quick.",
    openingSuggestions: ["Thank you!", "Who are you?", "Where am I?"],
  }],
};

test("the admin password is stored only as a salted hash", async (t) => {
  const { dataDir } = await start(t);
  await writeAdmin(dataDir, "admin", "a-long-test-password");
  const rec = await readAdmin(dataDir);
  assert.ok(!JSON.stringify(rec).includes("a-long-test-password"));
  assert.equal(await verifyPassword("a-long-test-password", rec), true);
  await assert.rejects(writeAdmin(dataDir, "admin", "short"), /at least/);
});

test("admin APIs need a session; app users can't use them", async (t) => {
  const { call, onboard } = await start(t);
  const token = await onboard();
  assert.equal((await call("/admin/api/overview")).status, 401);
  assert.equal((await call("/admin/api/overview", { token })).status, 401);
});

test("login sets a strict session cookie; wrong passwords lock the login", async (t) => {
  const { call, adminCookie } = await start(t);
  const cookie = await adminCookie();
  assert.match(cookie, /^kindred_admin=[0-9a-f]{64}$/);
  for (let i = 0; i < MAX_FAILURES; i++) await call("/admin/api/login", { method: "POST", body: { username: "admin", password: "wrong" + i } });
  assert.equal((await call("/admin/api/login", { method: "POST", body: { username: "admin", password: "wrong" } })).status, 429);
});

test("an admin can create a story with roles, publish it, and players see it", async (t) => {
  const { call, adminCookie, onboard } = await start(t);
  const cookie = await adminCookie();
  const token = await onboard();

  const bad = await call("/admin/api/stories", { method: "POST", cookie, body: { ...newStory, milestones: [] } });
  assert.equal(bad.status, 400);

  const created = await call("/admin/api/stories", { method: "POST", cookie, body: newStory });
  assert.equal(created.status, 201);
  const id = created.data.story.id;
  assert.equal(id, "the-lighthouse-keeper");
  assert.equal((await call(`/v1/stories/${id}`, { token })).status, 404, "drafts are hidden from players");

  const story = created.data.story;
  await call(`/admin/api/stories/${id}`, { method: "PUT", cookie, body: { ...story, status: "published" } });
  assert.equal((await call(`/v1/stories/${id}`, { token })).status, 200);

  const play = await call("/v1/playthroughs", { method: "POST", token, body: { storyId: id, roleId: story.roles[0].id } });
  assert.equal(play.data.turns[0].dialogue, "You'll freeze out here. Inside, quick.");

  const del = await call(`/admin/api/stories/${id}`, { method: "DELETE", cookie });
  assert.equal(del.status, 409, "stories with player progress can't be deleted");
  const removeRole = await call(`/admin/api/stories/${id}`, { method: "PUT", cookie, body: { ...story, status: "published", roles: [{ ...story.roles[0], id: undefined, label: "New role" }] } });
  assert.equal(removeRole.status, 409, "roles in use can't be removed");
});

test("categories: add, rename, and no deleting while stories use them", async (t) => {
  const { call, adminCookie } = await start(t);
  const cookie = await adminCookie();
  const c = await call("/admin/api/categories", { method: "POST", cookie, body: { name: "Sci-fi Romance" } });
  assert.equal(c.data.category.id, "sci-fi-romance");
  assert.equal((await call("/admin/api/categories/sci-fi-romance", { method: "PUT", cookie, body: { name: "Space Romance" } })).status, 200);
  assert.equal((await call("/admin/api/categories/mystery", { method: "DELETE", cookie })).status, 409);
  assert.equal((await call("/admin/api/categories/sci-fi-romance", { method: "DELETE", cookie })).status, 200);
});

test("users: search, paginate, and adjust credits with a note", async (t) => {
  const { call, adminCookie, onboard } = await start(t);
  const cookie = await adminCookie();
  const token = await onboard({ firstName: "Zara" });
  const list = (await call("/admin/api/users?q=zara", { cookie })).data;
  assert.equal(list.total, 1);
  const id = list.users[0].id;
  assert.equal((await call(`/admin/api/users/${id}/credits`, { method: "POST", cookie, body: { delta: 50 } })).status, 400, "a note is required");
  assert.equal((await call(`/admin/api/users/${id}/credits`, { method: "POST", cookie, body: { delta: 50, note: "support refund" } })).status, 200);
  assert.equal((await call("/v1/me", { token })).data.user.credits.paid, 70);
  assert.equal((await call(`/admin/api/users/${id}/credits`, { method: "POST", cookie, body: { delta: -500, note: "x" } })).status, 400);
});

test("settings are validated and change the app's limits", async (t) => {
  const { call, adminCookie } = await start(t);
  const cookie = await adminCookie();
  assert.equal((await call("/admin/api/settings", { method: "PUT", cookie, body: { free_credits_daily: -1 } })).status, 400);
  const r = await call("/admin/api/settings", { method: "PUT", cookie, body: { signup_credits: 3, style_prompt: "Short and sweet." } });
  assert.equal(r.data.settings.signup_credits, 3);
  const user = await call("/v1/onboarding", { method: "POST", body: { firstName: "New", birthDate: "1990-01-01" } });
  assert.equal(user.data.user.credits.paid, 3);
});

test("reports, overview, AI usage and story analytics reflect real activity", async (t) => {
  const model = await fakeModel(() => goodTurn());
  const { call, adminCookie, onboard } = await start(t, { model });
  const cookie = await adminCookie();
  const token = await onboard();
  const p = (await call("/v1/playthroughs", { method: "POST", token, body: { storyId: "prince-and-the-flower-girl", roleId: "prince-and-the-flower-girl-flower-girl" } })).data;
  const turn = (await call(`/v1/playthroughs/${p.playthrough.id}/turns`, { method: "POST", token, body: { text: "Hello" } })).data.turn;
  await call("/v1/reports", { method: "POST", token, body: { turnId: turn.id, reason: "confusing", note: "made no sense" } });

  const o = (await call("/admin/api/overview", { cookie })).data;
  assert.equal(o.users, 1);
  assert.equal(o.turnsToday, 1);
  assert.equal(o.creditsSpentToday, 1);
  assert.equal(o.openReports, 1);
  assert.equal(o.days.length, 14);
  assert.deepEqual(o.days.at(-1), { day: new Date().toISOString().slice(0, 10), replies: 1, players: 1, joined: 1 });
  assert.deepEqual(o.days[0], { day: new Date(Date.now() - 13 * 864e5).toISOString().slice(0, 10), replies: 0, players: 0, joined: 0 }, "a day without players is there too");
  assert.deepEqual(o.topStories, [{ id: "prince-and-the-flower-girl", title: "The Prince and the Flower Girl", cover: "/media/characters/adrian.jpg", replies: 1, players: 1 }]);
  assert.equal(o.latestReports[0].reason, "confusing");
  assert.equal(o.latestReports[0].storyTitle, "The Prince and the Flower Girl");

  const reports = (await call("/admin/api/reports?status=open", { cookie })).data.reports;
  assert.match(reports[0].content, /Prince Adrian/);
  await call("/admin/api/reports/status", { method: "POST", cookie, body: { ids: [reports[0].id], status: "resolved" } });
  assert.equal((await call("/admin/api/overview", { cookie })).data.openReports, 0);

  const usage = (await call("/admin/api/ai-usage", { cookie })).data;
  assert.equal(usage.models[0].calls, 1);
  const analytics = (await call("/admin/api/story-analytics", { cookie })).data.stories;
  assert.equal(analytics.find((s) => s.id === "prince-and-the-flower-girl").starts, 1);
});

test("cross-site and non-JSON writes are refused; uploads must be real images", async (t) => {
  const { call, adminCookie, base } = await start(t);
  const cookie = await adminCookie();
  assert.equal((await call("/admin/api/categories", { method: "POST", cookie, body: { name: "X" }, headers: { Origin: "https://evil.example" } })).status, 403);
  const form = await fetch(base + "/admin/api/categories", { method: "POST", headers: { Cookie: cookie, "Content-Type": "application/x-www-form-urlencoded" }, body: "name=x" });
  assert.equal(form.status, 415);
  const png = Buffer.from("89504e470d0a1a0a0000000d4948445200000001000000010806000000", "hex");
  const up = await call("/admin/api/images", { method: "POST", cookie, body: { dataBase64: png.toString("base64") } });
  assert.equal(up.status, 201);
  assert.equal((await fetch(base + up.data.image)).headers.get("content-type"), "image/png");
  assert.equal((await call("/admin/api/images", { method: "POST", cookie, body: { dataBase64: Buffer.from("<svg/>").toString("base64") } })).status, 400);
  assert.equal((await fetch(base + "/media/characters/adrian.jpg")).status, 200);
});

test("the panel page has a strict content security policy", async (t) => {
  const { base } = await start(t);
  const r = await fetch(base + "/admin");
  assert.match(r.headers.get("content-security-policy"), /default-src 'self'/);
  assert.equal(r.headers.get("x-frame-options"), "DENY");
});

test("the daily limit for Foli's chat can be changed, within bounds, and applies at once", async (t) => {
  const s = await start(t);
  const cookie = await s.adminCookie();
  const put = (n) => s.call("/admin/api/settings", { method: "PUT", cookie, body: { companion_daily_messages: n } });
  assert.match((await put(5000)).data.error, /Foli chat messages per day/);
  assert.equal((await put(0)).status, 200);
  const token = await s.onboard();
  const r = await s.call("/v1/companion/chat", { method: "POST", token, body: { message: "hi" } });
  assert.deepEqual([r.status, r.data.error], [429, "foli_limit"]);
});
