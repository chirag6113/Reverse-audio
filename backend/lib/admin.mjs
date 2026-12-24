// Admin panel (/admin) and its API (/admin/api/...), plus public media (/media/...).
// Admin sign-in: one account (setup-admin.mjs), HttpOnly SameSite=Strict session cookie.
// Mutating calls must be JSON and same-origin.

import fs from "node:fs/promises";
import path from "node:path";
import { randomBytes } from "node:crypto";
import { fileURLToPath } from "node:url";
import { AdminAuth, COOKIE_NAME, readCookie, sessionCookie, clearedCookie } from "./auth.mjs";
import { now, tx, getSettings, putSettings, DEFAULT_SETTINGS } from "./db.mjs";
import { HttpError } from "./errors.mjs";
import { buddyAdminRoutes } from "./buddy/admin.mjs";
import { GUILT, ROMANCE } from "./buddy/talk.mjs";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const PANEL_DIR = path.join(HERE, "..", "admin");
const PUBLIC_DIR = path.join(HERE, "..", "public");
const MAX_JSON_BYTES = 2_200_000; // room for one base64 image upload
const MAX_IMAGE_BYTES = 1_500_000;
const IMAGE_TYPES = { jpg: "image/jpeg", png: "image/png", webp: "image/webp" };

const SECURITY_HEADERS = {
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "no-referrer",
  "Content-Security-Policy": "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
};

const ASSETS = {
  "/admin": ["panel.html", "text/html; charset=utf-8"],
  "/admin/": ["panel.html", "text/html; charset=utf-8"],
  "/admin/panel.js": ["panel.js", "text/javascript; charset=utf-8"],
  "/admin/panel-buddy.js": ["panel-buddy.js", "text/javascript; charset=utf-8"],
  "/admin/panel.css": ["panel.css", "text/css; charset=utf-8"],
  "/admin/icon.png": ["icon.png", "image/png"],
  "/admin/foli-wave.webp": ["foli-wave.webp", "image/webp"],
  "/admin/foli-sleep.webp": ["foli-sleep.webp", "image/webp"],
};

function json(res, status, body, extra = {}) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...SECURITY_HEADERS, ...extra });
  res.end(JSON.stringify(body));
}

async function readJson(req) {
  if (!String(req.headers["content-type"] ?? "").startsWith("application/json")) throw new HttpError(415, "unsupported", "expected application/json");
  let size = 0;
  const chunks = [];
  for await (const c of req) {
    size += c.length;
    if (size > MAX_JSON_BYTES) throw new HttpError(413, "too_large", "request body too large");
    chunks.push(c);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}");
  } catch {
    throw new HttpError(400, "invalid", "invalid JSON");
  }
}

function sameOrigin(req) {
  const origin = req.headers.origin;
  if (!origin) return true;
  try { return new URL(origin).host === req.headers.host; } catch { return false; }
}

async function serveMedia(res, pathname, dataDir) {
  const m = /^\/media\/(characters|uploads)\/([a-z0-9-]+)\.(jpg|png|webp)$/.exec(pathname);
  if (!m) return false;
  const [, kind, name, ext] = m;
  const dir = kind === "characters" ? path.join(PUBLIC_DIR, "characters") : path.join(dataDir, "media");
  try {
    const body = await fs.readFile(path.join(dir, `${name}.${ext}`));
    res.writeHead(200, { "Content-Type": IMAGE_TYPES[ext], "Cache-Control": "public, max-age=86400", "X-Content-Type-Options": "nosniff" });
    res.end(body);
  } catch {
    json(res, 404, { error: "not found" });
  }
  return true;
}

async function saveUpload(dataDir, dataBase64) {
  const bytes = Buffer.from(String(dataBase64 ?? ""), "base64");
  if (!bytes.length) throw new HttpError(400, "invalid", "image is empty");
  if (bytes.length > MAX_IMAGE_BYTES) throw new HttpError(400, "invalid", "image must be 1.5 MB or smaller");
  let ext = null;
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) ext = "jpg";
  else if (bytes.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]))) ext = "png";
  else if (bytes.subarray(0, 4).toString() === "RIFF" && bytes.subarray(8, 12).toString() === "WEBP") ext = "webp";
  if (!ext) throw new HttpError(400, "invalid", "image must be a JPEG, PNG or WebP");
  const name = `${Date.now().toString(36)}-${randomBytes(4).toString("hex")}`;
  await fs.mkdir(path.join(dataDir, "media"), { recursive: true });
  await fs.writeFile(path.join(dataDir, "media", `${name}.${ext}`), bytes);
  return `/media/uploads/${name}.${ext}`;
}

