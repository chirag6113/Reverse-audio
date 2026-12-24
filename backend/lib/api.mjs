// App API (/v1/...). Every route except onboarding needs `Authorization: Bearer <token>`.
// Ages, story access, credits and limits are all decided here, never trusted from the app.

import { randomBytes, createHash } from "node:crypto";
import { now, tx, getSettings } from "./db.mjs";
import { AiError, checkInput, generateTurn, summarize } from "./ai.mjs";
import { HttpError } from "./errors.mjs";
import { createBuddy } from "./buddy/routes.mjs";
import { activeBuddy, eggOf, nextStage, warmthOf } from "./buddy/rules.mjs";
import { QUICK, SCREENS, chat as foliChat, hintFor, quickAnswer } from "./companion.mjs";

export { HttpError };

const hash = (t) => createHash("sha256").update(t).digest("hex");
const today = () => new Date().toISOString().slice(0, 10);
const nextReset = () => {
  const d = new Date();
  return new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + 1)).toISOString();
};
const parse = (s, fallback) => { try { return JSON.parse(s); } catch { return fallback; } };
export const MIN_AGE = 13;
export const ADULT_AGE = 18;

export function ageOn(birthDate, at = new Date()) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(birthDate ?? ""));
  if (!m) return null;
  const [y, mo, d] = [Number(m[1]), Number(m[2]), Number(m[3])];
  const dob = new Date(Date.UTC(y, mo - 1, d));
  if (dob.getUTCFullYear() !== y || dob.getUTCMonth() !== mo - 1 || dob.getUTCDate() !== d) return null;
  if (dob > at) return null;
  let age = at.getUTCFullYear() - y;
  if (at.getUTCMonth() < mo - 1 || (at.getUTCMonth() === mo - 1 && at.getUTCDate() < d)) age--;
  return age;
}

const isPremium = (u) => Boolean(u.premium_until) && u.premium_until > now();
const isAdult = (u) => (ageOn(u.birth_date) ?? 0) >= ADULT_AGE;

/** Tops the free allowance back up once per UTC day. Returns the fresh user row. */
function refreshFree(db, user, settings) {
  if (user.free_day === today()) return user;
  const daily = isPremium(user) ? settings.premium_credits_daily : settings.free_credits_daily;
  const free = Math.max(user.free_credits, daily);
  db.prepare("UPDATE users SET free_credits = ?, free_day = ? WHERE id = ?").run(free, today(), user.id);
  if (free > user.free_credits) {
    db.prepare("INSERT INTO credit_ledger (user_id, delta, pool, reason, created_at) VALUES (?,?,?,?,?)")
      .run(user.id, free - user.free_credits, "free", "daily_allowance", now());
  }
  return { ...user, free_credits: free, free_day: today() };
}

function creditsOf(user, settings) {
  return {
    free: user.free_credits,
    paid: user.paid_credits,
    total: user.free_credits + user.paid_credits,
    dailyFree: isPremium(user) ? settings.premium_credits_daily : settings.free_credits_daily,
    resetsAt: nextReset(),
    premium: isPremium(user),
    premiumUntil: user.premium_until || null,
  };
}

/** Spends one credit (free first). Must run inside a transaction. */
function spendOne(db, userId, reason, ref) {
  const u = db.prepare("SELECT free_credits, paid_credits FROM users WHERE id = ?").get(userId);
  const pool = u.free_credits > 0 ? "free" : u.paid_credits > 0 ? "paid" : null;
  if (!pool) throw new HttpError(402, "no_credits", "You're out of credits for now.");
  db.prepare(`UPDATE users SET ${pool}_credits = ${pool}_credits - 1 WHERE id = ?`).run(userId);
  db.prepare("INSERT INTO credit_ledger (user_id, delta, pool, reason, ref, created_at) VALUES (?,?,?,?,?,?)")
    .run(userId, -1, pool, reason, ref, now());
}

