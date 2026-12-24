// Admin side of Living Companion: everything about eggs, growth and wording can be changed here, and
// the numbers show whether players enjoy it. One description of each table drives both the checks below
// and the forms in the panel, so the two can't drift apart.

import { randomBytes } from "node:crypto";
import { HttpError } from "../errors.mjs";
import { tx } from "../db.mjs";
import { TRAITS } from "./content.mjs";
import { COUNTERS } from "./rules.mjs";

const parse = (s, d) => { try { return JSON.parse(s); } catch { return d; } };
const bad = (message) => new HttpError(400, "invalid", message);
const traitOptions = TRAITS.map((t) => ({ value: t.id, label: t.name }));

const text = (id, label, max, extra = {}) => ({ id, label, type: "text", max, required: true, ...extra });
const area = (id, label, max, extra = {}) => ({ id, label, type: "area", max, required: true, ...extra });
const int = (id, label, min, max, extra = {}) => ({ id, label, type: "int", min, max, ...extra });
const on = (label = "In use") => ({ id: "enabled", label, type: "bool" });

const MILESTONE_COUNTERS = {
  stories_finished: "Stories finished", chapters: "Chapters reached", messages: "Messages sent to the buddy", days: "Different days together",
  memories: "Memories in the journal", dailies: "Small daily moments done", stage: "Age reached (3 to 5)", bond: "Bond level reached",
};
const TEMPLATE_KINDS = {
  egg_ready: "Reminder: the egg is ready", hello: "Reminder: a friendly hello", home_morning: "Home, morning", home_day: "Home, daytime",
  home_evening: "Home, evening", home_back: "Home, after some days away", home_story: "Home, about a story", home_memory: "Home, about a memory",
  aside: "In a story: a new chapter", aside_end: "In a story: the ending", aside_egg: "In a story: the egg notices",
};
const PLACEHOLDERS = "You can use {name}, {buddy}, {trait}, {memory}, {story} and {character}.";

