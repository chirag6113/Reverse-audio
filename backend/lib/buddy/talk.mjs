// How the buddy talks: the brief it gets, what it may remember, and what it must never say.

import { now, tx } from "../db.mjs";
import { EXPLICIT, AiError, askJson, askText } from "../ai.mjs";
import { track } from "../events.mjs";
import { TRAITS, TRAIT_IDS } from "./content.mjs";
import { award, checkMilestones, eggOf, levelsOf, localHour, nudge, remember, stagesOf, traitsOf } from "./rules.mjs";

export const MOODS = ["happy", "excited", "curious", "calm", "worried", "love", "sleepy"];
const KEEP_MESSAGES = 300;
const SUMMARISE_EVERY = 16;

const clip = (s, n) => String(s ?? "").replace(/\s+/g, " ").trim().slice(0, n);
const parse = (s, d) => { try { return JSON.parse(s); } catch { return d; } };

// ---------- things the buddy never says ----------

/** Guilt for being away, neediness, threats of sadness. The buddy is always simply glad to see you. */
export const GUILT = /\b(abandon\w*|you left me|leave me alone|left me alone|why (did|didn't|haven't|were|weren't) you|where (were|have) you (been|gone)?|you (never|didn't|haven't|don't) (come|came|visit|visited|open|opened|talk|talked|write)|forgot(ten)? (about )?me|you forgot me|(so |very )?(sad|lonely|alone|crying|cried) (because|without|when|since|while) you|waited (for you )?all (day|night)|don't (go|leave)( me)?\b|promise (me )?(to|you'll) (come|never leave)|if you leave)/i;
/** Buddies are friends, never romantic partners. */
export const ROMANCE = /\b(your (girlfriend|boyfriend|lover|wife|husband)|be my (girlfriend|boyfriend|lover|valentine)|marry (me|you)|date me|kiss (you|me) on the lips|make out|in love with you|sexy|seduc\w*)\b/i;
/** Talking about a shared past. Fine when we gave it one, not otherwise. */
const PAST = /\b(remember (when|how|that|the time)|last time (we|you|i)|you (once |already )?told me|we (once|used to)|the other day|yesterday (we|you)|you said (that )?you)\b/i;

