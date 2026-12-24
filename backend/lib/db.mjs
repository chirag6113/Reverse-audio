// Database for the Kindred story backend: SQLite via Node's built-in node:sqlite
// (no installs). Schema is versioned with PRAGMA user_version so later changes
// migrate existing data instead of resetting it.

import { DatabaseSync } from "node:sqlite";
import fs from "node:fs";
import path from "node:path";
import { SEED_CATEGORIES, SEED_STORIES } from "./seed.mjs";
import { MORE_STORIES } from "./stories.mjs";
import { ACTIVITIES, BOND_LEVELS, EGGS, MILESTONES, REWARDS, STAGES, TEMPLATES } from "./buddy/content.mjs";

export const DEFAULT_SETTINGS = {
  signup_credits: 20,          // one-time welcome credits
  free_credits_daily: 15,      // free allowance, topped back up each UTC day
  premium_credits_daily: 150,  // daily allowance while premium is active
  ad_reward_credits: 5,        // per verified rewarded ad
  ad_rewards_per_day: 5,
  primary_model: "llama3.2:3b",
  fallback_model: "gpt-4o-mini",
  fallback_enabled: true,
  recent_turns: 8,             // turns sent verbatim; older ones live in the summary
  summary_every: 6,            // refresh the story summary every N turns
  min_turns_per_chapter: 4,    // a chapter (milestone) can't end sooner than this
  companion_daily_messages: 40, // free chat messages to Foli per player per UTC day
  buddy_daily_growth: 160,     // Living Companion: growth a day from everyday things (chapters and milestones come on top)
  buddy_daily_messages: 120,   // Living Companion: chat messages to the buddy per player per day
  style_prompt:
    "Write like a light visual novel. Keep the scene to one or two short, simple sentences. " +
    "Keep the character's line natural and under 40 words. Use plain, everyday English.",
};

