// The rules of Living Companion: warmth, hatching, growth, bond, personality, memories.
// Everything here runs on the server from stored facts. The app reports what happened, never what it was worth.

import { randomBytes } from "node:crypto";
import { now, tx } from "../db.mjs";
import { track } from "../events.mjs";
import { TRAITS, TRAIT_IDS } from "./content.mjs";

export const TOUCH_MAX = 40;
export const WISH_WARMTH = 20;
export const STORY_WARMTH_MAX = 40;
export const STORY_WARMTH = 10;
const DAY_MS = 864e5;

export class BuddyError extends Error {
  constructor(status, code, message) { super(message); this.status = status; this.code = code; }
}

const parse = (s, d) => { try { return JSON.parse(s); } catch { return d; } };
const clamp = (n, lo, hi) => Math.max(lo, Math.min(hi, n));
export const newId = () => randomBytes(8).toString("hex");

// ---------- content ----------

export const eggOf = (db, id) => {
  const e = db.prepare("SELECT * FROM buddy_eggs WHERE id = ?").get(id);
  return e && { ...e, colors: parse(e.colors, {}), traits: parse(e.traits, {}) };
};
export const stagesOf = (db) => db.prepare("SELECT * FROM buddy_stages ORDER BY stage").all().map((s) => ({ ...s, story: parse(s.story, []) }));
export const levelsOf = (db) => db.prepare("SELECT * FROM buddy_bond_levels ORDER BY level").all();
export const templates = (db, kind) => db.prepare("SELECT text FROM buddy_templates WHERE kind = ? AND enabled = 1 ORDER BY id").all(kind).map((t) => t.text);

export function fill(text, vars) {
  return String(text).replace(/\{(\w+)\}/g, (_, k) => (vars[k] ?? "")).replace(/\s+/g, " ").trim();
}

// ---------- time: a "day" is the player's own day ----------

export function validZone(tz) {
  if (typeof tz !== "string" || !tz || tz.length > 60) return false;
  try { new Intl.DateTimeFormat("en-CA", { timeZone: tz }); return true; } catch { return false; }
}
export function localDay(tz, at = new Date()) {
  return new Intl.DateTimeFormat("en-CA", { timeZone: tz, year: "numeric", month: "2-digit", day: "2-digit" }).format(at);
}
export function localHour(tz, at = new Date()) {
  return Number(new Intl.DateTimeFormat("en-GB", { timeZone: tz, hour: "2-digit", hourCycle: "h23" }).format(at));
}
/** When the player's day ends, as an ISO time (found by stepping, so daylight-saving changes are handled). */
export function nextLocalDay(tz, at = new Date()) {
  const day = localDay(tz, at);
  let lo = at.getTime(), hi = lo + 26 * 36e5;
  while (hi - lo > 1000) { const mid = (lo + hi) / 2; if (localDay(tz, new Date(mid)) === day) lo = mid; else hi = mid; }
  return new Date(hi).toISOString();
}

// ---------- the companion row ----------

export const activeBuddy = (db, userId) => db.prepare("SELECT * FROM companions WHERE user_id = ? AND status != 'reset'").get(userId) ?? null;
const byId = (db, id) => db.prepare("SELECT * FROM companions WHERE id = ?").get(id);

/** Follows the phone's time zone, at most once a day, so hopping zones can't restart daily limits. */
export function useZone(db, c, tz) {
  if (!c || !validZone(tz) || tz === c.tz) return c;
  if (c.tz_changed_at && Date.now() - Date.parse(c.tz_changed_at) < DAY_MS) return c;
  db.prepare("UPDATE companions SET tz = ?, tz_changed_at = ? WHERE id = ?").run(tz, now(), c.id);
  return byId(db, c.id);
}

