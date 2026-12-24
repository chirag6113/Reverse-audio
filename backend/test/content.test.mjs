// The stories Kindred ships with, and how they reach a database that already exists.
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { test } from "node:test";
import { DatabaseSync } from "node:sqlite";
import { openDb } from "../lib/db.mjs";
import { SEED_CATEGORIES, SEED_STORIES } from "../lib/seed.mjs";
import { MORE_STORIES } from "../lib/stories.mjs";
import { start } from "./helpers.mjs";

const ALL = [...SEED_STORIES, ...MORE_STORIES];

test("every shipped story passes the panel's own checks and has its pictures", async (t) => {
  const s = await start(t);
  const cookie = await s.adminCookie();
  const { stories } = (await s.call("/admin/api/stories", { cookie })).data;
  assert.equal(stories.length, ALL.length);
  for (const story of stories) {
    const saved = await s.call(`/admin/api/stories/${story.id}`, { method: "PUT", cookie, body: story });
    assert.equal(saved.status, 200, `${story.id}: ${saved.data.error}`);
    assert.deepEqual({ ...saved.data.story, updatedAt: "" }, { ...story, updatedAt: "" }, `${story.id} is stored as written`);
    for (const picture of [story.cover, ...story.roles.map((r) => r.aiImage)]) assert.ok(fs.existsSync(path.join(import.meta.dirname, "..", "public", picture.replace("/media/", ""))), `${story.id}: ${picture}`);
    assert.ok(story.roles.every((r) => r.openingSuggestions.length === 3), `${story.id}: three ways to answer`);
  }
  assert.equal(new Set(stories.map((x) => x.title)).size, ALL.length, "no title twice");
  assert.deepEqual(SEED_CATEGORIES.filter((c) => !ALL.some((x) => x.category === c.id)), [], "no empty genre");
});

test("an older database gets the new stories once and keeps what the admin changed", (t) => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kindred-content-"));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  openDb(dir).close();

  // Turn it back into a version 3 database: without the second shelf, with an edited story and a genre the admin removed.
  const old = new DatabaseSync(path.join(dir, "kindred.db"));
  old.exec("PRAGMA foreign_keys = ON");
  for (const s of MORE_STORIES) old.prepare("DELETE FROM stories WHERE id = ?").run(s.id);
  old.exec("UPDATE stories SET title = 'Edited' WHERE id = 'hello-nova'; DELETE FROM categories WHERE id = 'mature-romance'; UPDATE categories SET name = 'Whodunit' WHERE id = 'mystery'; DROP INDEX turns_day; PRAGMA user_version = 3");
  assert.equal(old.prepare("SELECT COUNT(*) n FROM stories").get().n, SEED_STORIES.length);
  old.close();

  let db = openDb(dir);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM stories").get().n, ALL.length);
  assert.equal(db.prepare("SELECT COUNT(*) n FROM story_roles").get().n, ALL.reduce((n, s) => n + s.roles.length, 0));
  assert.equal(db.prepare("SELECT title FROM stories WHERE id = 'hello-nova'").get().title, "Edited");
  assert.equal(db.prepare("SELECT name FROM categories WHERE id = 'mystery'").get().name, "Whodunit");
  assert.equal(db.prepare("PRAGMA foreign_key_check").all().length, 0);
  db.prepare("DELETE FROM stories WHERE id = 'encore'").run();
  db.close();

  db = openDb(dir); // the next start
  assert.equal(db.prepare("SELECT COUNT(*) n FROM stories WHERE id = 'encore'").get().n, 0, "a deleted story stays deleted");
  db.close();
});