// ---------- validation for admin-edited content ----------

const str = (v, field, max, { required = false } = {}) => {
  const s = String(v ?? "").trim();
  if (required && !s) throw new HttpError(400, "invalid", `${field} is required`);
  if (s.length > max) throw new HttpError(400, "invalid", `${field} must be at most ${max} characters`);
  return s;
};
const imagePath = (v, field) => {
  const s = String(v ?? "").trim();
  if (s && !/^\/media\/(characters|uploads)\/[a-z0-9-]+\.(jpg|png|webp)$/.test(s)) throw new HttpError(400, "invalid", `${field} must be a picture uploaded in this panel`);
  return s;
};
const slug = (s) => String(s).toLowerCase().normalize("NFKD").replace(/[^\p{Letter}\p{Number}]+/gu, "-").replace(/^-+|-+$/g, "").slice(0, 50) || "story";

function cleanStory(db, b) {
  const category = str(b.categoryId, "category", 60, { required: true });
  if (!db.prepare("SELECT 1 FROM categories WHERE id = ?").get(category)) throw new HttpError(400, "invalid", "unknown category");
  const milestones = (Array.isArray(b.milestones) ? b.milestones : []).map((m) => str(m, "milestone", 120)).filter(Boolean);
  if (milestones.length < 1 || milestones.length > 10) throw new HttpError(400, "invalid", "add 1 to 10 milestones");
  const roles = Array.isArray(b.roles) ? b.roles : [];
  if (roles.length < 1 || roles.length > 6) throw new HttpError(400, "invalid", "add 1 to 6 roles");
  return {
    title: str(b.title, "title", 80, { required: true }),
    tagline: str(b.tagline, "tagline", 140),
    intro: str(b.intro, "intro", 600, { required: true }),
    category,
    cover: imagePath(b.cover, "cover"),
    mature: b.mature ? 1 : 0,
    premium: b.premium ? 1 : 0,
    featured: b.featured ? 1 : 0,
    status: b.status === "published" ? "published" : "draft",
    background: str(b.background, "background", 3000, { required: true }),
    rules: str(b.rules, "rules", 2000),
    milestones,
    roles: roles.map((r, i) => {
      const suggestions = (Array.isArray(r.openingSuggestions) ? r.openingSuggestions : []).map((s) => str(s, "suggestion", 120)).filter(Boolean);
      if (suggestions.length < 2 || suggestions.length > 3) throw new HttpError(400, "invalid", `role ${i + 1}: add 2 or 3 opening suggestions`);
      return {
        id: r.id ? String(r.id).slice(0, 80) : null,
        label: str(r.label, `role ${i + 1} label`, 80, { required: true }),
        playerRole: str(r.playerRole, `role ${i + 1} player role`, 300, { required: true }),
        aiName: str(r.aiName, `role ${i + 1} character name`, 60, { required: true }),
        aiPersonality: str(r.aiPersonality, `role ${i + 1} personality`, 1000, { required: true }),
        aiImage: imagePath(r.aiImage, `role ${i + 1} image`),
        openingScene: str(r.openingScene, `role ${i + 1} opening scene`, 400, { required: true }),
        openingLine: str(r.openingLine, `role ${i + 1} opening line`, 400, { required: true }),
        suggestions,
      };
    }),
  };
}

