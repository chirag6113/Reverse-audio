// Memory notebook support: what goes into the prompt, which memories a reply
// used, and the model calls that extract new memories and write recaps.
// The notebook itself lives on the user's phone; the app sends the entries it
// wants used with each request, and the server keeps none of it.

export const MAX_MEMORY_ITEMS = 12;
export const MAX_MEMORY_CHARS = 1200;
export const MAX_MEMORY_TEXT = 200;

/** Pinned first, then the most recent, capped by count and size so cost stays predictable. */
export function selectMemories(memories = []) {
  const clean = (Array.isArray(memories) ? memories : [])
    .map((m, i) => ({ index: i, text: String(m?.text ?? "").trim().slice(0, MAX_MEMORY_TEXT), pinned: Boolean(m?.pinned) }))
    .filter((m) => m.text);
  const ordered = [...clean.filter((m) => m.pinned), ...clean.filter((m) => !m.pinned).reverse()];
  const picked = [];
  let size = 0;
  for (const m of ordered) {
    if (picked.length >= MAX_MEMORY_ITEMS || size + m.text.length > MAX_MEMORY_CHARS) continue;
    picked.push(m);
    size += m.text.length;
  }
  return picked;
}

export function memoryBlock(picked) {
  if (!picked.length) return "";
  return "\n\nThings you remember about the person you're talking to (use them naturally when they fit; never list them):\n" +
    picked.map((m) => `- ${m.text}`).join("\n");
}

const STOP = new Set(("the a an and or but of to in on at for with from by is are was were be been being it its this that these those " +
  "you your yours i me my mine we our he she they them his her their user likes like loves love has have had " +
  "not no yes very really just about into than then there here what when where who why how will would can could").split(" "));

function keywords(text) {
  return new Set(
    String(text).toLowerCase().normalize("NFKD")
      .replace(/[^\p{Letter}\p{Number}\s]/gu, " ")
      .split(/\s+/)
      .filter((w) => w.length >= 4 && !STOP.has(w)),
  );
}

/**
 * Which of the injected memories the reply visibly used: a memory counts when the
 * reply repeats one of its distinctive words (4+ letters, not a filler word).
 * A heuristic, and labelled as one in the app ("Remembered").
 */
export function usedMemories(reply, picked) {
  const replyWords = keywords(reply);
  return picked.filter((m) => [...keywords(m.text)].some((w) => replyWords.has(w))).map((m) => m.index);
}

/** One non-streaming call to Ollama's chat API. */
export async function complete(cfg, messages, { maxTokens = 200, temperature = 0.2, signal } = {}) {
  const res = await fetch(`${cfg.ollamaUrl}/api/chat`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ model: cfg.model, stream: false, messages, options: { temperature, num_predict: maxTokens } }),
    signal,
  });
  if (!res.ok) {
    let detail = `model returned HTTP ${res.status}`;
    try { detail = (await res.json()).error ?? detail; } catch {}
    throw new Error(detail);
  }
  return String((await res.json()).message?.content ?? "").trim();
}

function transcript(messages, characterName, limit = 16) {
  return (Array.isArray(messages) ? messages : []).slice(-limit)
    .map((m) => `${m.sender === "USER" ? "User" : characterName}: ${String(m.text ?? "").slice(0, 600)}`)
    .join("\n");
}

/** Asks the model for up to 3 new short facts about the user. Returns plain strings. */
export async function extractMemories(cfg, { character, messages, existing = [] }) {
  const name = character?.name || "Character";
  const known = (Array.isArray(existing) ? existing : []).map((m) => `- ${String(m?.text ?? m)}`).join("\n") || "(none)";
  const prompt =
    `Read this roleplay chat between a user and ${name}. List up to 3 NEW facts about the USER (not about ${name}) ` +
    `that would help ${name} remember them later: their name, preferences, plans, history or feelings they shared. ` +
    `Each fact is one short sentence starting with "They" or with their name. Skip anything already known, anything ` +
    `${name} said about themself, and guesses. If there is nothing new, answer NONE.\n\n` +
    `Already known:\n${known}\n\nChat:\n${transcript(messages, name)}\n\nNew facts, one per line:`;
  const out = await complete(cfg, [{ role: "user", content: prompt }], { maxTokens: 160 });
  if (/^\s*none\b/i.test(out)) return [];
  const knownLower = new Set((Array.isArray(existing) ? existing : []).map((m) => String(m?.text ?? m).toLowerCase().trim()));
  return out.split("\n")
    .map((l) => l.replace(/^\s*(?:[-*•]|\d+[.)])\s*/, "").trim())
    .filter((l) => l.length >= 6 && l.length <= MAX_MEMORY_TEXT && !/^none$/i.test(l) && !/^(new facts|already known)/i.test(l))
    .filter((l) => !knownLower.has(l.toLowerCase()))
    .slice(0, 3);
}

/** A 2-3 sentence "story so far" in second person. */
export async function recap(cfg, { character, messages }) {
  const name = character?.name || "Character";
  const prompt =
    `Summarise this roleplay so far in 2 or 3 short sentences, written to the user in second person ("You ..."), ` +
    `so they can pick the story back up. Mention ${name} by name. No preamble.\n\nChat:\n${transcript(messages, name, 30)}`;
  return complete(cfg, [{ role: "user", content: prompt }], { maxTokens: 140, temperature: 0.3 });
}