function userDto(u, settings) {
  const age = ageOn(u.birth_date);
  return {
    id: u.id, firstName: u.first_name, lastName: u.last_name, gender: u.gender, birthDate: u.birth_date,
    age, adult: (age ?? 0) >= ADULT_AGE, genres: parse(u.genres, []), preferredCharacters: parse(u.preferred_characters, []),
    language: u.language, credits: creditsOf(u, settings),
  };
}

function storyDto(s, extra = {}) {
  return {
    id: s.id, title: s.title, tagline: s.tagline, intro: s.intro, cover: s.cover,
    category: { id: s.category_id, name: s.category_name },
    mature: Boolean(s.mature), premium: Boolean(s.premium), featured: Boolean(s.featured),
    plays: s.plays ?? 0, chapters: parse(s.milestones, []).length, ...extra,
  };
}

const STORY_SELECT = `SELECT s.*, c.name AS category_name,
  (SELECT COUNT(*) FROM playthroughs p WHERE p.story_id = s.id) AS plays,
  (SELECT COUNT(*) FROM playthroughs p WHERE p.story_id = s.id AND p.created_at >= ?) AS recent_plays
  FROM stories s JOIN categories c ON c.id = s.category_id WHERE s.status = 'published'`;

function eligibleStories(db, user, where = "", params = []) {
  const weekAgo = new Date(Date.now() - 7 * 864e5).toISOString();
  const adultOnly = isAdult(user) ? "" : " AND s.mature = 0";
  return db.prepare(`${STORY_SELECT}${adultOnly} ${where}`).all(weekAgo, ...params);
}

function turnDto(t) {
  return {
    id: t.id, index: t.idx, userText: t.user_text, scene: t.scene, speaker: t.speaker,
    dialogue: t.dialogue, suggestions: parse(t.suggestions, []), createdAt: t.created_at,
  };
}

function playthroughDto(p, story, role) {
  const milestones = parse(story.milestones, []);
  return {
    id: p.id, storyId: p.story_id, storyTitle: story.title, cover: story.cover,
    roleId: p.role_id, roleLabel: role?.label ?? "", characterName: role?.ai_name ?? "", characterImage: role?.ai_image ?? "",
    playerName: p.player_name, stage: p.stage, chapters: milestones.length,
    chapterTitle: milestones[p.stage - 1] ?? "", completed: Boolean(p.completed),
    turnCount: p.turn_count, updatedAt: p.updated_at,
  };
}

function cleanList(v, max = 12) {
  return (Array.isArray(v) ? v : []).map((x) => String(x).trim().slice(0, 40)).filter(Boolean).slice(0, max);
}