const MIGRATIONS = [
  // v1
  `CREATE TABLE users (
     id TEXT PRIMARY KEY, token_hash TEXT NOT NULL UNIQUE,
     first_name TEXT NOT NULL, last_name TEXT NOT NULL DEFAULT '', gender TEXT NOT NULL DEFAULT '',
     birth_date TEXT NOT NULL, genres TEXT NOT NULL DEFAULT '[]', preferred_characters TEXT NOT NULL DEFAULT '[]',
     language TEXT NOT NULL DEFAULT 'en',
     free_credits INTEGER NOT NULL DEFAULT 0, free_day TEXT NOT NULL DEFAULT '',
     paid_credits INTEGER NOT NULL DEFAULT 0, premium_until TEXT NOT NULL DEFAULT '',
     created_at TEXT NOT NULL, last_seen_at TEXT NOT NULL);
   CREATE TABLE categories (id TEXT PRIMARY KEY, name TEXT NOT NULL, sort INTEGER NOT NULL DEFAULT 0);
   CREATE TABLE stories (
     id TEXT PRIMARY KEY, title TEXT NOT NULL, tagline TEXT NOT NULL DEFAULT '', intro TEXT NOT NULL DEFAULT '',
     category_id TEXT NOT NULL REFERENCES categories(id), cover TEXT NOT NULL DEFAULT '',
     mature INTEGER NOT NULL DEFAULT 0, premium INTEGER NOT NULL DEFAULT 0, status TEXT NOT NULL DEFAULT 'draft',
     background TEXT NOT NULL DEFAULT '', rules TEXT NOT NULL DEFAULT '', milestones TEXT NOT NULL DEFAULT '[]',
     featured INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
   CREATE TABLE story_roles (
     id TEXT PRIMARY KEY, story_id TEXT NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
     label TEXT NOT NULL, player_role TEXT NOT NULL, ai_name TEXT NOT NULL, ai_personality TEXT NOT NULL,
     ai_image TEXT NOT NULL DEFAULT '', opening_scene TEXT NOT NULL, opening_line TEXT NOT NULL,
     opening_suggestions TEXT NOT NULL DEFAULT '[]', sort INTEGER NOT NULL DEFAULT 0);
   CREATE TABLE playthroughs (
     id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
     story_id TEXT NOT NULL REFERENCES stories(id), role_id TEXT NOT NULL REFERENCES story_roles(id),
     player_name TEXT NOT NULL, stage INTEGER NOT NULL DEFAULT 1, completed INTEGER NOT NULL DEFAULT 0,
     summary TEXT NOT NULL DEFAULT '', turn_count INTEGER NOT NULL DEFAULT 0,
     created_at TEXT NOT NULL, updated_at TEXT NOT NULL);
   CREATE INDEX playthroughs_user ON playthroughs(user_id, updated_at);
   CREATE TABLE turns (
     id INTEGER PRIMARY KEY AUTOINCREMENT, playthrough_id TEXT NOT NULL REFERENCES playthroughs(id) ON DELETE CASCADE,
     idx INTEGER NOT NULL, user_text TEXT, scene TEXT NOT NULL, speaker TEXT NOT NULL, dialogue TEXT NOT NULL,
     suggestions TEXT NOT NULL DEFAULT '[]', model TEXT NOT NULL DEFAULT 'opening', created_at TEXT NOT NULL);
   CREATE INDEX turns_pt ON turns(playthrough_id, idx);
   CREATE TABLE favorites (
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, story_id TEXT NOT NULL REFERENCES stories(id) ON DELETE CASCADE,
     created_at TEXT NOT NULL, PRIMARY KEY (user_id, story_id));
   CREATE TABLE reports (
     id TEXT PRIMARY KEY, user_id TEXT, story_id TEXT, playthrough_id TEXT, turn_id INTEGER,
     reason TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', content TEXT NOT NULL,
     status TEXT NOT NULL DEFAULT 'open', created_at TEXT NOT NULL, reviewed_at TEXT);
   CREATE TABLE credit_ledger (
     id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL, delta INTEGER NOT NULL, pool TEXT NOT NULL,
     reason TEXT NOT NULL, ref TEXT NOT NULL DEFAULT '', created_at TEXT NOT NULL);
   CREATE INDEX ledger_user ON credit_ledger(user_id, created_at);
   CREATE TABLE ai_calls (
     id INTEGER PRIMARY KEY AUTOINCREMENT, playthrough_id TEXT, purpose TEXT NOT NULL, model TEXT NOT NULL,
     ok INTEGER NOT NULL, fallback INTEGER NOT NULL DEFAULT 0, ms INTEGER NOT NULL, error TEXT NOT NULL DEFAULT '',
     created_at TEXT NOT NULL);
   CREATE INDEX ai_calls_day ON ai_calls(created_at);
   CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);`,
  // v2: how many messages each player sent Foli per UTC day (the messages themselves are not stored)
  `CREATE TABLE companion_usage (
     user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, day TEXT NOT NULL, count INTEGER NOT NULL DEFAULT 0,
     PRIMARY KEY (user_id, day));`,
  // v3: Living Companion (docs/COMPANION.md)
  `CREATE TABLE buddy_eggs (
     id TEXT PRIMARY KEY, name TEXT NOT NULL, species TEXT NOT NULL, tagline TEXT NOT NULL DEFAULT '', description TEXT NOT NULL DEFAULT '',
     colors TEXT NOT NULL DEFAULT '{}', traits TEXT NOT NULL DEFAULT '{}', ai TEXT NOT NULL, hatch_minutes INTEGER NOT NULL DEFAULT 180,
     enabled INTEGER NOT NULL DEFAULT 1, sort INTEGER NOT NULL DEFAULT 0);
   CREATE TABLE buddy_stages (
     stage INTEGER PRIMARY KEY, name TEXT NOT NULL, min_xp INTEGER NOT NULL, description TEXT NOT NULL DEFAULT '',
     max_chars INTEGER NOT NULL DEFAULT 200, memories INTEGER NOT NULL DEFAULT 3, recent INTEGER NOT NULL DEFAULT 8,
     ai TEXT NOT NULL DEFAULT '', story TEXT NOT NULL DEFAULT '[]');
   CREATE TABLE buddy_bond_levels (level INTEGER PRIMARY KEY, name TEXT NOT NULL, min_points INTEGER NOT NULL, text TEXT NOT NULL DEFAULT '');
   CREATE TABLE buddy_rewards (
     id TEXT PRIMARY KEY, label TEXT NOT NULL, xp INTEGER NOT NULL, bond INTEGER NOT NULL, daily INTEGER NOT NULL DEFAULT 0,
     cooldown INTEGER NOT NULL DEFAULT 0, capped INTEGER NOT NULL DEFAULT 1, enabled INTEGER NOT NULL DEFAULT 1);
   CREATE TABLE buddy_activities (
     id TEXT PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL, text TEXT NOT NULL, content TEXT NOT NULL DEFAULT '{}',
     trait TEXT NOT NULL DEFAULT '', min_stage INTEGER NOT NULL DEFAULT 2, enabled INTEGER NOT NULL DEFAULT 1);
   CREATE TABLE buddy_milestones (
     id TEXT PRIMARY KEY, title TEXT NOT NULL, text TEXT NOT NULL, counter TEXT NOT NULL, at INTEGER NOT NULL,
     xp INTEGER NOT NULL DEFAULT 0, bond INTEGER NOT NULL DEFAULT 0, enabled INTEGER NOT NULL DEFAULT 1);
   CREATE TABLE buddy_templates (id TEXT PRIMARY KEY, kind TEXT NOT NULL, text TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1);
   CREATE INDEX buddy_templates_kind ON buddy_templates(kind);

   CREATE TABLE companions (
     id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, egg_id TEXT NOT NULL REFERENCES buddy_eggs(id),
     status TEXT NOT NULL CHECK (status IN ('egg','active','reset')), name TEXT NOT NULL DEFAULT '', named INTEGER NOT NULL DEFAULT 0,
     stage INTEGER NOT NULL DEFAULT 1, growth_xp INTEGER NOT NULL DEFAULT 0, bond_points INTEGER NOT NULL DEFAULT 0, bond_level INTEGER NOT NULL DEFAULT 1,
     warm_touch INTEGER NOT NULL DEFAULT 0, warm_wish INTEGER NOT NULL DEFAULT 0, warm_story INTEGER NOT NULL DEFAULT 0,
     nest_at TEXT NOT NULL, touched_at TEXT, hatched_at TEXT, ended_at TEXT,
     tz TEXT NOT NULL DEFAULT 'UTC', tz_changed_at TEXT, messages_sent INTEGER NOT NULL DEFAULT 0,
     summary TEXT NOT NULL DEFAULT '', summary_upto INTEGER NOT NULL DEFAULT 0, cosmetics TEXT NOT NULL DEFAULT '{}',
     created_at TEXT NOT NULL, last_seen_at TEXT NOT NULL, back_until TEXT);
   CREATE UNIQUE INDEX companions_one_active ON companions(user_id) WHERE status != 'reset';
   CREATE INDEX companions_created ON companions(created_at);
   CREATE TABLE buddy_traits (
     companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE, trait TEXT NOT NULL, value INTEGER NOT NULL,
     day TEXT NOT NULL DEFAULT '', today INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (companion_id, trait));
   CREATE TABLE buddy_xp (
     id INTEGER PRIMARY KEY AUTOINCREMENT, companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE, kind TEXT NOT NULL,
     ref TEXT, xp INTEGER NOT NULL, bond INTEGER NOT NULL, capped INTEGER NOT NULL DEFAULT 1, day TEXT NOT NULL, created_at TEXT NOT NULL);
   CREATE UNIQUE INDEX buddy_xp_once ON buddy_xp(companion_id, kind, ref);
   CREATE INDEX buddy_xp_day ON buddy_xp(companion_id, day);
   CREATE TABLE buddy_memories (
     id TEXT PRIMARY KEY, companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE, kind TEXT NOT NULL, ref TEXT,
     title TEXT NOT NULL, text TEXT NOT NULL, importance INTEGER NOT NULL DEFAULT 2, story_id TEXT, stage INTEGER NOT NULL DEFAULT 1,
     favorite INTEGER NOT NULL DEFAULT 0, recalled INTEGER NOT NULL DEFAULT 0, recalled_at TEXT, created_at TEXT NOT NULL);
   CREATE UNIQUE INDEX buddy_memories_once ON buddy_memories(companion_id, kind, ref);
   CREATE INDEX buddy_memories_time ON buddy_memories(companion_id, created_at);
   CREATE TABLE buddy_evolutions (
     id TEXT PRIMARY KEY, companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE, from_stage INTEGER NOT NULL,
     to_stage INTEGER NOT NULL, created_at TEXT NOT NULL, UNIQUE (companion_id, to_stage));
   CREATE TABLE buddy_messages (
     id INTEGER PRIMARY KEY AUTOINCREMENT, companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE,
     sender TEXT NOT NULL CHECK (sender IN ('me','buddy')), text TEXT NOT NULL, mood TEXT NOT NULL DEFAULT '', created_at TEXT NOT NULL);
   CREATE INDEX buddy_messages_time ON buddy_messages(companion_id, id);
   CREATE TABLE buddy_daily (
     companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE, day TEXT NOT NULL, activity_id TEXT NOT NULL, kind TEXT NOT NULL,
     content TEXT NOT NULL DEFAULT '{}', opened_at TEXT, done_at TEXT, PRIMARY KEY (companion_id, day, activity_id));
   CREATE TABLE buddy_visits (
     companion_id TEXT NOT NULL REFERENCES companions(id) ON DELETE CASCADE, day TEXT NOT NULL, PRIMARY KEY (companion_id, day));
   CREATE TABLE events (
     id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT REFERENCES users(id) ON DELETE SET NULL, name TEXT NOT NULL,
     props TEXT NOT NULL DEFAULT '{}', day TEXT NOT NULL, created_at TEXT NOT NULL);
   CREATE INDEX events_name_day ON events(name, day);
   CREATE INDEX events_user ON events(user_id, name);`,
  // v4: the day-by-day chart on the panel's Overview. The second shelf of stories arrives with this version too (CONTENT).
  `CREATE INDEX IF NOT EXISTS turns_day ON turns(created_at);`,
];