export function chooseEgg(db, user, eggId, tz) {
  const egg = eggOf(db, eggId);
  if (!egg || !egg.enabled) throw new BuddyError(404, "not_found", "That egg isn't available.");
  return tx(db, () => {
    if (activeBuddy(db, user.id)) throw new BuddyError(409, "has_buddy", "You already have an egg or a buddy.");
    const id = newId(), t = now();
    db.prepare(`INSERT INTO companions (id, user_id, egg_id, status, stage, tz, tz_changed_at, nest_at, created_at, last_seen_at)
      VALUES (?,?,?,'egg',1,?,?,?,?,?)`).run(id, user.id, egg.id, validZone(tz) ? tz : "UTC", t, t, t, t);
    const base = db.prepare("INSERT INTO buddy_traits (companion_id, trait, value) VALUES (?,?,?)");
    for (const k of TRAIT_IDS) base.run(id, k, clamp(Number(egg.traits[k] ?? 10), 0, 100));
    track(db, user.id, "egg_selected", { egg: egg.id });
    return byId(db, id);
  });
}

/** Only an unhatched egg can be put back. */
export function returnEgg(db, c) {
  return tx(db, () => {
    const r = db.prepare("DELETE FROM companions WHERE id = ? AND status = 'egg'").run(c.id);
    if (!r.changes) throw new BuddyError(409, "hatched", "It has already hatched.");
    track(db, c.user_id, "egg_returned", { egg: c.egg_id });
  });
}

export function sayGoodbye(db, c, name) {
  if (c.status !== "active") throw new BuddyError(409, "not_hatched", "Your egg can simply be put back.");
  if (String(name ?? "").trim().toLowerCase() !== c.name.toLowerCase()) throw new BuddyError(400, "invalid", "Type its name to say goodbye.");
  tx(db, () => {
    db.prepare("UPDATE companions SET status = 'reset', ended_at = ? WHERE id = ? AND status = 'active'").run(now(), c.id);
    track(db, c.user_id, "buddy_reset", { egg: c.egg_id, stage: c.stage });
  });
}

// ---------- warmth and hatching ----------

export function warmthOf(db, c, at = Date.now()) {
  const minutes = Math.max(1, eggOf(db, c.egg_id)?.hatch_minutes ?? 180);
  const fromTime = Math.max(0, (at - Date.parse(c.nest_at)) / 60000 / minutes) * 100;
  const active = c.warm_touch + c.warm_wish + c.warm_story;
  const value = clamp(active + fromTime, 0, 100);
  return {
    value: Math.floor(value),
    touchLeft: TOUCH_MAX - c.warm_touch,
    wished: c.warm_wish > 0,
    storyLeft: STORY_WARMTH_MAX - c.warm_story,
    readyAt: new Date(Math.max(at, Date.parse(c.nest_at) + ((100 - active) / 100) * minutes * 60000)).toISOString(),
    ready: value >= 100,
  };
}

function mustBeEgg(c) { if (c.status !== "egg") throw new BuddyError(409, "hatched", "It has already hatched."); }

/** The app reports touches in batches; more than about five a second isn't a hand. */
export function touchEgg(db, c, count) {
  mustBeEgg(c);
  const n = Number(count);
  if (!Number.isInteger(n) || n < 1 || n > 60) throw new BuddyError(400, "invalid", "That isn't a number of touches.");
  return tx(db, () => {
    const cur = byId(db, c.id); mustBeEgg(cur);
    const since = cur.touched_at ? Date.now() - Date.parse(cur.touched_at) : 4000;
    const real = Math.min(n, Math.ceil(since / 200), TOUCH_MAX - cur.warm_touch);
    if (!cur.touched_at) track(db, cur.user_id, "hatch_started", { egg: cur.egg_id });
    db.prepare("UPDATE companions SET warm_touch = warm_touch + ?, touched_at = ? WHERE id = ?").run(Math.max(0, real), now(), cur.id);
    return byId(db, cur.id);
  });
}

export function wish(db, c, text) {
  mustBeEgg(c);
  const clean = String(text ?? "").replace(/\s+/g, " ").trim();
  if (clean.length < 2 || clean.length > 200) throw new BuddyError(400, "invalid", "Whisper a few words, up to 200 characters.");
  return tx(db, () => {
    const cur = byId(db, c.id); mustBeEgg(cur);
    if (cur.warm_wish > 0) return cur; // whispering again is lovely, but it only counts once
    db.prepare("UPDATE companions SET warm_wish = ? WHERE id = ?").run(WISH_WARMTH, cur.id);
    remember(db, cur, { kind: "wish", ref: "wish", title: "The first thing you told me", text: `Before I hatched, you whispered: “${clean}”`, importance: 5 });
    return byId(db, cur.id);
  });
}