export function createApi(db, cfg) {
  const newUsersByAddress = new Map();

  function auth(req) {
    const h = req.headers.authorization ?? "";
    const token = h.startsWith("Bearer ") ? h.slice(7).trim() : "";
    const user = token && db.prepare("SELECT * FROM users WHERE token_hash = ?").get(hash(token));
    if (!user) throw new HttpError(401, "signed_out", "Please sign in again.");
    db.prepare("UPDATE users SET last_seen_at = ? WHERE id = ?").run(now(), user.id);
    return refreshFree(db, user, getSettings(db));
  }

  function loadStory(id, user) {
    const s = eligibleStories(db, user, "AND s.id = ?", [id])[0];
    if (!s) throw new HttpError(404, "not_found", "That story isn't available.");
    return s;
  }

  function ownPlaythrough(id, user) {
    const p = db.prepare("SELECT * FROM playthroughs WHERE id = ? AND user_id = ?").get(id, user.id);
    if (!p) throw new HttpError(404, "not_found", "That story progress wasn't found.");
    return p;
  }

  /** Everything Foli may know about this player. Stories are already filtered by age. */
  function companionContext(u, { storyId, playthroughId } = {}) {
    const liked = new Set(parse(u.genres, []));
    const eligible = eligibleStories(db, u);
    const allowed = new Set(eligible.map((s) => s.id));
    const stories = eligible
      .sort((a, b) => (liked.has(b.category_id) - liked.has(a.category_id)) || (b.featured - a.featured) || (b.plays - a.plays))
      .map((s) => ({ id: s.id, title: s.title, tagline: s.tagline, category: s.category_name }));
    const mine = db.prepare(`SELECT p.*, s.title, s.milestones, r.ai_name FROM playthroughs p JOIN stories s ON s.id = p.story_id
      JOIN story_roles r ON r.id = p.role_id WHERE p.user_id = ? ORDER BY p.updated_at DESC LIMIT 50`).all(u.id);
    const ongoing = mine.filter((p) => !p.completed && allowed.has(p.story_id)).map((p) => {
      const chapters = parse(p.milestones, []);
      return { id: p.id, storyId: p.story_id, storyTitle: p.title, characterName: p.ai_name, stage: p.stage, chapters: chapters.length, chapterTitle: chapters[p.stage - 1] ?? "" };
    });
    const s = storyId && eligible.find((x) => x.id === storyId);
    const c = activeBuddy(db, u.id), next = c && nextStage(db, c);
    return {
      firstName: u.first_name,
      credits: creditsOf(u, getSettings(db)),
      buddy: c && {
        id: c.id, name: c.status === "active" ? c.name || eggOf(db, c.egg_id).species : "", eggName: eggOf(db, c.egg_id).name, stage: c.stage,
        ready: c.status === "active" ? (next && c.growth_xp >= next.min_xp ? "grow" : null) : warmthOf(db, c).ready ? "hatch" : null,
      },
      stories, ongoing,
      finished: mine.filter((p) => p.completed).length,
      story: s ? { id: s.id, title: s.title, roles: db.prepare("SELECT COUNT(*) n FROM story_roles WHERE story_id = ?").get(s.id).n, locked: Boolean(s.premium) && !isPremium(u) } : null,
      playTurns: playthroughId ? mine.find((p) => p.id === playthroughId)?.turn_count ?? null : null,
    };
  }

  const routes = {
    // ----- onboarding & profile -----
    "POST /v1/onboarding": async (req, body) => {
      const settings = getSettings(db);
      const firstName = String(body.firstName ?? "").trim().slice(0, 40);
      if (!firstName) throw new HttpError(400, "invalid", "Please enter your first name.");
      const age = ageOn(body.birthDate);
      if (age === null) throw new HttpError(400, "invalid", "Please enter a valid date of birth.");
      if (age < MIN_AGE) throw new HttpError(403, "too_young", `Kindred is for people aged ${MIN_AGE} and over.`);
      const address = req.socket.remoteAddress ?? "?";
      const seen = newUsersByAddress.get(address);
      const count = seen?.day === today() ? seen.count : 0;
      if (count >= (cfg.signupsPerAddressPerDay ?? 10)) throw new HttpError(429, "rate_limited", "Too many new accounts from this network today.");
      newUsersByAddress.set(address, { day: today(), count: count + 1 });

      const token = randomBytes(32).toString("hex");
      const id = randomBytes(8).toString("hex");
      const t = now();
      tx(db, () => {
        db.prepare(`INSERT INTO users (id, token_hash, first_name, last_name, gender, birth_date, genres, preferred_characters,
          language, free_credits, free_day, paid_credits, created_at, last_seen_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)`)
          .run(id, hash(token), firstName, String(body.lastName ?? "").trim().slice(0, 40), String(body.gender ?? "").slice(0, 20),
            body.birthDate, JSON.stringify(cleanList(body.genres)), JSON.stringify(cleanList(body.preferredCharacters)),
            "en", settings.free_credits_daily, today(), settings.signup_credits, t, t);
        db.prepare("INSERT INTO credit_ledger (user_id, delta, pool, reason, created_at) VALUES (?,?,?,?,?)")
          .run(id, settings.signup_credits, "paid", "signup_bonus", t);
      });
      const user = db.prepare("SELECT * FROM users WHERE id = ?").get(id);
      return [201, { token, user: userDto(user, settings) }];
    },

    "GET /v1/me": (req) => [200, { user: userDto(auth(req), getSettings(db)) }],

    "PUT /v1/me": (req, body) => {
      const u = auth(req);
      const firstName = body.firstName !== undefined ? String(body.firstName).trim().slice(0, 40) : u.first_name;
      if (!firstName) throw new HttpError(400, "invalid", "First name can't be empty.");
      db.prepare(`UPDATE users SET first_name = ?, last_name = ?, gender = ?, genres = ?, preferred_characters = ? WHERE id = ?`).run(
        firstName,
        body.lastName !== undefined ? String(body.lastName).trim().slice(0, 40) : u.last_name,
        body.gender !== undefined ? String(body.gender).slice(0, 20) : u.gender,
        body.genres !== undefined ? JSON.stringify(cleanList(body.genres)) : u.genres,
        body.preferredCharacters !== undefined ? JSON.stringify(cleanList(body.preferredCharacters)) : u.preferred_characters,
        u.id,
      );
      return [200, { user: userDto(db.prepare("SELECT * FROM users WHERE id = ?").get(u.id), getSettings(db)) }];
    },

    "DELETE /v1/me": (req) => {
      const u = auth(req);
      tx(db, () => {
        db.prepare("UPDATE reports SET user_id = NULL WHERE user_id = ?").run(u.id);
        db.prepare("DELETE FROM credit_ledger WHERE user_id = ?").run(u.id);
        db.prepare("DELETE FROM users WHERE id = ?").run(u.id); // cascades to stories in progress, turns, favorites
      });
      return [200, { ok: true }];
    },

    // ----- discovery -----
    "GET /v1/categories": (req) => {
      const u = auth(req);
      const counts = new Map();
      for (const s of eligibleStories(db, u)) counts.set(s.category_id, (counts.get(s.category_id) ?? 0) + 1);
      const cats = db.prepare("SELECT * FROM categories ORDER BY sort").all()
        .map((c) => ({ id: c.id, name: c.name, stories: counts.get(c.id) ?? 0 }))
        .filter((c) => c.stories > 0);
      return [200, { categories: cats }];
    },

    "GET /v1/home": (req) => {
      const u = auth(req);
      const settings = getSettings(db);
      const all = eligibleStories(db, u);
      const liked = new Set(parse(u.genres, []));
      // Stories already started have their own place on Home ("Continue your stories"), so here they come last.
      const started = new Set(db.prepare("SELECT DISTINCT story_id FROM playthroughs WHERE user_id = ?").all(u.id).map((p) => p.story_id));
      const forYou = [...all].sort((a, b) =>
        (started.has(a.id) - started.has(b.id)) || (liked.has(b.category_id) - liked.has(a.category_id)) || (b.featured - a.featured) || (b.plays - a.plays)).slice(0, 10);
      const trending = [...all].sort((a, b) => (b.recent_plays - a.recent_plays) || (b.plays - a.plays) || (b.featured - a.featured)).slice(0, 10);
      const fresh = [...all].sort((a, b) => b.created_at.localeCompare(a.created_at)).slice(0, 10);
      const ongoing = db.prepare(`SELECT p.*, s.title, s.cover, s.milestones, r.label, r.ai_name, r.ai_image FROM playthroughs p
        JOIN stories s ON s.id = p.story_id JOIN story_roles r ON r.id = p.role_id
        WHERE p.user_id = ? AND p.completed = 0 ORDER BY p.updated_at DESC LIMIT 10`).all(u.id);
      return [200, {
        firstName: u.first_name,
        credits: creditsOf(u, settings),
        continue: ongoing.map((p) => playthroughDto(p, p, { label: p.label, ai_name: p.ai_name, ai_image: p.ai_image })),
        forYou: forYou.map((s) => storyDto(s)),
        trending: trending.map((s) => storyDto(s)),
        new: fresh.map((s) => storyDto(s)),
      }];
    },

    "GET /v1/stories": (req, _b, url) => {
      const u = auth(req);
      const category = url.searchParams.get("category");
      const q = (url.searchParams.get("q") ?? "").trim().toLowerCase().slice(0, 60);
      const sort = url.searchParams.get("sort") ?? "popular";
      let list = eligibleStories(db, u);
      if (category) list = list.filter((s) => s.category_id === category);
      if (q) list = list.filter((s) => `${s.title} ${s.tagline} ${s.category_name}`.toLowerCase().includes(q));
      list.sort(sort === "new" ? (a, b) => b.created_at.localeCompare(a.created_at) : (a, b) => (b.plays - a.plays) || (b.featured - a.featured) || b.created_at.localeCompare(a.created_at));
      return [200, { stories: list.map((s) => storyDto(s)) }];
    },

    "GET /v1/stories/:id": (req, _b, _u, id) => {
      const u = auth(req);
      const s = loadStory(id, u);
      const roles = db.prepare("SELECT * FROM story_roles WHERE story_id = ? ORDER BY sort").all(id).map((r) => ({
        id: r.id, label: r.label, playerRole: r.player_role, characterName: r.ai_name,
        characterImage: r.ai_image, characterBio: r.ai_personality,
      }));
      const fav = db.prepare("SELECT 1 FROM favorites WHERE user_id = ? AND story_id = ?").get(u.id, id);
      const p = db.prepare("SELECT * FROM playthroughs WHERE user_id = ? AND story_id = ? ORDER BY updated_at DESC LIMIT 1").get(u.id, id);
      const role = p && db.prepare("SELECT * FROM story_roles WHERE id = ?").get(p.role_id);
      return [200, {
        story: storyDto(s, { background: s.background, milestones: parse(s.milestones, []), roles, favorite: Boolean(fav) }),
        progress: p ? playthroughDto(p, s, role) : null,
        locked: Boolean(s.premium) && !isPremium(u),
      }];
    },

    "POST /v1/stories/:id/favorite": (req, body, _u, id) => {
      const u = auth(req);
      loadStory(id, u);
      if (body.on === false) db.prepare("DELETE FROM favorites WHERE user_id = ? AND story_id = ?").run(u.id, id);
      else db.prepare("INSERT OR IGNORE INTO favorites (user_id, story_id, created_at) VALUES (?,?,?)").run(u.id, id, now());
      return [200, { favorite: body.on !== false }];
    },

    "GET /v1/favorites": (req) => {
      const u = auth(req);
      const ids = new Set(db.prepare("SELECT story_id FROM favorites WHERE user_id = ?").all(u.id).map((r) => r.story_id));
      return [200, { stories: eligibleStories(db, u).filter((s) => ids.has(s.id)).map((s) => storyDto(s)) }];
    },

    // ----- playing -----
    "POST /v1/playthroughs": (req, body) => {
      const u = auth(req);
      const s = loadStory(String(body.storyId ?? ""), u);
      if (s.premium && !isPremium(u)) throw new HttpError(403, "premium_required", "This story is part of Premium.");
      const role = db.prepare("SELECT * FROM story_roles WHERE id = ? AND story_id = ?").get(String(body.roleId ?? ""), s.id);
      if (!role) throw new HttpError(400, "invalid", "Please choose a role for this story.");
      const playerName = String(body.playerName ?? "").trim().slice(0, 30) || u.first_name;
      if (checkInput(playerName)) throw new HttpError(422, "content", "Please choose a different name.");
      const id = randomBytes(8).toString("hex");
      const t = now();
      tx(db, () => {
        if (body.restart) db.prepare("DELETE FROM playthroughs WHERE user_id = ? AND story_id = ? AND completed = 0").run(u.id, s.id);
        db.prepare(`INSERT INTO playthroughs (id, user_id, story_id, role_id, player_name, stage, completed, turn_count, created_at, updated_at)
          VALUES (?,?,?,?,?,1,0,0,?,?)`).run(id, u.id, s.id, role.id, playerName, t, t);
        db.prepare(`INSERT INTO turns (playthrough_id, idx, user_text, scene, speaker, dialogue, suggestions, model, created_at)
          VALUES (?,0,NULL,?,?,?,?,'opening',?)`).run(id, role.opening_scene, role.ai_name, role.opening_line, role.opening_suggestions, t);
      });
      return routes["GET /v1/playthroughs/:id"](req, {}, null, id, 201);
    },

    "GET /v1/playthroughs": (req, _b, url) => {
      const u = auth(req);
      const status = url.searchParams.get("status");
      const rows = db.prepare(`SELECT p.*, s.title, s.cover, s.milestones, r.label, r.ai_name, r.ai_image FROM playthroughs p
        JOIN stories s ON s.id = p.story_id JOIN story_roles r ON r.id = p.role_id
        WHERE p.user_id = ? ${status === "completed" ? "AND p.completed = 1" : status === "ongoing" ? "AND p.completed = 0" : ""}
        ORDER BY p.updated_at DESC LIMIT 100`).all(u.id);
      return [200, { playthroughs: rows.map((p) => playthroughDto(p, p, { label: p.label, ai_name: p.ai_name, ai_image: p.ai_image })) }];
    },

    "GET /v1/playthroughs/:id": (req, _b, _u, id, status = 200) => {
      const u = auth(req);
      const p = ownPlaythrough(id, u);
      const s = db.prepare("SELECT * FROM stories WHERE id = ?").get(p.story_id);
      const role = db.prepare("SELECT * FROM story_roles WHERE id = ?").get(p.role_id);
      const turns = db.prepare("SELECT * FROM turns WHERE playthrough_id = ? ORDER BY idx").all(id);
      return [status, { playthrough: playthroughDto(p, s, role), turns: turns.map(turnDto), credits: creditsOf(u, getSettings(db)), busy: inFlight.has(id) }];
    },

    "POST /v1/playthroughs/:id/turns": async (req, body, _u, id) => takeTurn(req, body, id, false),
    "POST /v1/playthroughs/:id/regenerate": async (req, body, _u, id) => takeTurn(req, body, id, true),

    // ----- safety -----
    "POST /v1/reports": (req, body) => {
      const u = auth(req);
      const reasons = ["inappropriate", "harmful", "hateful", "self-harm", "confusing", "other"];
      const reason = String(body.reason ?? "");
      if (!reasons.includes(reason)) throw new HttpError(400, "invalid", "Please choose a reason.");
      const turn = db.prepare(`SELECT t.*, p.story_id FROM turns t JOIN playthroughs p ON p.id = t.playthrough_id
        WHERE t.id = ? AND p.user_id = ?`).get(Number(body.turnId), u.id);
      if (!turn) throw new HttpError(404, "not_found", "That message wasn't found.");
      db.prepare(`INSERT INTO reports (id, user_id, story_id, playthrough_id, turn_id, reason, note, content, created_at)
        VALUES (?,?,?,?,?,?,?,?,?)`).run(randomBytes(6).toString("hex"), u.id, turn.story_id, turn.playthrough_id, turn.id,
        reason, String(body.note ?? "").trim().slice(0, 500), `${turn.scene}\n${turn.speaker}: ${turn.dialogue}`, now());
      return [201, { ok: true }];
    },

    // ----- Foli, the guide -----
    "GET /v1/companion/hint": (req, _b, url) => {
      const u = auth(req);
      const screen = url.searchParams.get("screen") ?? "";
      if (!SCREENS.includes(screen)) throw new HttpError(400, "invalid", "Unknown screen.");
      return [200, { hint: hintFor(screen, companionContext(u, { storyId: url.searchParams.get("storyId"), playthroughId: url.searchParams.get("playthroughId") })) }];
    },

    "POST /v1/companion/chat": (req, body) => foliMessage(req, body),

    // ----- credits -----
    "GET /v1/credits": (req) => {
      const u = auth(req);
      const settings = getSettings(db);
      return [200, {
        credits: creditsOf(u, settings),
        // Store products are defined in Google Play Console; the app reads prices from Play Billing.
        productIds: ["credits_100", "credits_500", "credits_1500", "premium_monthly", "premium_yearly"],
        purchasesEnabled: Boolean(cfg.playVerifierConfigured),
        rewardedAdsEnabled: false,
      }];
    },
  };

  /** One message to Foli. `onPartial` streams the reply while it's being written (WebSocket only). */
  async function foliMessage(req, body, { onPartial } = {}) {
    const u = auth(req);
    const settings = getSettings(db);
    const ctx = companionContext(u);
    const limit = settings.companion_daily_messages;
    const used = () => db.prepare("SELECT count FROM companion_usage WHERE user_id = ? AND day = ?").get(u.id, today())?.count ?? 0;

    // Quick questions are answered from data, without the AI, and don't count.
    if (body.quick !== undefined) {
      if (!QUICK.includes(body.quick)) throw new HttpError(400, "invalid", "Unknown question.");
      return [200, { ...quickAnswer(body.quick, ctx), left: Math.max(0, limit - used()) }];
    }
    const message = String(body.message ?? "").trim();
    if (!message) throw new HttpError(400, "invalid", "Say something to Foli first.");
    if (message.length > 300) throw new HttpError(400, "invalid", "Messages to Foli can be up to 300 characters.");
    const blocked = checkInput(message);
    if (blocked?.code === "crisis") throw new HttpError(blocked.status, blocked.code, blocked.message);
    if (blocked) throw new HttpError(422, "content", "Let's talk about something else. Want me to find you a story?");
    if (used() >= limit) throw new HttpError(429, "foli_limit", "I'm all talked out for today! I can still answer the quick questions below.");

    const history = (Array.isArray(body.history) ? body.history : []).slice(-6)
      .map((h) => ({ from: h?.from === "foli" ? "foli" : "me", text: String(h?.text ?? "").trim().slice(0, 300) }))
      .filter((h) => h.text && !checkInput(h.text));
    const screen = SCREENS.includes(body.screen) ? body.screen : "home";
    let out;
    try {
      out = await foliChat(db, cfg, settings, ctx, { message, history, screen }, { onPartial });
    } catch (e) {
      if (e instanceof AiError) throw new HttpError(e.status, e.status === 422 ? "content" : "ai_failed", e.userMessage);
      throw e;
    }
    db.prepare(`INSERT INTO companion_usage (user_id, day, count) VALUES (?,?,1)
      ON CONFLICT(user_id, day) DO UPDATE SET count = count + 1`).run(u.id, today());
    return [200, { ...out, left: Math.max(0, limit - used()) }];
  }

  // One reply at a time per story: a double tap or a second connection can't spend two credits on one line.
  const inFlight = new Set();

  async function takeTurn(req, body, id, regenerate, { onPartial } = {}) {
    const u = auth(req);
    ownPlaythrough(id, u);
    if (inFlight.has(id)) throw new HttpError(409, "busy", "The story is still answering your last reply.");
    inFlight.add(id);
    try {
      return await runTurn(u, body, id, regenerate, onPartial);
    } finally {
      inFlight.delete(id);
    }
  }

  async function runTurn(u, body, id, regenerate, onPartial) {
    const settings = getSettings(db);
    const p = ownPlaythrough(id, u);
    if (p.completed) throw new HttpError(409, "completed", "This story is finished. You can start it again from the story page.");
    const s = db.prepare("SELECT * FROM stories WHERE id = ?").get(p.story_id);
    if (s.mature && !isAdult(u)) throw new HttpError(403, "not_eligible", "This story isn't available for your age.");
    const role = db.prepare("SELECT * FROM story_roles WHERE id = ?").get(p.role_id);
    const all = db.prepare("SELECT * FROM turns WHERE playthrough_id = ? ORDER BY idx").all(id);
    const last = all[all.length - 1];

    let userText;
    let history;
    if (regenerate) {
      if (!last?.user_text) throw new HttpError(409, "nothing_to_regenerate", "There's no reply to regenerate yet.");
      userText = last.user_text;
      history = all.slice(0, -1);
    } else {
      userText = String(body.text ?? "").trim();
      if (!userText) throw new HttpError(400, "invalid", "Write a reply or pick a suggestion.");
      if (userText.length > 500) throw new HttpError(400, "invalid", "Replies can be up to 500 characters.");
      history = all;
    }
    const blocked = checkInput(userText);
    if (blocked) throw new HttpError(blocked.status, blocked.code, blocked.message);
    if (u.free_credits + u.paid_credits < 1) {
      throw new HttpError(402, "no_credits", "You're out of credits for now.", { credits: creditsOf(u, settings) });
    }

    const recentTurns = history.slice(-settings.recent_turns);
    let turn;
    try {
      turn = await generateTurn(db, cfg, settings, { story: s, role, playthrough: p, recentTurns, userText, onPartial, young: !isAdult(u) });
    } catch (e) {
      if (e instanceof AiError) throw new HttpError(e.status, "ai_failed", e.userMessage);
      throw e;
    }

    const saved = tx(db, () => {
      spendOne(db, u.id, regenerate ? "regenerate" : "turn", id);
      const t = now();
      let turnId;
      if (regenerate) {
        db.prepare("UPDATE turns SET scene = ?, speaker = ?, dialogue = ?, suggestions = ?, model = ?, created_at = ? WHERE id = ?")
          .run(turn.scene, turn.speaker, turn.dialogue, JSON.stringify(turn.suggestions), turn.model, t, last.id);
        turnId = last.id;
      } else {
        turnId = Number(db.prepare(`INSERT INTO turns (playthrough_id, idx, user_text, scene, speaker, dialogue, suggestions, model, created_at)
          VALUES (?,?,?,?,?,?,?,?,?)`).run(id, last.idx + 1, userText, turn.scene, turn.speaker, turn.dialogue,
          JSON.stringify(turn.suggestions), turn.model, t).lastInsertRowid);
      }
      db.prepare("UPDATE playthroughs SET stage = ?, completed = ?, turn_count = turn_count + ?, updated_at = ? WHERE id = ?")
        .run(turn.stage, turn.completed ? 1 : 0, regenerate ? 0 : 1, t, id);
      return db.prepare("SELECT * FROM turns WHERE id = ?").get(turnId);
    });

    // Keep long stories consistent without sending the whole history: fold older turns into a summary.
    const fresh = db.prepare("SELECT * FROM playthroughs WHERE id = ?").get(id);
    if (!regenerate && fresh.turn_count > 0 && fresh.turn_count % settings.summary_every === 0) {
      const older = db.prepare("SELECT * FROM turns WHERE playthrough_id = ? ORDER BY idx").all(id).slice(0, -settings.recent_turns);
      if (older.length) {
        summarize(db, cfg, settings, { story: s, role, playthrough: fresh, turns: older.slice(-settings.summary_every * 2) })
          .then((summary) => summary && db.prepare("UPDATE playthroughs SET summary = ? WHERE id = ?").run(summary, id))
          .catch(() => {});
      }
    }

    // The buddy notices story progress. It can't slow down, change or break the story.
    const aside = regenerate ? null : buddy.noticeStory(u, { story: s, role, before: p, after: fresh, userText });
    const user = db.prepare("SELECT * FROM users WHERE id = ?").get(u.id);
    return [regenerate ? 200 : 201, {
      ...(aside ? { buddy: aside } : {}),
      turn: turnDto(saved),
      playthrough: playthroughDto(fresh, s, role),
      credits: creditsOf(user, settings),
    }];
  }

  const buddy = createBuddy(db, cfg, auth);

  // Route table with :id params.
  const compiled = Object.entries({ ...routes, ...buddy.routes }).map(([key, fn]) => {
    const [method, pattern] = key.split(" ");
    const re = new RegExp("^" + pattern.replace(/:id/g, "([A-Za-z0-9_-]+)") + "$");
    return { method, re, fn };
  });

  function match(method, pathname) {
    for (const r of compiled) {
      if (r.method !== method) continue;
      const m = r.re.exec(pathname);
      if (m) return (req, body, url) => r.fn(req, body, url, m[1]);
    }
    return null;
  }
  // The same handlers, for the live connection (lib/live.mjs).
  match.live = { auth, turn: takeTurn, foli: foliMessage, buddy: buddy.talk };
  return match;
}
