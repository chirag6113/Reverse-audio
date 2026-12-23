// Database for the Kindred story backend: SQLite via Node's built-in node:sqlite
// (no installs). Schema is versioned with PRAGMA user_version so later changes
// migrate existing data instead of resetting it.

import { DatabaseSync } from "node:sqlite";
import fs from "node:fs";
import path from "node:path";
import { SEED_CATEGORIES, SEED_STORIES } from "./seed.mjs";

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
];

export function openDb(dataDir, { seed = true } = {}) {
  fs.mkdirSync(dataDir, { recursive: true });
  const db = new DatabaseSync(path.join(dataDir, "kindred.db"));
  db.exec("PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 3000;");
  const version = db.prepare("PRAGMA user_version").get().user_version;
  for (let v = version; v < MIGRATIONS.length; v++) {
    db.exec("BEGIN");
    try {
      db.exec(MIGRATIONS[v]);
      db.exec(`PRAGMA user_version = ${v + 1}`);
      db.exec("COMMIT");
    } catch (e) {
      db.exec("ROLLBACK");
      throw e;
    }
  }
  if (seed && version === 0) seedContent(db);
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

function seedContent(db) {
  const t = now();
  tx(db, () => {
    const cat = db.prepare("INSERT INTO categories (id, name, sort) VALUES (?, ?, ?)");
    SEED_CATEGORIES.forEach((c, i) => cat.run(c.id, c.name, i));
    const story = db.prepare(`INSERT INTO stories (id, title, tagline, intro, category_id, cover, mature, premium, status,
      background, rules, milestones, featured, created_at, updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)`);
    const role = db.prepare(`INSERT INTO story_roles (id, story_id, label, player_role, ai_name, ai_personality, ai_image,
      opening_scene, opening_line, opening_suggestions, sort) VALUES (?,?,?,?,?,?,?,?,?,?,?)`);
    for (const s of SEED_STORIES) {
      story.run(s.id, s.title, s.tagline, s.intro, s.category, s.cover, s.mature ? 1 : 0, s.premium ? 1 : 0, "published",
        s.background, s.rules, JSON.stringify(s.milestones), s.featured ? 1 : 0, t, t);
      s.roles.forEach((r, i) =>
        role.run(`${s.id}-${r.key}`, s.id, r.label, r.playerRole, r.aiName, r.aiPersonality, r.aiImage,
          r.openingScene, r.openingLine, JSON.stringify(r.suggestions), i));
    }
  });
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