/** Hatches a ready egg. Asking twice (a retry, a second phone) returns the same buddy. */
export function hatch(db, c) {
  return tx(db, () => {
    const cur = byId(db, c.id);
    if (cur.status === "active") return { buddy: cur, already: true };
    if (!warmthOf(db, cur).ready) throw new BuddyError(409, "not_ready", "It isn't ready yet. A little more warmth.");
    const t = now(), egg = eggOf(db, cur.egg_id);
    db.prepare("UPDATE companions SET status = 'active', stage = 2, hatched_at = ?, name = ? WHERE id = ? AND status = 'egg'").run(t, egg.species, cur.id);
    db.prepare("INSERT INTO buddy_evolutions (id, companion_id, from_stage, to_stage, created_at) VALUES (?,?,1,2,?)").run(newId(), cur.id, t);
    remember(db, cur, { kind: "hatched", ref: "hatched", title: "Hatching day", text: `A ${egg.species} hatched from the ${egg.name}, and the first thing it saw was you.`, importance: 5 });
    award(db, cur.id, "hatched", { ref: "hatched" });
    track(db, cur.user_id, "hatch_completed", { egg: cur.egg_id, minutes: Math.round((Date.parse(t) - Date.parse(cur.created_at)) / 60000) });
    return { buddy: byId(db, cur.id), already: false };
  });
}

export function rename(db, c, name) {
  if (c.status !== "active") throw new BuddyError(409, "not_hatched", "It needs to hatch first.");
  const clean = String(name ?? "").replace(/\s+/g, " ").trim();
  if (clean.length < 1 || clean.length > 16 || !/\p{L}/u.test(clean)) throw new BuddyError(400, "invalid", "Choose a name of up to 16 characters.");
  return tx(db, () => {
    const first = !c.named;
    db.prepare("UPDATE companions SET name = ?, named = 1 WHERE id = ?").run(clean, c.id);
    if (first) {
      remember(db, c, { kind: "named", ref: "named", title: "The day I got my name", text: `You called me ${clean}. I liked it right away.`, importance: 5 });
      award(db, c.id, "named", { ref: "named" });
    }
    return byId(db, c.id);
  });
}

// ---------- growth and bond ----------

const none = (why) => ({ xp: 0, bond: 0, levelUp: null, why });

/**
 * Pays out one reward, inside the caller's transaction. Returns what was really given: nothing if it was
 * already paid (same `ref`), too soon, or over today's limits.
 */
