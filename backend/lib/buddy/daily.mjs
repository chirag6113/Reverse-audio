// Small things to do together each day. All optional, no streaks. The set is chosen once per local day;
// stories and reactions are written by the AI in the buddy's own voice, with the admin's text as a backup.

import { createHash } from "node:crypto";
import { now, tx } from "../db.mjs";
import { AiError, EXPLICIT, askJson } from "../ai.mjs";
import { track } from "../events.mjs";
import { TRAIT_IDS } from "./content.mjs";
import { BuddyError, award, checkMilestones, eggOf, fill, localDay, nextLocalDay, nudge, remember, traitsOf } from "./rules.mjs";
import { GUILT, ROMANCE, buddyContext, fitLength, speak } from "./talk.mjs";

const parse = (s, d) => { try { return JSON.parse(s); } catch { return d; } };
const clip = (s, n) => String(s ?? "").replace(/\s+/g, " ").trim().slice(0, n);
const MIN_GAME_MS = 6_000;

const roll = (...parts) => createHash("sha256").update(parts.join("|")).digest().readUInt32BE(0);

const oldMemory = (db, c) => db.prepare("SELECT * FROM buddy_memories WHERE companion_id = ? AND created_at < ? ORDER BY recalled, importance DESC, RANDOM() LIMIT 1").get(c.id, new Date(Date.now() - 20 * 36e5).toISOString());
const memoryOf = (db, c, own) => own.memoryId ? db.prepare("SELECT id, title, text, kind, created_at FROM buddy_memories WHERE id = ? AND companion_id = ?").get(own.memoryId, c.id) : null;

/** Today's set: a question, a game, and either a small story or a memory. Chosen once, the same on every phone. */
export function today(db, c, user) {
  const day = localDay(c.tz);
  const load = () => db.prepare("SELECT d.*, a.title, a.text, a.trait FROM buddy_daily d LEFT JOIN buddy_activities a ON a.id = d.activity_id WHERE d.companion_id = ? AND d.day = ? ORDER BY d.rowid").all(c.id, day);
  let rows = load();
  if (!rows.length) {
    tx(db, () => {
      const recent = new Set(db.prepare("SELECT activity_id FROM buddy_daily WHERE companion_id = ? ORDER BY day DESC LIMIT 18").all(c.id).map((r) => r.activity_id));
      const pick = (kind) => {
        const all = db.prepare("SELECT * FROM buddy_activities WHERE kind = ? AND enabled = 1 AND min_stage <= ? ORDER BY id").all(kind, c.stage);
        const fresh = all.filter((a) => !recent.has(a.id));
        const from = fresh.length ? fresh : all;
        return from.length ? from[roll(c.id, day, kind) % from.length] : null;
      };
      const old = oldMemory(db, c);
      const useMemory = old && roll(c.id, day, "which") % 3 === 0;
      const add = db.prepare("INSERT OR IGNORE INTO buddy_daily (companion_id, day, activity_id, kind, content) VALUES (?,?,?,?,?)");
      for (const a of [pick("question"), useMemory ? pick("memory") : pick("story"), pick("game")]) {
        if (a) add.run(c.id, day, a.id, a.kind, JSON.stringify(a.kind === "memory" ? { memoryId: old.id } : {}));
      }
    });
    rows = load();
  }
  // The player may have deleted the very memory chosen for today: then the buddy thinks of another one, or of none.
  for (const r of rows) {
    if (r.kind !== "memory" || r.done_at || memoryOf(db, c, parse(r.content, {}))) continue;
    const other = oldMemory(db, c);
    if (other) { r.content = JSON.stringify({ memoryId: other.id }); save(db, r, { memoryId: other.id }); } else r.title = null;
  }
  return { day, resetsAt: nextLocalDay(c.tz), items: rows.filter((r) => r.title !== null).map((r) => itemDto(db, c, user, r)) };
}

function itemDto(db, c, user, r) {
  const a = db.prepare("SELECT * FROM buddy_activities WHERE id = ?").get(r.activity_id);
  const base = parse(a.content, {}), own = parse(r.content, {});
  const memory = memoryOf(db, c, own);
  return {
    id: r.activity_id, kind: r.kind, title: a.title, done: Boolean(r.done_at),
    text: r.kind === "story" ? own.opening ?? "" : fill(a.text, { name: user.first_name, buddy: c.name }),
    question: own.question ?? null,
    options: r.kind === "question" ? (base.options ?? []).map((o) => o.label) : own.options?.map((o) => o.label) ?? [],
    game: base.game ?? null,
    memory: memory && { id: memory.id, title: memory.title, text: memory.text, kind: memory.kind, createdAt: memory.created_at },
    answer: own.answer ?? null, result: own.result ?? null,
  };
}