/** Stories that arrive together with a database version. Only once: a story the admin deletes later stays deleted. */
const CONTENT = { 0: SEED_STORIES, 3: MORE_STORIES };

export function openDb(dataDir, { seed = true } = {}) {
  fs.mkdirSync(dataDir, { recursive: true });
  const db = new DatabaseSync(path.join(dataDir, "kindred.db"));
  db.exec("PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 3000;");
  const version = db.prepare("PRAGMA user_version").get().user_version;
  for (let v = version; v < MIGRATIONS.length; v++) {
    db.exec("BEGIN");
    try {
      db.exec(MIGRATIONS[v]);
      if (seed && CONTENT[v]) addStories(db, CONTENT[v]);
      db.exec(`PRAGMA user_version = ${v + 1}`);
      db.exec("COMMIT");
    } catch (e) {
      db.exec("ROLLBACK");
      throw e;
    }
  }
  if (seed) seedBuddy(db);
  return db;
}

export function now() {
  return new Date().toISOString();
}

export function tx(db, fn) {
  db.exec("BEGIN IMMEDIATE");
  try {
    const out = fn();
    db.exec("COMMIT");
    return out;
  } catch (e) {
    db.exec("ROLLBACK");
    throw e;
  }
}

/** Puts the starting Living Companion content in place once. After that the admin panel owns it. */
function seedBuddy(db) {
  if (db.prepare("SELECT COUNT(*) n FROM buddy_eggs").get().n > 0) return;
  tx(db, () => {
    const put = (sql, rows) => { const s = db.prepare(sql); for (const r of rows) s.run(...r); };
    put("INSERT INTO buddy_eggs (id, name, species, tagline, description, colors, traits, ai, sort) VALUES (?,?,?,?,?,?,?,?,?)",
      EGGS.map((e, i) => [e.id, e.name, e.species, e.tagline, e.description, JSON.stringify(e.colors), JSON.stringify(e.traits), e.ai, i]));
    put("INSERT INTO buddy_stages (stage, name, min_xp, description, max_chars, memories, recent, ai, story) VALUES (?,?,?,?,?,?,?,?,?)",
      STAGES.map((s) => [s.stage, s.name, s.minXp, s.description, s.maxChars, s.memories, s.recent, s.ai, JSON.stringify(s.story)]));
    put("INSERT INTO buddy_bond_levels (level, name, min_points, text) VALUES (?,?,?,?)", BOND_LEVELS.map((l) => [l.level, l.name, l.minPoints, l.text]));
    put("INSERT INTO buddy_rewards (id, label, xp, bond, daily, cooldown, capped) VALUES (?,?,?,?,?,?,?)", REWARDS.map((r) => [r.id, r.label, r.xp, r.bond, r.daily, r.cooldown, r.capped]));
    put("INSERT INTO buddy_activities (id, kind, title, text, content, trait, min_stage) VALUES (?,?,?,?,?,?,?)",
      ACTIVITIES.map((a) => [a.id, a.kind, a.title, a.text, JSON.stringify(a.content), a.trait ?? "", a.minStage]));
    put("INSERT INTO buddy_milestones (id, title, text, counter, at, xp, bond) VALUES (?,?,?,?,?,?,?)", MILESTONES.map((m) => [m.id, m.title, m.text, m.counter, m.at, m.xp, m.bond]));
    put("INSERT INTO buddy_templates (id, kind, text) VALUES (?,?,?)", TEMPLATES.map((x) => [x.id, x.kind, x.text]));
  });
}