export function award(db, companionId, kind, { ref = null, xp, bond } = {}) {
  const c = byId(db, companionId);
  const rule = db.prepare("SELECT * FROM buddy_rewards WHERE id = ?").get(kind) ?? (xp !== undefined ? { xp, bond, daily: 0, cooldown: 0, capped: 0, enabled: 1 } : null);
  if (!rule || !rule.enabled) return none("off");
  if (ref !== null && db.prepare("SELECT 1 FROM buddy_xp WHERE companion_id = ? AND kind = ? AND ref = ?").get(c.id, kind, ref)) return none("already");
  const day = localDay(c.tz), t = now();
  if (rule.daily > 0 && db.prepare("SELECT COUNT(*) n FROM buddy_xp WHERE companion_id = ? AND kind = ? AND day = ?").get(c.id, kind, day).n >= rule.daily) return none("daily");
  if (rule.cooldown > 0) {
    const last = db.prepare("SELECT created_at FROM buddy_xp WHERE companion_id = ? AND kind = ? ORDER BY id DESC LIMIT 1").get(c.id, kind);
    if (last && Date.parse(t) - Date.parse(last.created_at) < rule.cooldown * 1000) return none("cooldown");
  }
  let gained = xp ?? rule.xp;
  if (rule.capped) {
    const today = db.prepare("SELECT COALESCE(SUM(xp),0) n FROM buddy_xp WHERE companion_id = ? AND day = ? AND capped = 1").get(c.id, day).n;
    gained = clamp(gained, 0, Math.max(0, setting(db, "buddy_daily_growth") - today));
  }
  const points = bond ?? rule.bond;
  db.prepare("INSERT INTO buddy_xp (companion_id, kind, ref, xp, bond, capped, day, created_at) VALUES (?,?,?,?,?,?,?,?)")
    .run(c.id, kind, ref, gained, points, rule.capped ? 1 : 0, day, t);
  const levels = levelsOf(db);
  const total = c.bond_points + points;
  const level = levels.filter((l) => total >= l.min_points).at(-1) ?? levels[0];
  db.prepare("UPDATE companions SET growth_xp = growth_xp + ?, bond_points = ?, bond_level = ? WHERE id = ?")
    .run(gained, total, Math.max(level.level, c.bond_level), c.id); // a level is never taken away, even if the admin raises the bar
  let levelUp = null;
  if (level.level > c.bond_level) {
    levelUp = { level: level.level, name: level.name, text: level.text };
    if (level.text) remember(db, c, { kind: "bond", ref: `bond-${level.level}`, title: level.name, text: level.text, importance: 3 });
    track(db, c.user_id, "bond_reached", { level: level.level });
  }
  return { xp: gained, bond: points, levelUp };
}

function setting(db, key) {
  const row = db.prepare("SELECT value FROM settings WHERE key = ?").get(key);
  return row ? parse(row.value, BUDDY_SETTINGS[key]) : BUDDY_SETTINGS[key];
}
export const BUDDY_SETTINGS = {
  buddy_daily_growth: 160,     // growth a day from everyday things; chapters, endings and milestones come on top
  buddy_daily_messages: 120,   // chat messages to the buddy per player per day
};

export const nextStage = (db, c) => (c.status === "active" ? stagesOf(db).find((s) => s.stage === c.stage + 1) ?? null : null);

/** Grows up by exactly one age, if it has earned it. Repeating the request changes nothing. */
export function evolve(db, c, to) {
  const target = Number(to);
  return tx(db, () => {
    const cur = byId(db, c.id);
    if (cur.status !== "active") throw new BuddyError(409, "not_hatched", "It needs to hatch first.");
    if (Number.isInteger(target) && target <= cur.stage) return { buddy: cur, already: true };
    const next = nextStage(db, cur);
    if (!next || target !== next.stage) throw new BuddyError(400, "invalid", "It can't do that.");
    if (cur.growth_xp < next.min_xp) throw new BuddyError(409, "not_ready", "It isn't ready to grow yet.");
    db.prepare("UPDATE companions SET stage = ? WHERE id = ? AND stage = ?").run(next.stage, cur.id, cur.stage);
    db.prepare("INSERT INTO buddy_evolutions (id, companion_id, from_stage, to_stage, created_at) VALUES (?,?,?,?,?)").run(newId(), cur.id, cur.stage, next.stage, now());
    remember(db, cur, { kind: "evolution", ref: `stage-${next.stage}`, title: `The day I became a ${next.name}`, text: next.story.at(-1) ?? next.description, importance: 5 });
    track(db, cur.user_id, "stage_reached", { stage: next.stage, days: daysTogether(db, cur.id) });
    const milestones = checkMilestones(db, cur.id);
    return { buddy: byId(db, cur.id), already: false, milestones };
  });
}

// ---------- personality ----------

/** A small push in one direction, a few times a day per trait, so a single chat can't rewrite who it is. */
export function nudge(db, c, trait, by = 1) {
  if (!TRAIT_IDS.includes(trait)) return;
  const day = localDay(c.tz);
  const row = db.prepare("SELECT * FROM buddy_traits WHERE companion_id = ? AND trait = ?").get(c.id, trait);
  if (!row) return;
  const used = row.day === day ? row.today : 0;
  const step = Math.min(by, 5 - used);
  if (step <= 0) return;
  db.prepare("UPDATE buddy_traits SET value = MIN(100, value + ?), day = ?, today = ? WHERE companion_id = ? AND trait = ?").run(step, day, used + step, c.id, trait);
}