/** `fields[].id` is a column, or "column.key" for a value inside a JSON column. */
export const SECTIONS = {
  eggs: {
    table: "buddy_eggs", key: "id", order: "sort", title: "Eggs", name: "name", columns: ["name", "species", "tagline", "colors.main", "hatch_minutes", "enabled"],
    intro: "The six eggs and the creature inside each. Turning an egg off hides it from new players; buddies that already hatched stay.",
    fields: [
      text("name", "Egg name", 30), text("species", "Creature", 30), text("tagline", "One line", 80), int("hatch_minutes", "Hatches by itself after … minutes", 1, 10080, { hint: "With the app closed. Playing makes it faster." }),
      area("description", "Description players read", 300),
      area("ai", "AI personality (never shown to players)", 1500, { hint: "Who the creature is. Safety rules are always added and can't be removed here." }),
      { id: "colors.main", label: "Main colour", type: "color" }, { id: "colors.deep", label: "Background colour", type: "color" }, { id: "colors.glow", label: "Glow colour", type: "color" },
      ...TRAITS.map((t) => int(`traits.${t.id}`, `Starts out ${t.name.toLowerCase()}`, 0, 60, { group: "Starting personality" })),
      on("Players can choose this egg"),
    ],
  },
  stages: {
    table: "buddy_stages", key: "stage", order: "stage", title: "Ages", name: "name", columns: ["name", "min_xp", "max_chars", "memories", "recent"],
    intro: "How much growth each age needs and how the buddy talks at that age. Growth never makes a buddy younger, even if you raise a number.",
    fields: [
      text("name", "Name of this age", 30), int("min_xp", "Growth needed", 0, 1_000_000), area("description", "Short description", 200),
      int("max_chars", "Longest reply (characters)", 0, 800), int("memories", "Memories it can use at once", 0, 20), int("recent", "Recent messages it sees", 0, 40),
      area("ai", "How it talks at this age (never shown to players)", 1200, { required: false }),
      { id: "story", label: "Growing-up story", type: "lines", max: 160, minItems: 0, maxItems: 5, hint: "Lines shown one after another in the evolution scene." },
    ],
  },
  bond: {
    table: "buddy_bond_levels", key: "level", order: "level", title: "Bond", name: "name", columns: ["name", "min_points", "text"],
    intro: "Bond only ever goes up. There is no way to lose it.",
    fields: [text("name", "Name of this level", 40), int("min_points", "Bond needed", 0, 1_000_000), area("text", "What it means", 200, { required: false, hint: "Shown when a player reaches it." })],
  },
  rewards: {
    table: "buddy_rewards", key: "id", order: "rowid", title: "Rewards", name: "label", columns: ["label", "xp", "bond", "daily", "cooldown", "capped", "enabled"],
    intro: "What growth and bond are given for. Changes count from now on; nothing already earned is changed.",
    fields: [
      text("label", "Shown to players as", 40), int("xp", "Growth", 0, 500), int("bond", "Bond", 0, 100),
      int("daily", "Times per day", 0, 500, { hint: "0 means no limit of its own." }), int("cooldown", "Seconds between two", 0, 86400),
      { id: "capped", label: "Counts towards the daily growth limit", type: "bool" }, on(),
    ],
  },
  activities: {
    table: "buddy_activities", key: "id", order: "kind, id", title: "Daily moments", name: "title", columns: ["kind", "title", "text", "min_stage", "enabled"], add: ["question", "story"], removable: true,
    intro: "Each player gets one question, one small game and a tiny story or a memory per day. Nothing is lost when they skip a day.",
    fields: [
      { id: "kind", label: "Kind", type: "select", options: [{ value: "question", label: "Question" }, { value: "story", label: "Tiny story" }, { value: "game", label: "Game" }, { value: "memory", label: "Memory" }], fixed: true },
      text("title", "Title", 40), area("text", "Text", 200, { hint: "A question: what the buddy asks. A tiny story: what the AI should write about." }),
      int("min_stage", "From age", 2, 5), on(),
      { id: "content.options", label: "Answers", type: "rows", when: "question", minItems: 2, maxItems: 4, columns: [text("label", "Answer", 40), { id: "trait", label: "Shows this side", type: "select", options: traitOptions }] },
      area("content.opening", "Backup opening", 260, { when: "story", hint: "Used when the AI can't answer." }), text("content.question", "Backup question", 100, { when: "story" }),
      { id: "content.options", label: "Backup choices", type: "rows", when: "story", minItems: 2, maxItems: 3, tuple: ["label", "trait", "ending"], columns: [text("label", "Choice", 40), { id: "trait", label: "Shows this side", type: "select", options: traitOptions }, text("ending", "Ending", 300)] },
    ],
  },
  milestones: {
    table: "buddy_milestones", key: "id", order: "counter, at", title: "Milestones", name: "title", columns: ["title", "counter", "at", "xp", "bond", "enabled"], add: true, removable: true,
    intro: "Quiet celebrations. Each one is kept in the player's journal.",
    fields: [
      text("title", "Title", 50), area("text", "What the journal says", 240, { hint: "You can use {buddy}." }),
      { id: "counter", label: "When", type: "select", options: COUNTERS.map((k) => ({ value: k, label: MILESTONE_COUNTERS[k] ?? k })) }, int("at", "Reaches", 1, 100_000),
      int("xp", "Growth", 0, 500), int("bond", "Bond", 0, 100), on(),
    ],
  },
  lines: {
    table: "buddy_templates", key: "id", order: "kind, id", title: "Small lines", name: "text", columns: ["kind", "text", "enabled"], add: true, removable: true,
    intro: `Short things the buddy says without the AI, and reminder texts. Lines that make players feel guilty are refused. ${PLACEHOLDERS}`,
    fields: [
      { id: "kind", label: "Where", type: "select", options: Object.entries(TEMPLATE_KINDS).map(([value, label]) => ({ value, label })) },
      area("text", "Text", 160), on(),
    ],
  },
};