function mine(db, c, id) {
  const r = db.prepare("SELECT * FROM buddy_daily WHERE companion_id = ? AND day = ? AND activity_id = ?").get(c.id, localDay(c.tz), id);
  if (!r) throw new BuddyError(404, "not_found", "That was for another day. There's something new now.");
  return r;
}
const save = (db, r, content, extra = "") => db.prepare(`UPDATE buddy_daily SET content = ?${extra} WHERE companion_id = ? AND day = ? AND activity_id = ?`).run(JSON.stringify(content), r.companion_id, r.day, r.activity_id);
const clean = (s) => !EXPLICIT.test(s) && !GUILT.test(s) && !ROMANCE.test(s);

const writing = new Map(); // a story being written right now, so two taps don't write two

/** Opens one of today's things. For a story, this is when it gets written. */
export async function open(db, cfg, settings, c, user, id) {
  const r = mine(db, c, id);
  if (!r.opened_at) db.prepare("UPDATE buddy_daily SET opened_at = ? WHERE companion_id = ? AND day = ? AND activity_id = ? AND opened_at IS NULL").run(now(), c.id, r.day, id);
  if (r.kind === "story" && !parse(r.content, {}).opening) {
    const key = `${c.id}|${r.day}|${id}`;
    if (!writing.has(key)) writing.set(key, writeStory(db, cfg, settings, c, user, r).finally(() => writing.delete(key)));
    await writing.get(key);
  }
  return itemDto(db, c, user, mine(db, c, id));
}