export function traitsOf(db, companionId) {
  const rows = new Map(db.prepare("SELECT trait, value FROM buddy_traits WHERE companion_id = ?").all(companionId).map((r) => [r.trait, r.value]));
  return TRAITS.map((t) => ({ id: t.id, name: t.name, words: t.words, value: rows.get(t.id) ?? 0 })).sort((a, b) => b.value - a.value);
}

// ---------- memories ----------

/** Saves one memory; the same event (kind + ref) is only ever remembered once. Returns it, or null if it was known. */
export function remember(db, c, { kind, ref = null, title, text, importance = 2, storyId = null }) {
  const id = newId();
  const r = db.prepare(`INSERT OR IGNORE INTO buddy_memories (id, companion_id, kind, ref, title, text, importance, story_id, stage, created_at)
    VALUES (?,?,?,?,?,?,?,?,?,?)`).run(id, c.id, kind, ref, String(title).slice(0, 80), String(text).slice(0, 500), importance, storyId, byId(db, c.id)?.stage ?? c.stage, now());
  return r.changes ? { id, kind, title, text } : null;
}

export const daysTogether = (db, id) => db.prepare("SELECT COUNT(*) n FROM buddy_visits WHERE companion_id = ?").get(id).n;

function counters(db, c) {
  const n = (sql) => db.prepare(sql).get(c.id).n;
  return {
    stories_finished: n("SELECT COUNT(*) n FROM buddy_xp WHERE companion_id = ? AND kind = 'story_end'"),
    chapters: n("SELECT COUNT(*) n FROM buddy_xp WHERE companion_id = ? AND kind = 'story_chapter'"),
    messages: c.messages_sent,
    days: daysTogether(db, c.id),
    memories: n("SELECT COUNT(*) n FROM buddy_memories WHERE companion_id = ?"),
    dailies: n("SELECT COUNT(*) n FROM buddy_daily WHERE companion_id = ? AND done_at IS NOT NULL"),
    stage: c.stage, bond: c.bond_level,
  };
}
export const COUNTERS = ["stories_finished", "chapters", "messages", "days", "memories", "dailies", "stage", "bond"];

/** Inside a transaction: gives every milestone that has just been reached, once. */
export function checkMilestones(db, companionId) {
  const c = byId(db, companionId);
  if (c.status !== "active") return [];
  const have = counters(db, c), reached = [];
  for (const m of db.prepare("SELECT * FROM buddy_milestones WHERE enabled = 1 ORDER BY id").all()) {
    if ((have[m.counter] ?? 0) < m.at) continue;
    const text = fill(m.text, { buddy: c.name });
    if (!remember(db, c, { kind: "milestone", ref: m.id, title: m.title, text, importance: 4 })) continue;
    const got = award(db, c.id, "milestone", { ref: m.id, xp: m.xp, bond: m.bond });
    reached.push({ id: m.id, title: m.title, text, xp: got.xp, bond: got.bond });
    // Its bond can lift the two of you to the next level, and that is worth a word too.
    if (got.levelUp?.text) reached.push({ id: `bond-${got.levelUp.level}`, title: got.levelUp.name, text: got.levelUp.text, xp: 0, bond: 0 });
    track(db, c.user_id, "milestone_reached", { id: m.id });
  }
  return reached;
}

// ---------- visits ----------

/** Notes that the player looked in today. Being away has no cost at all; coming back is simply nice. */
export function visit(db, c) {
  const day = localDay(c.tz), t = now();
  return tx(db, () => {
    const fresh = db.prepare("INSERT OR IGNORE INTO buddy_visits (companion_id, day) VALUES (?,?)").run(c.id, day).changes > 0;
    const away = Math.floor((Date.parse(t) - Date.parse(c.last_seen_at)) / DAY_MS);
    if (away >= 3) track(db, c.user_id, "buddy_returned", { days: away });
    db.prepare("UPDATE companions SET last_seen_at = ?, back_until = ? WHERE id = ?")
      .run(t, away >= 3 ? new Date(Date.parse(t) + 10 * 60000).toISOString() : c.back_until, c.id);
    const milestones = fresh ? checkMilestones(db, c.id) : [];
    return { buddy: byId(db, c.id), milestones };
  });
}