/** Adds stories and any starting category they need. What is already there, or was edited in the panel, stays as it is. */
function addStories(db, stories) {
  const t = now();
  const cat = db.prepare("INSERT OR IGNORE INTO categories (id, name, sort) VALUES (?, ?, ?)");
  SEED_CATEGORIES.forEach((c, i) => { if (stories === SEED_STORIES || stories.some((s) => s.category === c.id)) cat.run(c.id, c.name, i); });
  const story = db.prepare(`INSERT OR IGNORE INTO stories (id, title, tagline, intro, category_id, cover, mature, premium, status,
    background, rules, milestones, featured, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)`);
  const role = db.prepare(`INSERT INTO story_roles (id, story_id, label, player_role, ai_name, ai_personality, ai_image,
    opening_scene, opening_line, opening_suggestions, sort) VALUES (?,?,?,?,?,?,?,?,?,?,?)`);
  for (const s of stories) {
    const added = story.run(s.id, s.title, s.tagline, s.intro, s.category, s.cover, s.mature ? 1 : 0, s.premium ? 1 : 0, "published",
      s.background, s.rules, JSON.stringify(s.milestones), s.featured ? 1 : 0, t, t).changes;
    if (!added) continue;
    s.roles.forEach((r, i) =>
      role.run(`${s.id}-${r.key}`, s.id, r.label, r.playerRole, r.aiName, r.aiPersonality, r.aiImage,
        r.openingScene, r.openingLine, JSON.stringify(r.suggestions), i));
  }
}

/** Settings merged over defaults. */
export function getSettings(db) {
  const out = { ...DEFAULT_SETTINGS };
  for (const row of db.prepare("SELECT key, value FROM settings").all()) {
    try { out[row.key] = JSON.parse(row.value); } catch {}
  }
  return out;
}

export function putSettings(db, patch) {
  const stmt = db.prepare("INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value");
  tx(db, () => {
    for (const [k, v] of Object.entries(patch)) stmt.run(k, JSON.stringify(v));
  });
  return getSettings(db);
}