function saveStory(db, id, s, isNew) {
  const t = now();
  tx(db, () => {
    if (isNew) {
      db.prepare(`INSERT INTO stories (id, title, tagline, intro, category_id, cover, mature, premium, status, background, rules,
        milestones, featured, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)`)
        .run(id, s.title, s.tagline, s.intro, s.category, s.cover, s.mature, s.premium, s.status, s.background, s.rules, JSON.stringify(s.milestones), s.featured, t, t);
    } else {
      db.prepare(`UPDATE stories SET title=?, tagline=?, intro=?, category_id=?, cover=?, mature=?, premium=?, status=?, background=?,
        rules=?, milestones=?, featured=?, updated_at=? WHERE id=?`)
        .run(s.title, s.tagline, s.intro, s.category, s.cover, s.mature, s.premium, s.status, s.background, s.rules, JSON.stringify(s.milestones), s.featured, t, id);
    }
    // Roles already used by someone's story progress are updated in place, never deleted.
    const used = new Set(db.prepare("SELECT DISTINCT role_id FROM playthroughs WHERE story_id = ?").all(id).map((r) => r.role_id));
    const keep = new Set();
    s.roles.forEach((r, i) => {
      const existing = r.id && db.prepare("SELECT 1 FROM story_roles WHERE id = ? AND story_id = ?").get(r.id, id);
      const roleId = existing ? r.id : `${id}-${slug(r.label)}-${randomBytes(2).toString("hex")}`;
      keep.add(roleId);
      if (existing) {
        db.prepare(`UPDATE story_roles SET label=?, player_role=?, ai_name=?, ai_personality=?, ai_image=?, opening_scene=?, opening_line=?,
          opening_suggestions=?, sort=? WHERE id=?`).run(r.label, r.playerRole, r.aiName, r.aiPersonality, r.aiImage, r.openingScene, r.openingLine, JSON.stringify(r.suggestions), i, roleId);
      } else {
        db.prepare(`INSERT INTO story_roles (id, story_id, label, player_role, ai_name, ai_personality, ai_image, opening_scene, opening_line,
          opening_suggestions, sort) VALUES (?,?,?,?,?,?,?,?,?,?,?)`).run(roleId, id, r.label, r.playerRole, r.aiName, r.aiPersonality, r.aiImage, r.openingScene, r.openingLine, JSON.stringify(r.suggestions), i);
      }
    });
    for (const old of db.prepare("SELECT id FROM story_roles WHERE story_id = ?").all(id)) {
      if (!keep.has(old.id)) {
        if (used.has(old.id)) throw new HttpError(409, "in_use", "A role that players are using can't be removed. Edit it instead.");
        db.prepare("DELETE FROM story_roles WHERE id = ?").run(old.id);
      }
    }
  });
}

function storyForAdmin(db, id) {
  const s = db.prepare(`SELECT s.*, c.name AS category_name,
    (SELECT COUNT(*) FROM playthroughs p WHERE p.story_id = s.id) AS plays,
    (SELECT COUNT(*) FROM playthroughs p WHERE p.story_id = s.id AND p.completed = 1) AS completions
    FROM stories s JOIN categories c ON c.id = s.category_id WHERE s.id = ?`).get(id);
  if (!s) return null;
  const roles = db.prepare("SELECT * FROM story_roles WHERE story_id = ? ORDER BY sort").all(id).map((r) => ({
    id: r.id, label: r.label, playerRole: r.player_role, aiName: r.ai_name, aiPersonality: r.ai_personality, aiImage: r.ai_image,
    openingScene: r.opening_scene, openingLine: r.opening_line, openingSuggestions: JSON.parse(r.opening_suggestions),
  }));
  return {
    id: s.id, title: s.title, tagline: s.tagline, intro: s.intro, categoryId: s.category_id, categoryName: s.category_name,
    cover: s.cover, mature: !!s.mature, premium: !!s.premium, featured: !!s.featured, status: s.status,
    background: s.background, rules: s.rules, milestones: JSON.parse(s.milestones), roles,
    plays: s.plays, completions: s.completions, updatedAt: s.updated_at,
  };
}

const SETTING_RULES = {
  signup_credits: [0, 1000], free_credits_daily: [0, 1000], premium_credits_daily: [0, 10000],
  ad_reward_credits: [0, 100], ad_rewards_per_day: [0, 50], recent_turns: [2, 30], summary_every: [2, 50], min_turns_per_chapter: [1, 30],
  companion_daily_messages: [0, 1000], buddy_daily_messages: [1, 1000], buddy_daily_growth: [0, 10000],
};

const SETTING_LABELS = {
  signup_credits: "Credits for new players", free_credits_daily: "Free credits per day", premium_credits_daily: "Free credits per day for Premium",
  ad_reward_credits: "Credits per ad", ad_rewards_per_day: "Ads per player per day", recent_turns: "Recent turns sent to the AI",
  summary_every: "Summary refresh interval", min_turns_per_chapter: "Minimum replies per chapter",
  companion_daily_messages: "Foli chat messages per day", buddy_daily_messages: "Buddy chat messages per day", buddy_daily_growth: "Growth per day from small things",
};