// ---------- what the app gets to see (never the AI instructions) ----------

export const eggDto = (e) => ({ id: e.id, name: e.name, species: e.species, tagline: e.tagline, description: e.description, colors: e.colors });

export function buddyDto(db, c, { statusLine = "" } = {}) {
  const egg = eggOf(db, c.egg_id), stages = stagesOf(db), levels = levelsOf(db);
  const stage = stages.find((s) => s.stage === c.stage), next = nextStage(db, c);
  const level = levels.find((l) => l.level === c.bond_level) ?? levels[0], nextLevel = levels.find((l) => l.level === c.bond_level + 1);
  const from = stage?.min_xp ?? 0;
  const day = localDay(c.tz);
  return {
    id: c.id, status: c.status, name: c.name, named: Boolean(c.named), egg: eggDto(egg),
    stage: { number: c.stage, name: stage?.name ?? "", description: stage?.description ?? "" },
    growth: {
      xp: c.growth_xp, from, to: next?.min_xp ?? null,
      progress: next ? clamp((c.growth_xp - from) / Math.max(1, next.min_xp - from), 0, 1) : 1,
      ready: Boolean(next) && c.growth_xp >= next.min_xp,
      next: next ? { number: next.stage, name: next.name, story: next.story } : null,
    },
    bond: {
      level: level.level, name: level.name, points: c.bond_points,
      progress: nextLevel ? clamp((c.bond_points - level.min_points) / Math.max(1, nextLevel.min_points - level.min_points), 0, 1) : 1,
      next: nextLevel?.name ?? null,
    },
    traits: traitsOf(db, c.id).map(({ id, name, value }) => ({ id, name, value })),
    warmth: c.status === "egg" ? warmthOf(db, c) : null,
    hatchedAt: c.hatched_at, days: daysTogether(db, c.id),
    memories: db.prepare("SELECT COUNT(*) n FROM buddy_memories WHERE companion_id = ?").get(c.id).n,
    todayDone: db.prepare("SELECT COUNT(*) n FROM buddy_daily WHERE companion_id = ? AND day = ? AND done_at IS NOT NULL").get(c.id, day).n,
    statusLine,
    reminders: { hello: templates(db, "hello").map((t) => fill(t, { buddy: c.name })), eggReady: templates(db, "egg_ready").map((t) => fill(t, { buddy: c.name }))[0] ?? "" },
  };
}

/** The small line above its head on the home screen: about this player, right now. */
export function statusLine(db, c, user) {
  if (c.status !== "active") return "";
  const hour = localHour(c.tz), top = traitsOf(db, c.id)[0];
  const story = db.prepare(`SELECT r.ai_name FROM playthroughs p JOIN story_roles r ON r.id = p.role_id
    WHERE p.user_id = ? AND p.completed = 0 AND p.turn_count > 0 ORDER BY p.updated_at DESC LIMIT 1`).get(user.id);
  const yesterday = new Date(Date.now() - DAY_MS).toISOString();
  const old = db.prepare("SELECT title FROM buddy_memories WHERE companion_id = ? AND created_at < ? ORDER BY importance DESC, RANDOM() LIMIT 1").get(c.id, yesterday);
  const kinds = [];
  if (c.back_until && c.back_until > now()) kinds.push("home_back");
  else {
    kinds.push(hour >= 5 && hour < 11 ? "home_morning" : hour >= 20 || hour < 5 ? "home_evening" : "home_day");
    if (story) kinds.push("home_story");
    if (old && c.stage >= 3) kinds.push("home_memory");
  }
  const pick = (a) => a[Math.floor(Math.random() * a.length)];
  const options = templates(db, pick(kinds));
  return options.length ? fill(pick(options), { name: user.first_name, buddy: c.name, trait: top.name.toLowerCase(), memory: old?.title, character: story?.ai_name }) : "";
}