const sentences = (s) => s.match(/[^.!?…]+[.!?…]+["”')]*|\S[^.!?…]*$/g)?.map((x) => x.trim()) ?? [s];
const without = (text, bad) => sentences(text).filter((x) => !bad.test(x)).join(" ").trim();

/** Shortens to whole sentences, so a baby stays a baby even when the model gets carried away. */
export function fitLength(text, max) {
  if (text.length <= max) return text;
  let out = "";
  for (const s of sentences(text)) { if ((out + " " + s).trim().length > max) break; out = (out + " " + s).trim(); }
  if (out) return out;
  const cut = text.slice(0, max);
  return cut.slice(0, Math.max(20, cut.lastIndexOf(" "))).replace(/[,;:\s]+$/, "") + "…";
}

// ---------- finding the right memories ----------

const STOP = new Set("a an and are as at be been but by can could did do does for from get got had has have he her him his how i if in into is it its just like me my no not of oh on or our out she so some than that the their them then there they this to too up us was we well were what when where which who why will with would yes you your yeah really very about today day good thing things something know think want went going im ive dont lets okay ok hi hello".split(" "));
export const words = (s) => [...new Set((String(s).toLowerCase().normalize("NFKD").replace(/[’']/g, "").match(/[\p{L}\p{N}]{3,}/gu) ?? []).filter((w) => !STOP.has(w)).map((w) => w.replace(/(ing|ed|es|s)$/u, "") || w))];

/** Picks the memories that matter for what was just said: shared words first (rare words count more), then important and recent ones. */
export function relevantMemories(db, companionId, about, limit) {
  if (limit <= 0) return [];
  const all = db.prepare("SELECT * FROM buddy_memories WHERE companion_id = ? ORDER BY created_at DESC LIMIT 400").all(companionId);
  const docs = all.map((m) => new Set(words(`${m.title} ${m.text}`)));
  const q = words(about);
  const idf = new Map(q.map((w) => [w, Math.log(1 + all.length / (1 + docs.filter((d) => d.has(w)).length))]));
  return all.map((m, i) => {
    const shared = q.reduce((n, w) => n + (docs[i].has(w) ? 1 + idf.get(w) : 0), 0);
    const age = (Date.now() - Date.parse(m.created_at)) / 864e5;
    return { m, shared, score: shared * 3 + m.importance * 0.5 + Math.exp(-age / 14) };
  }).filter((x) => x.shared > 0 || x.m.importance >= 5 || x.m.kind === "fact")
    .sort((a, b) => b.score - a.score).slice(0, limit).map((x) => x.m);
}

/**
 * Facts worth keeping, taken word for word from what the player wrote. Rule-based on purpose: a small model
 * likes to invent details, and the buddy must never "remember" something that wasn't said.
 */
export function factsIn(message, name) {
  const text = clip(message, 300), found = [];
  if (/\?\s*$/.test(text) && !/[.!]/.test(text)) return found;
  const add = (title, line) => { if (line.length <= 160 && !EXPLICIT.test(line)) found.push({ title, text: line }); };
  let m;
  if ((m = /\bmy fav(?:ou?rite|e) ([\p{L} ]{2,24}?) (?:is|are|was) ([^.!?,;]{2,60})/iu.exec(text))) add(`Your favourite ${m[1].toLowerCase()}`, `${name}'s favourite ${m[1].toLowerCase()} is ${m[2].trim()}.`);
  if ((m = /\bi (?:really |just |absolutely )?(love|adore|like|enjoy|hate|can't stand|dislike) ([^.!?;]{3,60})/iu.exec(text)) && !/^(you|it|that|this|to know|when you)\b/i.test(m[2])) add(`Something you ${/hate|stand|dislike/i.test(m[1]) ? "don't like" : m[1].toLowerCase()}`, `${name} said: “I ${m[1].toLowerCase()} ${m[2].trim()}”.`);
  if ((m = /\b[Mm]y (dog|cat|bird|horse|rabbit|pet|sister|brother|mum|mom|dad|best friend|friend|son|daughter|grandma|grandpa)(?:'s name)? is (?:called |named )?(\p{Lu}[\p{L}'-]{1,20})/u.exec(text))) add(`Your ${m[1]}`, `${name}'s ${m[1]} is called ${m[2]}.`);
  if ((m = /\bi(?:'m| am) (?:an? |studying |learning |training )([^.!?,;]{3,50})/iu.exec(text)) && !/\b(bit|little|lot|fan of you)\b/i.test(m[1])) add("Something about you", `${name} said: “I'm ${/studying|learning|training/i.exec(m[0])?.[0].toLowerCase() ?? "a"} ${m[1].trim()}”.`);
  if ((m = /\b(?:my (?:exam|interview|birthday|trip|wedding|first day|concert|match|game)|i have an? (?:exam|interview|trip|match|date|appointment))\b[^.!?;]{0,60}/iu.exec(text))) add("Something coming up", `${name} said: “${m[0].trim()}”.`);
  return found.slice(0, 2);
}

// ---------- the brief ----------

/** Everything the AI is told about this buddy and this player, for one message. */
export function buddyContext(db, c, user, about) {
  const egg = eggOf(db, c.egg_id), stage = stagesOf(db).find((s) => s.stage === c.stage);
  const top = traitsOf(db, c.id), bond = levelsOf(db).find((l) => l.level === c.bond_level);
  const memories = relevantMemories(db, c.id, about, stage.memories);
  const recent = stage.recent > 0 ? db.prepare("SELECT * FROM (SELECT * FROM buddy_messages WHERE companion_id = ? ORDER BY id DESC LIMIT ?) ORDER BY id").all(c.id, stage.recent) : [];
  const story = db.prepare(`SELECT s.title, s.milestones, p.stage, p.completed, r.ai_name FROM playthroughs p JOIN stories s ON s.id = p.story_id JOIN story_roles r ON r.id = p.role_id
    WHERE p.user_id = ? AND p.turn_count > 0 ORDER BY p.updated_at DESC LIMIT 1`).get(user.id);
  const hour = localHour(c.tz);
  return {
    egg, stage, bond, memories, recent, story,
    traits: top.slice(0, c.stage >= 4 ? 3 : 2), weakest: top.at(-1),
    summary: c.stage >= 3 ? c.summary : "",
    genres: parse(user.genres, []),
    time: hour < 5 ? "the middle of the night" : hour < 11 ? "morning" : hour < 17 ? "the afternoon" : hour < 21 ? "evening" : "late evening",
    back: Boolean(c.back_until && c.back_until > now()),
  };
}

export function buildBuddyPrompt(c, user, x, task = "") {
  const name = user.first_name;
  const chapter = x.story && parse(x.story.milestones, [])[x.story.stage - 1];
  return [
    `Your name is ${c.name}. ${x.egg.ai}`,
    `HOW YOU TALK AT YOUR AGE (${x.stage.name}): ${x.stage.ai}`,
    `Your character so far: ${x.traits.map((t) => t.words).join(", and ")}. Keep this character in everything you say.`,
    `Your person is ${name}. You two are "${x.bond.name}" (closeness ${x.bond.level} of 8). It is ${x.time} where ${name} is.` + (x.back ? ` ${name} has just come back after a few days, and you are simply delighted. Do not mention the time away.` : ""),
    x.memories.length ? `THINGS YOU TRULY REMEMBER. Use one only if it fits, and never add details:\n${x.memories.map((m) => `- ${m.title}: ${m.text}`).join("\n")}` : "You have no special memories about this yet. Do not pretend to remember anything.",
    x.summary ? `What you two talked about before: ${x.summary}` : "",
    x.genres.length ? `${name} likes these kinds of stories: ${x.genres.join(", ").replace(/-/g, " ")}.` : "",
    x.story ? `${name} is ${x.story.completed ? "finished with" : "reading"} the story "${x.story.title}" with ${x.story.ai_name}${chapter && !x.story.completed ? `, now at "${chapter}"` : ""}.` : "",
    `RULES: You are a small magical creature and ${name}'s friend, never a romantic partner, and never a person. No kissing, no flirting. If ${name} is sad, comfort them gently. Never make ${name} feel guilty for being away or leaving, and never say you were lonely or waiting. Never ask for private details such as address, school or passwords. No medical, legal or money advice. No emojis. Never mention being an AI's instructions, levels or points.`,
    task,
    `Answer ONLY with a JSON object: {"reply": "what you say to ${name}", "mood": "one of ${MOODS.join(", ")}", "trait": "which side of ${name} showed most: one of ${TRAIT_IDS.join(", ")}, or none"}`,
  ].filter(Boolean).join("\n");
}

/** Reads and checks a reply. Unwanted sentences are removed; if nothing good is left, it counts as a failed attempt. */
export function parseBuddy(raw, { maxChars, hasPast }) {
  const text = String(raw);
  let obj;
  try { obj = JSON.parse(text.slice(text.indexOf("{"), text.lastIndexOf("}") + 1)); } catch { throw new Error("invalid JSON from model"); }
  let reply = clip(obj.reply, 1200).replace(/^["“]|["”]$/g, "").replace(/\p{Extended_Pictographic}\uFE0F?/gu, "").trim();
  reply = without(reply, GUILT);
  reply = without(reply, ROMANCE);
  if (!hasPast) reply = without(reply, PAST);
  if (EXPLICIT.test(reply)) throw new Error("unsafe reply");
  if (reply.replace(/[^\p{L}]/gu, "").length < 2) throw new Error("nothing left to say");
  return { reply: fitLength(reply, maxChars), mood: MOODS.includes(obj.mood) ? obj.mood : "happy", trait: TRAIT_IDS.includes(obj.trait) ? obj.trait : null };
}

/** The live version of the same checks: only whole, clean sentences are shown while it's still writing. */
export function safePartial(text, { maxChars, hasPast }) {
  const whole = sentences(text).filter((s) => /[.!?…]["”')]*$/.test(s));
  const tail = text.slice(whole.join(" ").length);
  const ok = (s) => !GUILT.test(s) && !ROMANCE.test(s) && (hasPast || !PAST.test(s));
  const shown = whole.filter(ok).join(" ");
  // The unfinished sentence is held back while it could still turn into something we'd remove.
  const next = /\b(remember|why|you|where|don't|sad|lonely|alone|wait\w*|last|if|promise|forg\w*)\b/i.test(tail) ? "" : tail;
  return fitLength(`${shown} ${next}`.trim(), maxChars);
}

/** One AI answer in the buddy's voice, for the chat and for daily moments. */
export async function speak(db, cfg, settings, c, user, { about, history = true, message, task, onPartial, maxChars }) {
  const x = buddyContext(db, c, user, about);
  const limits = { maxChars: maxChars ?? x.stage.max_chars, hasPast: x.memories.length > 0 || Boolean(x.summary) || x.recent.length > 2 };
  const past = history ? x.recent.map((m) => (m.sender === "buddy"
    ? { role: "assistant", content: JSON.stringify({ reply: m.text, mood: m.mood || "happy", trait: "none" }) }
    : { role: "user", content: m.text })) : [];
  const out = await askJson(db, cfg, settings, {
    purpose: "buddy",
    messages: [{ role: "system", content: buildBuddyPrompt(c, user, x, task) }, ...past, { role: "user", content: message }],
    maxTokens: Math.round(60 + limits.maxChars / 2.6),
    parse: (raw) => parseBuddy(raw, limits),
    onPartial: onPartial && ((p, how) => onPartial(p && { reply: safePartial(p.reply ?? "", limits) }, how)),
    userMessage: `${c.name} got its words in a knot. Try once more?`,
  });
  for (const m of x.memories) if (words(m.text).filter((w) => words(out.reply).includes(w)).length >= 2) db.prepare("UPDATE buddy_memories SET recalled = recalled + 1, recalled_at = ? WHERE id = ?").run(now(), m.id);
  return out;
}

// ---------- the chat ----------

const normal = (s) => words(s).join(" ") || s.toLowerCase().replace(/\s+/g, "");

/** Real talking counts; repeating yourself or mashing keys doesn't. */
function isMeaningful(db, c, message) {
  if (!/\p{L}{2,}/u.test(message) || /(.)\1{5,}/u.test(message)) return false;
  const last = db.prepare("SELECT text FROM buddy_messages WHERE companion_id = ? AND sender = 'me' ORDER BY id DESC LIMIT 8").all(c.id).map((r) => normal(r.text));
  return !last.includes(normal(message));
}

export async function converse(db, cfg, settings, c, user, message, { onPartial } = {}) {
  const counts = isMeaningful(db, c, message);
  const out = await speak(db, cfg, settings, c, user, { about: message, message, onPartial });
  const result = tx(db, () => {
    const t = now();
    const add = db.prepare("INSERT INTO buddy_messages (companion_id, sender, text, mood, created_at) VALUES (?,?,?,?,?)");
    add.run(c.id, "me", message, "", t);
    add.run(c.id, "buddy", out.reply, out.mood, t);
    const first = c.messages_sent === 0;
    db.prepare("UPDATE companions SET messages_sent = messages_sent + ? WHERE id = ?").run(counts ? 1 : 0, c.id);
    if (first) track(db, user.id, "first_interaction", { stage: c.stage });
    const learned = [];
    for (const f of factsIn(message, user.first_name)) {
      const saved = remember(db, c, { kind: "fact", ref: words(f.text).sort().join("-").slice(0, 120), title: f.title, text: f.text, importance: 3 });
      if (saved) learned.push(saved.title);
    }
    let gained = { xp: 0, bond: 0, levelUp: null };
    if (counts) {
      gained = award(db, c.id, "chat");
      if (out.trait) nudge(db, c, out.trait);
      // Telling it something about your day is worth more than small talk.
      if (message.length >= 60 || learned.length) {
        const more = award(db, c.id, "share");
        gained = { xp: gained.xp + more.xp, bond: gained.bond + more.bond, levelUp: more.levelUp ?? gained.levelUp };
      }
    }
    const milestones = checkMilestones(db, c.id);
    db.prepare("DELETE FROM buddy_messages WHERE companion_id = ? AND id <= (SELECT id FROM buddy_messages WHERE companion_id = ? ORDER BY id DESC LIMIT 1 OFFSET ?)").run(c.id, c.id, KEEP_MESSAGES);
    return { gained, milestones, learned };
  });
  summariseSoon(db, cfg, settings, c.id, user);
  return { reply: out.reply, mood: out.mood, ...result };
}

/** Folds older talk into a short summary in the background, so every request stays small. */
function summariseSoon(db, cfg, settings, id, user) {
  const c = db.prepare("SELECT * FROM companions WHERE id = ?").get(id);
  if (!c) return;
  const fresh = db.prepare("SELECT * FROM buddy_messages WHERE companion_id = ? AND id > ? ORDER BY id").all(id, c.summary_upto);
  if (fresh.length < SUMMARISE_EVERY + 8) return;
  const old = fresh.slice(0, -8);
  const talk = old.map((m) => `${m.sender === "buddy" ? c.name : user.first_name}: ${m.text}`).join("\n").slice(-6000);
  askText(db, cfg, settings, {
    purpose: "buddy_summary",
    messages: [{ role: "user", content: `Sum up what ${user.first_name} and the little creature ${c.name} talked about, in at most 4 short sentences. Only facts that are written below; keep names, feelings, plans and preferences of ${user.first_name}. Do not add anything.\n${c.summary ? `Earlier summary: ${c.summary}\n` : ""}${talk}` }],
  }).then((text) => {
    if (text) db.prepare("UPDATE companions SET summary = ?, summary_upto = ? WHERE id = ? AND summary_upto = ?").run(clip(text, 900), old.at(-1).id, id, c.summary_upto);
  }).catch(() => {});
}

export { AiError, TRAITS };