function cleanSettings(b) {
  const out = {};
  for (const [k, [lo, hi]] of Object.entries(SETTING_RULES)) {
    if (b[k] === undefined) continue;
    const n = Number(b[k]);
    if (!Number.isInteger(n) || n < lo || n > hi) throw new HttpError(400, "invalid", `${SETTING_LABELS[k]} must be a whole number from ${lo} to ${hi}`);
    out[k] = n;
  }
  if (b.primary_model !== undefined) out.primary_model = str(b.primary_model, "primary model", 80, { required: true });
  if (b.fallback_model !== undefined) out.fallback_model = str(b.fallback_model, "fallback model", 80, { required: true });
  if (b.fallback_enabled !== undefined) out.fallback_enabled = Boolean(b.fallback_enabled);
  if (b.style_prompt !== undefined) out.style_prompt = str(b.style_prompt, "style prompt", 2000, { required: true });
  return out;
}

export function createAdminRoutes(db, cfg, options = {}) {
  const auth = new AdminAuth(cfg.dataDir, options);

  const daysAgo = (n) => new Date(Date.now() - n * 864e5).toISOString().slice(0, 10);
  /** One row per UTC day, oldest first, also for days on which nothing happened. */
  function lastDays(count) {
    const from = daysAgo(count - 1);
    const by = (sql) => new Map(db.prepare(sql).all(from).map((r) => [r.day, r]));
    const played = by(`SELECT substr(t.created_at, 1, 10) day, COUNT(*) replies, COUNT(DISTINCT p.user_id) players
      FROM turns t JOIN playthroughs p ON p.id = t.playthrough_id WHERE t.user_text IS NOT NULL AND t.created_at >= ? GROUP BY day`);
    const joined = by("SELECT substr(created_at, 1, 10) day, COUNT(*) n FROM users WHERE created_at >= ? GROUP BY day");
    return Array.from({ length: count }, (_, i) => daysAgo(count - 1 - i))
      .map((day) => ({ day, replies: played.get(day)?.replies ?? 0, players: played.get(day)?.players ?? 0, joined: joined.get(day)?.n ?? 0 }));
  }

  const api = {
    "GET /admin/api/overview": () => {
      const day = new Date().toISOString().slice(0, 10);
      const one = (sql, ...p) => Object.values(db.prepare(sql).get(...p))[0] ?? 0;
      const calls = db.prepare(`SELECT COUNT(*) n, SUM(ok) ok, SUM(fallback) fb, AVG(ms) ms FROM ai_calls WHERE purpose = 'turn' AND created_at >= ?`).get(day);
      return {
        users: one("SELECT COUNT(*) FROM users"),
        activeToday: one("SELECT COUNT(*) FROM users WHERE last_seen_at >= ?", day),
        storiesStartedToday: one("SELECT COUNT(*) FROM playthroughs WHERE created_at >= ?", day),
        turnsToday: one("SELECT COUNT(*) FROM turns WHERE user_text IS NOT NULL AND created_at >= ?", day),
        creditsSpentToday: -one("SELECT COALESCE(SUM(delta),0) FROM credit_ledger WHERE delta < 0 AND created_at >= ?", day),
        openReports: one("SELECT COUNT(*) FROM reports WHERE status = 'open'"),
        aiFailuresToday: (calls.n ?? 0) - (calls.ok ?? 0),
        aiFallbacksToday: calls.fb ?? 0,
        aiAvgMsToday: Math.round(calls.ms ?? 0),
        publishedStories: one("SELECT COUNT(*) FROM stories WHERE status = 'published'"),
        draftStories: one("SELECT COUNT(*) FROM stories WHERE status = 'draft'"),
        days: lastDays(14),
        topStories: db.prepare(`SELECT s.id, s.title, s.cover, COUNT(t.id) replies, COUNT(DISTINCT p.user_id) players
          FROM turns t JOIN playthroughs p ON p.id = t.playthrough_id JOIN stories s ON s.id = p.story_id
          WHERE t.user_text IS NOT NULL AND t.created_at >= ? GROUP BY s.id ORDER BY replies DESC, s.title LIMIT 5`).all(daysAgo(6)),
        latestReports: db.prepare(`SELECT r.id, r.reason, r.content, r.created_at createdAt, s.title storyTitle FROM reports r
          LEFT JOIN stories s ON s.id = r.story_id WHERE r.status = 'open' ORDER BY r.created_at DESC LIMIT 3`).all(),
        eggs: one("SELECT COUNT(*) FROM companions WHERE status = 'egg'"),
        buddies: one("SELECT COUNT(*) FROM companions WHERE status = 'active'"),
      };
    },

    "GET /admin/api/stories": () => ({
      stories: db.prepare(`SELECT s.id FROM stories s ORDER BY s.updated_at DESC`).all().map((r) => storyForAdmin(db, r.id)),
    }),
    "GET /admin/api/stories/:id": (_b, id) => {
      const s = storyForAdmin(db, id);
      if (!s) throw new HttpError(404, "not_found", "no such story");
      return { story: s };
    },
    "POST /admin/api/stories": (b) => {
      const s = cleanStory(db, b);
      let id = slug(s.title);
      for (let n = 2; db.prepare("SELECT 1 FROM stories WHERE id = ?").get(id); n++) id = `${slug(s.title)}-${n}`;
      saveStory(db, id, s, true);
      return [201, { story: storyForAdmin(db, id) }];
    },
    "PUT /admin/api/stories/:id": (b, id) => {
      if (!db.prepare("SELECT 1 FROM stories WHERE id = ?").get(id)) throw new HttpError(404, "not_found", "no such story");
      saveStory(db, id, cleanStory(db, b), false);
      return { story: storyForAdmin(db, id) };
    },
    "DELETE /admin/api/stories/:id": (_b, id) => {
      const used = db.prepare("SELECT COUNT(*) n FROM playthroughs WHERE story_id = ?").get(id).n;
      if (used) throw new HttpError(409, "in_use", `${used} player(s) have progress in this story. Unpublish it instead.`);
      const r = db.prepare("DELETE FROM stories WHERE id = ?").run(id);
      if (!r.changes) throw new HttpError(404, "not_found", "no such story");
      return { ok: true };
    },

    "GET /admin/api/categories": () => ({
      categories: db.prepare(`SELECT c.*, (SELECT COUNT(*) FROM stories s WHERE s.category_id = c.id) AS stories FROM categories c ORDER BY sort`).all(),
    }),
    "POST /admin/api/categories": (b) => {
      const name = str(b.name, "name", 40, { required: true });
      const id = slug(name);
      if (db.prepare("SELECT 1 FROM categories WHERE id = ?").get(id)) throw new HttpError(409, "exists", "that category already exists");
      const sort = db.prepare("SELECT COALESCE(MAX(sort),0)+1 s FROM categories").get().s;
      db.prepare("INSERT INTO categories (id, name, sort) VALUES (?,?,?)").run(id, name, sort);
      return [201, { category: { id, name, sort, stories: 0 } }];
    },
    "PUT /admin/api/categories/:id": (b, id) => {
      const r = db.prepare("UPDATE categories SET name = ? WHERE id = ?").run(str(b.name, "name", 40, { required: true }), id);
      if (!r.changes) throw new HttpError(404, "not_found", "no such category");
      return { ok: true };
    },
    "DELETE /admin/api/categories/:id": (_b, id) => {
      const n = db.prepare("SELECT COUNT(*) n FROM stories WHERE category_id = ?").get(id).n;
      if (n) throw new HttpError(409, "in_use", `${n} stories use this category. Move them first.`);
      db.prepare("DELETE FROM categories WHERE id = ?").run(id);
      return { ok: true };
    },

    "GET /admin/api/users": (_b, _id, url) => {
      const q = `%${(url.searchParams.get("q") ?? "").trim().slice(0, 60)}%`;
      const page = Math.max(1, Number(url.searchParams.get("page")) || 1);
      const size = 25;
      const total = db.prepare("SELECT COUNT(*) n FROM users WHERE first_name || ' ' || last_name LIKE ? OR id LIKE ?").get(q, q).n;
      const rows = db.prepare(`SELECT u.*, (SELECT COUNT(*) FROM playthroughs p WHERE p.user_id = u.id) AS stories,
        (SELECT COUNT(*) FROM turns t JOIN playthroughs p ON p.id = t.playthrough_id WHERE p.user_id = u.id AND t.user_text IS NOT NULL) AS turns,
        (SELECT CASE WHEN c.status = 'egg' THEN e.name ELSE c.name || ' · ' || e.species || ', ' || lower(g.name) END FROM companions c
          JOIN buddy_eggs e ON e.id = c.egg_id JOIN buddy_stages g ON g.stage = c.stage WHERE c.user_id = u.id AND c.status != 'reset') AS buddy
        FROM users u WHERE first_name || ' ' || last_name LIKE ? OR id LIKE ? ORDER BY last_seen_at DESC LIMIT ? OFFSET ?`)
        .all(q, q, size, (page - 1) * size);
      return {
        total, page, pageSize: size,
        users: rows.map((u) => ({
          id: u.id, name: `${u.first_name} ${u.last_name}`.trim(), birthDate: u.birth_date, gender: u.gender,
          freeCredits: u.free_credits, paidCredits: u.paid_credits, premiumUntil: u.premium_until || null,
          stories: u.stories, turns: u.turns, buddy: u.buddy ?? null, createdAt: u.created_at, lastSeenAt: u.last_seen_at,
        })),
      };
    },
    "POST /admin/api/users/:id/credits": (b, id) => {
      const delta = Number(b.delta);
      if (!Number.isInteger(delta) || delta === 0 || Math.abs(delta) > 10000) throw new HttpError(400, "invalid", "delta must be a whole number between -10000 and 10000");
      const note = str(b.note, "note", 200, { required: true });
      tx(db, () => {
        const u = db.prepare("SELECT paid_credits FROM users WHERE id = ?").get(id);
        if (!u) throw new HttpError(404, "not_found", "no such user");
        if (u.paid_credits + delta < 0) throw new HttpError(400, "invalid", "credits can't go below zero");
        db.prepare("UPDATE users SET paid_credits = paid_credits + ? WHERE id = ?").run(delta, id);
        db.prepare("INSERT INTO credit_ledger (user_id, delta, pool, reason, ref, created_at) VALUES (?,?,?,?,?,?)").run(id, delta, "paid", "admin", note, now());
      });
      return { ok: true };
    },

    "GET /admin/api/reports": (_b, _id, url) => {
      const status = url.searchParams.get("status");
      const rows = db.prepare(`SELECT r.*, s.title FROM reports r LEFT JOIN stories s ON s.id = r.story_id
        ${["open", "resolved", "dismissed"].includes(status) ? "WHERE r.status = ?" : ""} ORDER BY r.created_at DESC LIMIT 500`)
        .all(...(["open", "resolved", "dismissed"].includes(status) ? [status] : []));
      return { reports: rows.map((r) => ({ id: r.id, storyTitle: r.title, reason: r.reason, note: r.note, content: r.content, status: r.status, createdAt: r.created_at })) };
    },
    "POST /admin/api/reports/status": (b) => {
      const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 500) : [];
      if (!ids.length) throw new HttpError(400, "invalid", "ids is required");
      if (!["open", "resolved", "dismissed"].includes(b.status)) throw new HttpError(400, "invalid", "status must be open, resolved or dismissed");
      const stmt = db.prepare("UPDATE reports SET status = ?, reviewed_at = ? WHERE id = ?");
      const changed = tx(db, () => ids.reduce((n, id) => n + stmt.run(b.status, now(), id).changes, 0));
      return { changed };
    },

    "GET /admin/api/settings": () => ({ settings: getSettings(db), defaults: DEFAULT_SETTINGS, fallbackKeyConfigured: Boolean(cfg.openaiKey) }),
    "PUT /admin/api/settings": (b) => ({ settings: putSettings(db, cleanSettings(b)) }),

    "GET /admin/api/ai-usage": () => {
      const since = new Date(Date.now() - 14 * 864e5).toISOString();
      return {
        days: db.prepare(`SELECT substr(created_at,1,10) day, COUNT(*) calls, SUM(ok) ok, SUM(fallback) fallbacks, CAST(AVG(ms) AS INTEGER) avgMs
          FROM ai_calls WHERE created_at >= ? GROUP BY day ORDER BY day DESC`).all(since),
        models: db.prepare(`SELECT model, purpose, COUNT(*) calls, SUM(ok) ok, CAST(AVG(ms) AS INTEGER) avgMs FROM ai_calls
          WHERE created_at >= ? GROUP BY model, purpose ORDER BY calls DESC`).all(since),
        recentErrors: db.prepare(`SELECT created_at createdAt, model, purpose, error FROM ai_calls WHERE ok = 0 ORDER BY id DESC LIMIT 20`).all(),
      };
    },

    "GET /admin/api/story-analytics": () => ({
      stories: db.prepare(`SELECT s.id, s.title, s.status,
        COUNT(p.id) starts, SUM(p.completed) completions,
        CAST(COALESCE(AVG(p.turn_count),0) AS REAL) avgTurns,
        SUM(CASE WHEN p.turn_count = 0 THEN 1 ELSE 0 END) leftAtOpening
        FROM stories s LEFT JOIN playthroughs p ON p.story_id = s.id GROUP BY s.id ORDER BY starts DESC`).all()
        .map((r) => ({ ...r, completions: r.completions ?? 0, avgTurns: Math.round(r.avgTurns * 10) / 10 })),
    }),

    "POST /admin/api/images": async (b) => [201, { image: await saveUpload(cfg.dataDir, b.dataBase64) }],
  };

  const compiled = Object.entries({ ...api, ...buddyAdminRoutes(db, { isUnkind: (t) => GUILT.test(t) || ROMANCE.test(t) }) }).map(([key, fn]) => {
    const [method, pattern] = key.split(" ");
    return { method, re: new RegExp("^" + pattern.replace(":id", "([A-Za-z0-9_-]+)") + "$"), fn };
  });

  return async function handle(req, res, url) {
    const { pathname } = url;

    if (req.method === "GET" && pathname.startsWith("/media/")) {
      if (!(await serveMedia(res, pathname, cfg.dataDir))) json(res, 404, { error: "not found" });
      return true;
    }
    if (!pathname.startsWith("/admin")) return false;

    const font = req.method === "GET" && /^\/admin\/fonts\/([a-z0-9-]+)\.woff2$/.exec(pathname);
    if (font) {
      try {
        const body = await fs.readFile(path.join(PANEL_DIR, "fonts", `${font[1]}.woff2`));
        res.writeHead(200, { "Content-Type": "font/woff2", "Cache-Control": "public, max-age=604800", ...SECURITY_HEADERS });
        res.end(body);
      } catch {
        json(res, 404, { error: "not found" });
      }
      return true;
    }
    if (req.method === "GET" && ASSETS[pathname]) {
      const [file, type] = ASSETS[pathname];
      res.writeHead(200, { "Content-Type": type, "Cache-Control": "no-cache", ...SECURITY_HEADERS });
      res.end(await fs.readFile(path.join(PANEL_DIR, file)));
      return true;
    }
    if (!pathname.startsWith("/admin/api/")) {
      json(res, 404, { error: "not found" });
      return true;
    }
    if (req.method !== "GET" && !sameOrigin(req)) {
      json(res, 403, { error: "cross-origin request refused" });
      return true;
    }

    try {
      const token = readCookie(req, COOKIE_NAME);
      if (req.method === "POST" && pathname === "/admin/api/login") {
        const b = await readJson(req);
        const r = await auth.login(b.username, b.password, req.socket.remoteAddress ?? "?");
        if (r.ok) json(res, 200, { username: r.username }, { "Set-Cookie": sessionCookie(r.token) });
        else json(res, r.status, { error: r.error });
        return true;
      }
      if (req.method === "POST" && pathname === "/admin/api/logout") {
        auth.logout(token);
        json(res, 200, { ok: true }, { "Set-Cookie": clearedCookie() });
        return true;
      }
      const username = auth.check(token);
      if (!username) {
        json(res, 401, { error: "Please sign in." });
        return true;
      }
      if (req.method === "GET" && pathname === "/admin/api/me") {
        json(res, 200, { username, openReports: db.prepare("SELECT COUNT(*) n FROM reports WHERE status = 'open'").get().n });
        return true;
      }
      for (const r of compiled) {
        if (r.method !== req.method) continue;
        const m = r.re.exec(pathname);
        if (!m) continue;
        const body = req.method === "GET" || req.method === "DELETE" ? {} : await readJson(req);
        const out = await r.fn(body, m[1], url);
        const [status, payload] = Array.isArray(out) ? out : [200, out];
        json(res, status, payload);
        return true;
      }
      json(res, 404, { error: "not found" });
    } catch (e) {
      if (e instanceof HttpError) json(res, e.status, { error: e.message });
      else {
        console.error("[admin]", e);
        json(res, 500, { error: "internal error" });
      }
    }
    return true;
  };
}