// ---------- reading and checking ----------

const applies = (f, item) => !f.when || f.when === item.kind;
const get = (item, id) => id.split(".").reduce((o, k) => o?.[k], item);
function put(item, id, value) {
  const keys = id.split("."), last = keys.pop();
  let o = item;
  for (const k of keys) o = o[k] ??= {};
  o[last] = value;
}

function toItem(section, row) {
  const item = { key: row[section.key] };
  for (const f of section.fields.filter((x) => applies(x, row))) {
    const [col, ...rest] = f.id.split(".");
    let v = rest.length || ["lines"].includes(f.type) ? parse(row[col], {}) : row[col];
    for (const k of rest) v = v?.[k];
    if (f.type === "bool") v = Boolean(v);
    if (f.type === "rows") v = (v ?? []).map((r) => (f.tuple ? Object.fromEntries(f.tuple.map((k, i) => [k, r[i] ?? ""])) : r));
    put(item, f.id, v ?? (f.type === "lines" ? [] : ""));
  }
  return item;
}

function clean(f, v, label = f.label) {
  if (f.type === "bool") return v ? 1 : 0;
  if (f.type === "int") {
    const n = Number(v);
    if (v === "" || v === null || !Number.isInteger(n) || n < f.min || n > f.max) throw bad(`${label} must be a whole number from ${f.min} to ${f.max}.`);
    return n;
  }
  if (f.type === "color") {
    if (!/^#[0-9a-f]{6}$/i.test(String(v))) throw bad(`${label} must be a colour like #F58CA0.`);
    return String(v).toUpperCase();
  }
  if (f.type === "select") {
    if (!f.options.some((o) => o.value === v)) throw bad(`Choose a value for “${label}”.`);
    return v;
  }
  if (f.type === "lines" || f.type === "rows") {
    const list = (Array.isArray(v) ? v : []).filter((x) => (f.type === "lines" ? String(x ?? "").trim() : Object.values(x ?? {}).some((y) => String(y ?? "").trim())));
    if (list.length < f.minItems || list.length > f.maxItems) throw bad(`${label}: add ${f.minItems} to ${f.maxItems}.`);
    if (f.type === "lines") return list.map((x, i) => clean({ type: "text", max: f.max, required: true }, x, `${label}, line ${i + 1}`));
    const rows = list.map((r, i) => Object.fromEntries(f.columns.map((c) => [c.id, clean(c, r[c.id], `${label} ${i + 1}: ${c.label}`)])));
    if (new Set(rows.map((r) => r.label.toLowerCase())).size !== rows.length) throw bad(`${label}: two of them are the same.`);
    return f.tuple ? rows.map((r) => f.tuple.map((k) => r[k])) : rows;
  }
  const s = String(v ?? "").trim();
  if (f.required && !s) throw bad(`${label} is empty.`);
  if (s.length > f.max) throw bad(`${label} can be up to ${f.max} characters.`);
  return s;
}

/** Turns a form into columns. JSON columns keep keys the form doesn't know about, such as an egg's particle shape. */
function toColumns(section, body, row) {
  const cols = {}, kind = row?.kind ?? body.kind;
  for (const f of section.fields.filter((x) => applies(x, { kind }))) {
    if (f.fixed && row) continue;
    const value = clean(f, get(body, f.id));
    const [col, ...rest] = f.id.split(".");
    if (!rest.length) { cols[col] = f.type === "lines" ? JSON.stringify(value) : value; continue; }
    const json = parse(cols[col] ?? row?.[col], {});
    put(json, rest.join("."), value);
    cols[col] = JSON.stringify(json);
  }
  return cols;
}

/** Rules that look at more than one row. They run inside the same transaction as the change. */
function checkTogether(db, id) {
  const rising = (table, order, col, what) => {
    const v = db.prepare(`SELECT ${col} n FROM ${table} ORDER BY ${order}`).all().map((r) => r.n);
    if (v[0] !== 0) throw bad(`The first ${what} must need 0.`);
    // The newborn starts at 0 too, because hatching isn't about growth.
    const free = table === "buddy_stages" ? 1 : 0;
    if (v[free] !== 0) throw bad("The newborn must need 0.");
    if (v.some((n, i) => i > free && n <= v[i - 1])) throw bad(`Every ${what} must need more than the one before it.`);
  };
  if (id === "stages") rising("buddy_stages", "stage", "min_xp", "age");
  if (id === "bond") rising("buddy_bond_levels", "level", "min_points", "level");
  if (id === "eggs" && !db.prepare("SELECT 1 FROM buddy_eggs WHERE enabled = 1").get()) throw bad("At least one egg has to stay available.");
  if (id === "activities") for (const kind of ["question", "story", "game", "memory"]) if (!db.prepare("SELECT 1 FROM buddy_activities WHERE kind = ? AND enabled = 1 AND min_stage = 2").get(kind)) throw bad(`Keep at least one ${kind} that newborns can do.`);
}

export function buddyAdminRoutes(db, { isUnkind }) {
  const sectionOf = (id) => { const s = Object.hasOwn(SECTIONS, id) ? SECTIONS[id] : null; if (!s) throw new HttpError(404, "not_found", "no such section"); return s; };
  const rowOf = (s, key) => { const r = db.prepare(`SELECT * FROM ${s.table} WHERE ${s.key} = ?`).get(key ?? ""); if (!r) throw new HttpError(404, "not_found", "That entry doesn't exist any more."); return r; };
  const guardWords = (id, cols) => { if (["lines", "milestones"].includes(id) && isUnkind(cols.text)) throw bad("That line could make a player feel guilty or pressured. Please put it more kindly."); };

  return {
    "GET /admin/api/buddy/stats": () => stats(db),
    "GET /admin/api/buddy/:id": (_b, id) => {
      const s = sectionOf(id);
      return {
        id, title: s.title, intro: s.intro, name: s.name, columns: s.columns, fields: s.fields, add: s.add ?? false, removable: Boolean(s.removable),
        sections: Object.entries(SECTIONS).map(([key, x]) => ({ id: key, title: x.title })),
        items: db.prepare(`SELECT * FROM ${s.table} ORDER BY ${s.order}`).all().map((r) => toItem(s, r)),
      };
    },
    "PUT /admin/api/buddy/:id": (b, id) => {
      const s = sectionOf(id);
      return tx(db, () => {
        const row = rowOf(s, b.key), cols = toColumns(s, b, row);
        guardWords(id, cols);
        const names = Object.keys(cols);
        db.prepare(`UPDATE ${s.table} SET ${names.map((c) => `${c} = ?`).join(", ")} WHERE ${s.key} = ?`).run(...names.map((c) => cols[c]), b.key);
        checkTogether(db, id);
        return { item: toItem(s, rowOf(s, b.key)) };
      });
    },
    "POST /admin/api/buddy/:id": (b, id) => {
      const s = sectionOf(id);
      if (!s.add) throw new HttpError(405, "not_allowed", "Entries can't be added here.");
      if (Array.isArray(s.add) && !s.add.includes(b.kind)) throw bad("New games and memory moments need an app update. Add a question or a tiny story.");
      return tx(db, () => {
        if (db.prepare(`SELECT COUNT(*) n FROM ${s.table}`).get().n >= 300) throw bad("There are already 300 entries here.");
        const cols = { [s.key]: `a-${randomBytes(5).toString("hex")}`, ...toColumns(s, b, null) };
        guardWords(id, cols);
        const names = Object.keys(cols);
        db.prepare(`INSERT INTO ${s.table} (${names.join(", ")}) VALUES (${names.map(() => "?").join(", ")})`).run(...names.map((c) => cols[c]));
        return [201, { item: toItem(s, rowOf(s, cols[s.key])) }];
      });
    },
    "POST /admin/api/buddy-remove/:id": (b, id) => {
      const s = sectionOf(id);
      if (!s.removable) throw new HttpError(405, "not_allowed", "Entries can't be removed here. Turn it off instead.");
      return tx(db, () => {
        rowOf(s, b.key);
        db.prepare(`DELETE FROM ${s.table} WHERE ${s.key} = ?`).run(b.key);
        checkTogether(db, id);
        return { ok: true };
      });
    },
  };
}

// ---------- numbers ----------

function stats(db) {
  const all = (sql, ...p) => db.prepare(sql).all(...p), one = (sql, ...p) => Object.values(db.prepare(sql).get(...p))[0] ?? 0;
  const people = (...names) => one(`SELECT COUNT(DISTINCT user_id) FROM events WHERE name IN (${names.map(() => "?")})`, ...names);
  const firstVisit = "(SELECT companion_id id, MIN(day) d0 FROM buddy_visits GROUP BY companion_id)";
  /** Of the buddies old enough to know: how many were visited again N or more days after the first visit. */
  const kept = (days) => {
    const old = one(`SELECT COUNT(*) FROM ${firstVisit} WHERE julianday('now') - julianday(d0) >= ?`, days);
    const back = one(`SELECT COUNT(DISTINCT v.companion_id) FROM buddy_visits v JOIN ${firstVisit} f ON f.id = v.companion_id
      WHERE julianday('now') - julianday(f.d0) >= ? AND julianday(v.day) - julianday(f.d0) >= ?`, days, days);
    return { days, eligible: old, returned: back };
  };
  const hatched = one("SELECT COUNT(*) FROM companions WHERE hatched_at IS NOT NULL");
  const story = (having) => {
    const r = db.prepare(`SELECT COUNT(*) starts, COALESCE(SUM(completed),0) done FROM playthroughs p WHERE turn_count > 0 AND ${having ? "" : "NOT"} EXISTS (SELECT 1 FROM companions c WHERE c.user_id = p.user_id AND c.hatched_at IS NOT NULL)`).get();
    return { starts: r.starts, finished: r.done };
  };
  return {
    funnel: [
      { label: "Looked at the eggs", people: people("eggs_viewed", "egg_selected") /* who chose one has seen them, also when the first note got lost */ }, { label: "Chose an egg", people: people("egg_selected") },
      { label: "Hatched it", people: people("hatch_completed") }, { label: "Talked or played with it", people: people("first_interaction") },
      ...[3, 4, 5].map((stage) => ({ label: `Reached “${one("SELECT name FROM buddy_stages WHERE stage = ?", stage)}”`, people: one("SELECT COUNT(DISTINCT c.user_id) FROM buddy_evolutions e JOIN companions c ON c.id = e.companion_id WHERE e.to_stage = ?", stage) })),
    ],
    buddies: { eggs: one("SELECT COUNT(*) FROM companions WHERE status = 'egg'"), active: one("SELECT COUNT(*) FROM companions WHERE status = 'active'"), hatched, goodbyes: one("SELECT COUNT(*) FROM events WHERE name = 'buddy_reset'"), eggsReturned: one("SELECT COUNT(*) FROM events WHERE name = 'egg_returned'") },
    byEgg: all(`SELECT e.id, e.name, e.species, COUNT(c.id) chosen, COUNT(c.hatched_at) hatched, COALESCE(ROUND(AVG(CASE WHEN c.status = 'active' THEN c.stage END), 1), 0) stage
      FROM buddy_eggs e LEFT JOIN companions c ON c.egg_id = e.id GROUP BY e.id ORDER BY e.sort`),
    retention: [1, 7, 30].map(kept),
    messagesPerBuddy: hatched ? Math.round((one("SELECT SUM(messages_sent) FROM companions") / hatched) * 10) / 10 : 0,
    returnedAfterBreak: people("buddy_returned"),
    dailies: all("SELECT json_extract(props, '$.kind') kind, COUNT(*) n FROM events WHERE name = 'daily_completed' GROUP BY 1 ORDER BY 2 DESC"),
    stories: { withBuddy: story(true), withoutBuddy: story(false) },
  };
}