/** Small models like to go on from the choice ("Talk to the wind" … "and ask him why"). Read on its own that is half a sentence, so it gets its beginning and its full stop back. */
export function wholeEnding(label, ending) {
  const text = ending.trim();
  if (!text) return "";
  const whole = /^\p{Ll}/u.test(text) ? `We ${label.charAt(0).toLowerCase()}${label.slice(1)}${/^(and|to|with|until|so|but|then|because|while|as|for|in|on|at|from|by)\b/.test(text) ? " " : ", and "}${text}` : text;
  return /[.!?…]["”’')]?$/.test(whole) ? whole : `${whole}.`;
}

async function writeStory(db, cfg, settings, c, user, r) {
  const a = db.prepare("SELECT * FROM buddy_activities WHERE id = ?").get(r.activity_id);
  const backup = parse(a.content, {});
  const x = buddyContext(db, c, user, a.text), egg = eggOf(db, c.egg_id);
  let story;
  try {
    story = await askJson(db, cfg, settings, {
      purpose: "buddy_daily", maxTokens: 320, userMessage: "",
      messages: [
        { role: "system", content: `You are ${c.name}. ${egg.ai} Your character: ${x.traits.map((t) => t.words).join(", ")}. You tell ${user.first_name} a tiny bedtime-style adventure that you two have together. Simple words, warm and a little magical, suitable for young teenagers. No romance, no violence, no death.` },
        { role: "user", content: `Start a tiny story about ${a.text}. Answer ONLY with JSON: {"opening": "2 short sentences, using 'we'", "question": "one short question about what we do now", "options": [{"label": "2 to 5 words", "ending": "2 short full sentences: what happens when we do that, and a warm end"}, {"label": "...", "ending": "..."}, {"label": "...", "ending": "..."}]}` },
      ],
      parse: (raw) => {
        const o = JSON.parse(String(raw).slice(String(raw).indexOf("{"), String(raw).lastIndexOf("}") + 1));
        const options = (Array.isArray(o.options) ? o.options : []).map((p) => { const label = clip(p?.label, 48).replace(/[.]$/, ""); return { label, ending: wholeEnding(label, fitLength(clip(p?.ending, 600), 300)) }; }).filter((p) => p.label.length > 1 && p.ending.length > 15);
        const out = { opening: fitLength(clip(o.opening, 600), 260), question: clip(o.question, 100), options: options.slice(0, 3) };
        if (out.opening.length < 20 || out.question.length < 5 || new Set(options.map((p) => p.label.toLowerCase())).size < 2) throw new Error("incomplete story");
        if (!clean(JSON.stringify(out))) throw new Error("unsuitable story");
        return out;
      },
    });
  } catch (e) {
    if (!(e instanceof AiError)) throw e;
    story = { opening: backup.opening, question: backup.question, options: (backup.options ?? []).map(([label, , ending]) => ({ label, ending })) };
  }
  // Which side of the player each choice shows. The backup knows; for a new story, spread them over the buddy's strongest sides.
  const sides = traitsOf(db, c.id).map((t) => t.id);
  story.options = story.options.map((o, i) => ({ ...o, trait: backup.options?.find(([l]) => l === o.label)?.[1] ?? sides[i % sides.length] }));
  save(db, r, story);
}

/** Finishes one of today's things and pays its reward, once. */
export async function finish(db, cfg, settings, c, user, id, body) {
  const r = mine(db, c, id);
  const a = db.prepare("SELECT * FROM buddy_activities WHERE id = ?").get(id), base = parse(a.content, {}), own = parse(r.content, {});
  if (r.done_at) return { item: itemDto(db, c, user, r), gained: { xp: 0, bond: 0, levelUp: null }, milestones: [], already: true };

  let answer = null, result = "", trait = a.trait || null, memory = null;
  if (r.kind === "question") {
    answer = clip(body.answer, 200);
    if (answer.length < 1) throw new BuddyError(400, "invalid", "Pick an answer or write your own.");
    trait = base.options?.find((o) => o.label === answer)?.trait ?? null;
    const reaction = await speak(db, cfg, settings, c, user, {
      about: answer, history: false, message: answer, maxChars: undefined,
      task: `You just asked ${user.first_name}: "${fill(a.text, { name: user.first_name })}" and they are answering now. React to their exact answer in your own way.`,
    }).catch((e) => { if (e instanceof AiError) return { reply: "Ooh. I'm going to think about that.", trait: null }; throw e; });
    result = reaction.reply; trait ??= reaction.trait;
    memory = { kind: "daily", title: a.title, text: `I asked: “${fill(a.text, { name: user.first_name })}” You said: “${answer}”.`, importance: 3 };
  } else if (r.kind === "story") {
    if (!own.options) throw new BuddyError(409, "not_open", "Open the story first.");
    const chosen = own.options.find((o) => o.label === body.answer);
    if (!chosen) throw new BuddyError(400, "invalid", "Choose one of the options.");
    answer = chosen.label; result = chosen.ending; trait = chosen.trait;
    memory = { kind: "daily", title: a.title, text: `${own.opening} You chose: “${answer}”. ${result}`, importance: 2 };
  } else if (r.kind === "game") {
    if (!r.opened_at || Date.now() - Date.parse(r.opened_at) < MIN_GAME_MS) throw new BuddyError(409, "too_fast", "Let's play it to the end first.");
    result = "";
  } else if (r.kind === "memory") {
    const m = own.memoryId && db.prepare("SELECT * FROM buddy_memories WHERE id = ? AND companion_id = ?").get(own.memoryId, c.id);
    if (!m) throw new BuddyError(404, "not_found", "That memory is gone.");
    result = await reflect(db, cfg, settings, c, user, m);
  }

  return tx(db, () => {
    const cur = mine(db, c, id);
    if (cur.done_at) return { item: itemDto(db, c, user, cur), gained: { xp: 0, bond: 0, levelUp: null }, milestones: [], already: true };
    save(db, r, { ...own, answer, result });
    db.prepare("UPDATE buddy_daily SET done_at = ? WHERE companion_id = ? AND day = ? AND activity_id = ?").run(now(), c.id, r.day, id);
    const gained = award(db, c.id, `daily_${r.kind}`, { ref: `${r.day}:${id}` });
    if (trait && TRAIT_IDS.includes(trait)) nudge(db, c, trait, 2);
    if (memory) remember(db, c, { ...memory, ref: `${r.day}:${id}` });
    track(db, user.id, "daily_completed", { kind: r.kind });
    return { item: itemDto(db, c, user, mine(db, c, id)), gained, milestones: checkMilestones(db, c.id), already: false };
  });
}

/** The buddy looks back at one real memory. It gets only that memory, and is told to add nothing to it. */
export async function reflect(db, cfg, settings, c, user, m) {
  const out = await speak(db, cfg, settings, c, user, {
    about: `${m.title} ${m.text}`, history: false,
    message: `Look, here's something from our journal: "${m.title}: ${m.text}". What do you feel when you think of it?`,
    task: `${user.first_name} is showing you a real memory of you two. Say what you feel about it now, at your age. Use only what is written in it. Do not invent anything else that happened.`,
  }).catch((e) => { if (e instanceof AiError) return { reply: "That one's still warm." }; throw e; });
  return out.reply;
}
