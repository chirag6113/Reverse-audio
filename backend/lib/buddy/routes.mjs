// /v1/buddy/...: Living Companion for the app. Same sign-in as everything else; every route works only on
// the signed-in player's own buddy, which is looked up from their account and never from an id they send.

import { HttpError } from "../errors.mjs";
import { AiError, checkInput, EXPLICIT } from "../ai.mjs";
import { now, tx, getSettings } from "../db.mjs";
import { APP_EVENTS, track } from "../events.mjs";
import * as rules from "./rules.mjs";
import { today, open, finish, reflect } from "./daily.mjs";
import { converse } from "./talk.mjs";

const EMPTY = { xp: 0, bond: 0, levelUp: null };

export function createBuddy(db, cfg, auth) {
  const talking = new Set(); // one answer at a time per buddy

  /** Turns rule and AI errors into the API's own kind. */
  const guard = (fn) => async (...args) => {
    try { return await fn(...args); } catch (e) {
      if (e instanceof rules.BuddyError) throw new HttpError(e.status, e.code, e.message);
      if (e instanceof AiError) throw new HttpError(e.status, e.status === 422 ? "content" : "ai_failed", e.userMessage);
      throw e;
    }
  };
  const zone = (req) => String(req.headers["x-time-zone"] ?? "");

  function load(req, { egg = false, hatched = false } = {}) {
    const user = auth(req);
    const c = rules.useZone(db, rules.activeBuddy(db, user.id), zone(req));
    if (!c && (egg || hatched)) throw new HttpError(404, "no_buddy", "You don't have a buddy yet.");
    if (hatched && c.status !== "active") throw new HttpError(409, "not_hatched", "It needs to hatch first.");
    return { user, c };
  }
  const show = (user, c, extra = {}) => ({ buddy: c && rules.buddyDto(db, c, { statusLine: rules.statusLine(db, c, user) }), ...extra });
  const fresh = (user) => rules.activeBuddy(db, user.id);
  const cleanText = (text, what, max) => {
    const s = String(text ?? "").replace(/\s+/g, " ").trim();
    if (!s) throw new HttpError(400, "invalid", `${what} is empty.`);
    if (s.length > max) throw new HttpError(400, "invalid", `${what} can be up to ${max} characters.`);
    const blocked = checkInput(s);
    if (blocked?.code === "crisis") throw new HttpError(blocked.status, blocked.code, blocked.message);
    if (blocked) throw new HttpError(422, "content", "Let's talk about something else together.");
    return s;
  };
  const memoryDto = (m) => ({ id: m.id, kind: m.kind, title: m.title, text: m.text, stage: m.stage, favorite: Boolean(m.favorite), storyId: m.story_id, createdAt: m.created_at });
  const ownMemory = (c, id) => {
    const m = db.prepare("SELECT * FROM buddy_memories WHERE id = ? AND companion_id = ?").get(id, c.id);
    if (!m) throw new HttpError(404, "not_found", "That memory wasn't found.");
    return m;
  };

  async function talk(req, body, live) {
    const { user, c } = load(req, { hatched: true });
    const settings = getSettings(db);
    const message = cleanText(body.message, "Your message", 400);
    const day = rules.localDay(c.tz);
    const since = db.prepare("SELECT created_at FROM buddy_messages WHERE companion_id = ? AND sender = 'me' ORDER BY id DESC LIMIT ?").all(c.id, settings.buddy_daily_messages);
    if (since.filter((m) => rules.localDay(c.tz, new Date(m.created_at)) === day).length >= settings.buddy_daily_messages) {
      throw new HttpError(429, "buddy_sleepy", `${c.name} talked so much today that it fell asleep smiling. Come back whenever you like.`);
    }
    if (talking.has(c.id)) throw new HttpError(409, "busy", `${c.name} is still answering.`);
    talking.add(c.id);
    try {
      const out = await converse(db, cfg, settings, c, user, message, live);
      return [200, { ...out, ...show(user, fresh(user)) }];
    } finally { talking.delete(c.id); }
  }

  const routes = {
    "GET /v1/buddy/eggs": (req) => {
      auth(req);
      return [200, { eggs: db.prepare("SELECT id FROM buddy_eggs WHERE enabled = 1 ORDER BY sort").all().map((e) => rules.eggDto(rules.eggOf(db, e.id))) }];
    },
    "GET /v1/buddy": (req) => {
      const { user, c } = load(req);
      if (!c) return [200, { buddy: null, milestones: [] }];
      const v = rules.visit(db, c);
      return [200, show(user, v.buddy, { milestones: v.milestones })];
    },
    "POST /v1/buddy/egg": (req, body) => { const user = auth(req); return [201, show(user, rules.chooseEgg(db, user, String(body.eggId ?? ""), zone(req)))]; },
    "POST /v1/buddy/egg/return": (req) => { const { c } = load(req, { egg: true }); rules.returnEgg(db, c); return [200, { buddy: null }]; },
    "POST /v1/buddy/egg/touch": (req, body) => { const { user, c } = load(req, { egg: true }); return [200, show(user, rules.touchEgg(db, c, body.count))]; },
    "POST /v1/buddy/egg/wish": (req, body) => { const { user, c } = load(req, { egg: true }); return [200, show(user, rules.wish(db, c, cleanText(body.text, "Your whisper", 200)))]; },
    "POST /v1/buddy/hatch": (req) => { const { user, c } = load(req, { egg: true }); const r = rules.hatch(db, c); return [200, show(user, r.buddy, { already: r.already })]; },
    "POST /v1/buddy/name": (req, body) => {
      const { user, c } = load(req, { hatched: true });
      if (EXPLICIT.test(String(body.name ?? ""))) throw new HttpError(422, "content", "Please choose a different name.");
      return [200, show(user, rules.rename(db, c, body.name))];
    },
    "POST /v1/buddy/evolve": (req, body) => { const { user, c } = load(req, { hatched: true }); const r = rules.evolve(db, c, body.to); return [200, show(user, r.buddy, { already: r.already, milestones: r.milestones ?? [] })]; },
    "POST /v1/buddy/care": (req) => {
      const { user, c } = load(req, { hatched: true });
      const r = tx(db, () => { const gained = rules.award(db, c.id, "care"); if (gained.bond) rules.nudge(db, c, "affection"); return { gained, milestones: rules.checkMilestones(db, c.id) }; });
      return [200, show(user, fresh(user), r)];
    },
    "POST /v1/buddy/goodbye": (req, body) => { const { c } = load(req, { egg: true }); rules.sayGoodbye(db, c, body.name); return [200, { buddy: null }]; },

    "GET /v1/buddy/messages": (req) => {
      const { c } = load(req, { hatched: true });
      const rows = db.prepare("SELECT * FROM (SELECT * FROM buddy_messages WHERE companion_id = ? ORDER BY id DESC LIMIT 60) ORDER BY id").all(c.id);
      return [200, { messages: rows.map((m) => ({ id: m.id, mine: m.sender === "me", text: m.text, mood: m.mood, createdAt: m.created_at })) }];
    },
    "POST /v1/buddy/chat": (req, body) => talk(req, body, {}),

    "GET /v1/buddy/today": (req) => { const { user, c } = load(req, { hatched: true }); return [200, today(db, c, user)]; },
    "POST /v1/buddy/today/:id/open": async (req, _b, _u, id) => { const { user, c } = load(req, { hatched: true }); return [200, { item: await open(db, cfg, getSettings(db), c, user, id) }]; },
    "POST /v1/buddy/today/:id/finish": async (req, body, _u, id) => {
      const { user, c } = load(req, { hatched: true });
      if (body.answer !== undefined) cleanText(body.answer, "Your answer", 200);
      const key = `${c.id}|${id}`;
      if (talking.has(key)) throw new HttpError(409, "busy", `${c.name} is still thinking.`);
      talking.add(key);
      try { return [200, { ...(await finish(db, cfg, getSettings(db), c, user, id, body)), ...show(user, fresh(user)) }]; } finally { talking.delete(key); }
    },

    "GET /v1/buddy/memories": (req) => {
      const { c } = load(req, { egg: true });
      return [200, { memories: db.prepare("SELECT * FROM buddy_memories WHERE companion_id = ? ORDER BY created_at DESC, rowid DESC LIMIT 300").all(c.id).map(memoryDto) }];
    },
    "POST /v1/buddy/memories/:id/favorite": (req, body, _u, id) => {
      const { c } = load(req, { egg: true });
      ownMemory(c, id);
      db.prepare("UPDATE buddy_memories SET favorite = ? WHERE id = ?").run(body.on === false ? 0 : 1, id);
      return [200, { memory: memoryDto(ownMemory(c, id)) }];
    },
    "POST /v1/buddy/memories/:id/revisit": async (req, _b, _u, id) => {
      const { user, c } = load(req, { hatched: true });
      const m = ownMemory(c, id);
      const line = await reflect(db, cfg, getSettings(db), c, user, m);
      const gained = tx(db, () => {
        db.prepare("UPDATE buddy_memories SET recalled = recalled + 1, recalled_at = ? WHERE id = ?").run(now(), id);
        return rules.award(db, c.id, "revisit", { ref: `${rules.localDay(c.tz)}:${id}` });
      });
      return [200, { line, gained, ...show(user, fresh(user)) }];
    },
    /** The journal belongs to the player: they can make the buddy forget something. */
    "DELETE /v1/buddy/memories/:id": (req, _b, _u, id) => {
      const { c } = load(req, { egg: true });
      const m = ownMemory(c, id);
      // Keep the entry's key but nothing else, so the same event isn't written down again.
      if (["fact", "daily"].includes(m.kind)) db.prepare("DELETE FROM buddy_memories WHERE id = ?").run(id);
      else throw new HttpError(409, "keepsake", "That's one of your milestones. It stays.");
      return [200, { ok: true }];
    },

    "POST /v1/events": (req, body) => {
      const user = auth(req);
      const name = String(body.name ?? "");
      if (!APP_EVENTS.includes(name)) throw new HttpError(400, "invalid", "Unknown event.");
      const day = now().slice(0, 10);
      if (db.prepare("SELECT COUNT(*) n FROM events WHERE user_id = ? AND day = ?").get(user.id, day).n < 300) {
        track(db, user.id, name, typeof body.egg === "string" && db.prepare("SELECT 1 FROM buddy_eggs WHERE id = ?").get(body.egg) ? { egg: body.egg } : {});
      }
      return [202, { ok: true }];
    },
  };

  /**
   * Called after a story reply has been saved. Never throws and never touches the story: the buddy just notices.
   * Returns a small aside for the story screen, or null.
   */
  function noticeStory(user, { story, role, before, after, userText }) {
    try {
      return tx(db, () => {
        const c = rules.activeBuddy(db, user.id);
        if (after.completed && !before.completed) track(db, user.id, "story_completed", { story: story.id });
        if (!c) return null;
        const line = (kind) => { const t = rules.templates(db, kind); return t.length ? rules.fill(t[Math.floor(Math.random() * t.length)], { name: user.first_name, buddy: c.name, character: role.ai_name, story: story.title }) : ""; };
        if (c.status === "egg") {
          const add = Math.min(rules.STORY_WARMTH, rules.STORY_WARMTH_MAX - c.warm_story);
          if (add <= 0) return null;
          db.prepare("UPDATE companions SET warm_story = warm_story + ? WHERE id = ?").run(add, c.id);
          return { kind: "egg", egg: c.egg_id, name: "", stage: 1, line: c.warm_story === 0 ? line("aside_egg") : "", gained: EMPTY, warmth: rules.warmthOf(db, rules.activeBuddy(db, user.id)).value };
        }
        const chapters = JSON.parse(story.milestones || "[]");
        // Counted once per story, role and chapter, so starting over again and again doesn't grow a buddy.
        const key = `${story.id}:${role.id}`;
        let gained = rules.award(db, c.id, "story_reply"), said = "";
        const plus = (g) => { gained = { xp: gained.xp + g.xp, bond: gained.bond + g.bond, levelUp: g.levelUp ?? gained.levelUp }; };
        if (after.stage > before.stage) {
          plus(rules.award(db, c.id, "story_chapter", { ref: `${key}:${after.stage}` }));
          rules.remember(db, c, { kind: "story", ref: `${key}:${after.stage}`, storyId: story.id, importance: 2, title: `${story.title}: ${chapters[after.stage - 1] ?? `chapter ${after.stage}`}`, text: `You reached a new chapter with ${role.ai_name}. You had just said: “${String(userText).slice(0, 160)}”.` });
          said = line("aside");
        }
        if (after.completed && !before.completed) {
          plus(rules.award(db, c.id, "story_end", { ref: key }));
          rules.remember(db, c, { kind: "story", ref: `${key}:end`, storyId: story.id, importance: 4, title: `The end of ${story.title}`, text: `You finished the story with ${role.ai_name}. Your last words were: “${String(userText).slice(0, 160)}”.` });
          said = line("aside_end");
        }
        const milestones = rules.checkMilestones(db, c.id);
        if (!said && !milestones.length && !gained.levelUp) return null;
        const cur = rules.activeBuddy(db, user.id), next = rules.nextStage(db, cur);
        return { kind: "buddy", egg: c.egg_id, name: c.name, stage: c.stage, line: said, gained, milestones, ready: Boolean(next) && cur.growth_xp >= next.min_xp };
      });
    } catch (e) {
      console.error("[buddy] story notice failed", e);
      return null;
    }
  }

  for (const key of Object.keys(routes)) routes[key] = guard(routes[key]);
  return { routes, talk: guard(talk), noticeStory };
}
