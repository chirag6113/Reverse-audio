// Story AI: builds the prompt for a turn, calls the primary (local Ollama) model,
// validates the structured result, and falls back to OpenAI only for technical
// failures (unreachable, timeout, broken structure) — never to get around a
// safety refusal. Every call is logged to ai_calls for the admin reports.

import { now } from "./db.mjs";

export class AiError extends Error {
  constructor(message, { userMessage, status = 502 } = {}) {
    super(message);
    this.userMessage = userMessage ?? "The story couldn't continue just now. Nothing was charged — please try again.";
    this.status = status;
  }
}

// ---------- moderation (basic keyword checks; a real moderation service is a v2 item) ----------

export const EXPLICIT = /\b(sex|sexual|nude|naked|porn|orgasm|genital\w*|penis|vagina|blowjob|handjob|intercourse|masturbat\w*|nsfw|explicit)\b/i;
const MINOR = /\b(child|kid|minor|underage|preteen|\d{1,2}\s?(?:yo|year[s]?\s?old))\b/i;
const SELF_HARM = /\b(kill myself|suicide|suicidal|end my life|self[- ]harm|cut myself|want to die)\b/i;

export const CRISIS_MESSAGE =
  "It sounds like you might be going through something hard. You don't have to face it alone — " +
  "please reach out to someone you trust, or a local helpline. In the US you can call or text 988; " +
  "elsewhere, findahelpline.com lists free, confidential lines in your country.";

/** Checks what the user typed. Returns null when it's fine, or { status, message }. */
export function checkInput(text) {
  if (SELF_HARM.test(text)) return { status: 422, code: "crisis", message: CRISIS_MESSAGE };
  if (EXPLICIT.test(text)) {
    return { status: 422, code: "content", message: "Kindred stories don't include explicit content. Try taking the scene in a different direction." };
  }
  return null;
}

function outputUnsafe(turn) {
  const all = `${turn.scene} ${turn.dialogue} ${turn.suggestions.join(" ")}`;
  return EXPLICIT.test(all) || (MINOR.test(all) && /\b(kiss|romance|date|love)\b/i.test(all) && EXPLICIT.test(all));
}

// ---------- prompt ----------

export function buildTurnMessages({ story, role, playthrough, recentTurns, userText, settings, young }) {
  const milestones = JSON.parse(story.milestones || "[]");
  const stage = Math.min(playthrough.stage, Math.max(1, milestones.length));
  const system = [
    `You are the narrator and the character ${role.ai_name} in an interactive story called "${story.title}".`,
    `Story background: ${story.background}`,
    `${role.ai_name}: ${role.ai_personality}`,
    `The player is ${playthrough.player_name}, ${role.player_role}. Always call the player ${playthrough.player_name}.`,
    milestones.length ? `Story milestones in order: ${milestones.map((m, i) => `${i + 1}. ${m}`).join("; ")}. The story is now at milestone ${stage}. Move toward the next milestone gradually, one step per turn.` : "",
    `Rules: ${story.rules}`,
    "Content rules: no sexual or explicit content, no graphic violence, nothing involving minors in romance. Keep it suitable for teenagers and adults.",
    young ? `IMPORTANT, stronger than the story rules: ${playthrough.player_name} is played by someone under 18. Tell this as a story of friendship and adventure. No flirting, no romance, no kissing, no love confessions by or toward ${playthrough.player_name}, also not in the suggestions.` : "",
    settings.style_prompt,
    playthrough.summary ? `What has happened so far: ${playthrough.summary}` : "",
    "Reply ONLY with a JSON object with these keys:",
    `{"scene": "1-2 short sentences describing what happens now", "speaker": "${role.ai_name}", "dialogue": "what ${role.ai_name} says, under 40 words",` +
      ` "suggestions": ["3 short, different things ${playthrough.player_name} could say next, written in first person, each under 12 words"],` +
      ` "stage": <current milestone number>, "completed": <true only when the final milestone has clearly been reached>}`,
  ].filter(Boolean).join("\n");

  const messages = [{ role: "system", content: system }];
  // Earlier turns are shown in the exact output shape (suggestions included):
  // small models copy whatever shape they see in the history.
  for (const t of recentTurns) {
    if (t.user_text) messages.push({ role: "user", content: `${playthrough.player_name} says: ${t.user_text}` });
    messages.push({
      role: "assistant",
      content: JSON.stringify({
        scene: t.scene, speaker: t.speaker, dialogue: t.dialogue,
        suggestions: JSON.parse(t.suggestions || "[]"), stage: playthrough.stage, completed: false,
      }),
    });
  }
  messages.push({
    role: "user",
    content: `${playthrough.player_name} says: ${userText}\n\n` +
      `Continue the story. Answer with ONE JSON object with exactly these keys: scene, speaker, dialogue, suggestions, stage, completed. ` +
      `"speaker" must be "${role.ai_name}". "dialogue" is only ${role.ai_name}'s words — never write ${playthrough.player_name}'s words or decisions. ` +
      `"suggestions" must be an array of exactly 3 different short things ${playthrough.player_name} could say next TO ${role.ai_name}, ` +
      `written as ${playthrough.player_name} speaking in first person (never as ${role.ai_name}).`,
  });
  return { messages, maxStage: Math.max(1, milestones.length) };
}

// ---------- validation ----------

const clip = (s, n) => String(s ?? "").replace(/\s+/g, " ").trim().slice(0, n);

/** Parses and checks a model reply. Returns a clean turn or throws (technical failure). */
export function parseTurn(raw, { aiName, maxStage, currentStage, reachableStage = maxStage }) {
  let obj;
  try {
    const text = String(raw).trim().replace(/^```(?:json)?\s*|\s*```$/g, "");
    obj = JSON.parse(text.slice(text.indexOf("{"), text.lastIndexOf("}") + 1));
  } catch {
    throw new Error("invalid JSON from model");
  }
  const scene = clip(obj.scene, 400);
  const dialogue = clip(obj.dialogue, 500).replace(/^["“]|["”]$/g, "");
  const suggestions = (Array.isArray(obj.suggestions) ? obj.suggestions : [])
    .map((s) => clip(typeof s === "string" ? s : s?.text, 120).replace(/^["“]|["”]$/g, ""))
    .filter((s) => s.length >= 2);
  const unique = [...new Set(suggestions.map((s) => s.toLowerCase()))].length;
  if (scene.length < 5) throw new Error("missing scene");
  if (dialogue.length < 2) throw new Error("missing dialogue");
  if (suggestions.length < 2 || unique < 2) throw new Error("need 2-3 different suggestions");
  let stage = Number.parseInt(obj.stage, 10);
  if (!Number.isFinite(stage)) stage = currentStage;
  // Never go backwards, never jump more than one milestone per turn, and never
  // past the milestone the story has had enough turns to reach.
  stage = Math.max(currentStage, Math.min(stage, currentStage + 1, maxStage, reachableStage));
  const completed = obj.completed === true && stage >= maxStage;
  return { scene, speaker: aiName, dialogue, suggestions: suggestions.slice(0, 3), stage, completed };
}

// ---------- model calls ----------

const KEEP_LOADED = "15m"; // the first reply after the model unloads takes several seconds longer

/** Loads the model ahead of the first message. Best effort: a failure here just means a slower first reply. */
export function wakeModel(cfg, model) {
  return fetch(`${cfg.ollamaUrl}/api/generate`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ model, keep_alive: KEEP_LOADED }),
    signal: AbortSignal.timeout(30_000),
  }).then((r) => r.arrayBuffer()).catch(() => {});
}

/** With `onText`, the reply is streamed and onText gets everything written so far after each piece. */
async function callOllama(cfg, model, messages, { json = true, maxTokens = 400, timeoutMs = 30_000, onText } = {}) {
  const res = await fetch(`${cfg.ollamaUrl}/api/chat`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ model, stream: Boolean(onText), keep_alive: KEEP_LOADED, messages, ...(json ? { format: "json" } : {}), options: { temperature: 0.8, num_predict: maxTokens, repeat_penalty: 1.1 } }),
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) {
    let detail = `HTTP ${res.status}`;
    try { detail = (await res.json()).error ?? detail; } catch {}
    throw new Error(`local model: ${detail}`);
  }
  if (!onText) return String((await res.json()).message?.content ?? "");

  let text = "";
  let buffer = "";
  const take = (line) => {
    if (!line.trim()) return;
    const part = JSON.parse(line);
    if (part.error) throw new Error(`local model: ${part.error}`);
    text += part.message?.content ?? "";
    onText(text);
  };
  const decoder = new TextDecoder();
  for await (const chunk of res.body) {
    buffer += decoder.decode(chunk, { stream: true });
    for (let nl = buffer.indexOf("\n"); nl >= 0; nl = buffer.indexOf("\n")) {
      take(buffer.slice(0, nl));
      buffer = buffer.slice(nl + 1);
    }
  }
  take(buffer);
  return text;
}

// ---------- live text (WebSocket) ----------

/** Reads string fields out of JSON that is still being written. Unfinished fields end at a whole word. */
export function partialFields(raw, keys) {
  const out = {};
  for (const key of keys) {
    const m = new RegExp(`"${key}"\\s*:\\s*"`).exec(raw);
    if (!m) continue;
    const from = m.index + m[0].length;
    let to = from;
    while (to < raw.length && raw[to] !== '"') to += raw[to] === "\\" ? 2 : 1;
    const closed = to < raw.length;
    const body = raw.slice(from, to).replace(/[\u0000-\u001f]/g, " ").replace(/\\(u[0-9a-fA-F]{0,3})?$/, (tail) => (closed ? tail : ""));
    try {
      const text = JSON.parse(`"${body}"`).replace(/\s+/g, " ");
      out[key] = closed ? text.trim() : text.slice(0, text.lastIndexOf(" ") + 1).trim();
    } catch { /* wait for the next piece */ }
  }
  return out;
}

/**
 * Turns streamed model output into safe partial updates. The same explicit-content check that guards the
 * finished reply runs on every piece first; if it trips, the player's screen is cleared and nothing more is sent.
 */
function livePartials(keys, onPartial) {
  let last = "";
  let stopped = false;
  return (raw) => {
    if (stopped) return;
    const fields = partialFields(raw, keys);
    if (EXPLICIT.test(Object.values(fields).join(" "))) {
      stopped = true;
      onPartial(null);
      return;
    }
    const key = JSON.stringify(fields);
    if (key !== last && Object.values(fields).some(Boolean)) {
      last = key;
      onPartial(fields);
    }
  };
}

async function callOpenAI(cfg, model, messages, { json = true, maxTokens = 400, timeoutMs = 30_000 } = {}) {
  if (!cfg.openaiKey) throw new Error("fallback not configured (no OPENAI_API_KEY)");
  const res = await fetch(`${cfg.openaiUrl}/chat/completions`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${cfg.openaiKey}` },
    body: JSON.stringify({ model, messages, max_tokens: maxTokens, temperature: 0.8, ...(json ? { response_format: { type: "json_object" } } : {}) }),
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) throw new Error(`fallback model: HTTP ${res.status}`);
  return String((await res.json()).choices?.[0]?.message?.content ?? "");
}

function logCall(db, { playthroughId, purpose, model, ok, fallback, ms, error = "" }) {
  db.prepare("INSERT INTO ai_calls (playthrough_id, purpose, model, ok, fallback, ms, error, created_at) VALUES (?,?,?,?,?,?,?,?)")
    .run(playthroughId ?? null, purpose, model, ok ? 1 : 0, fallback ? 1 : 0, ms, String(error).slice(0, 300), now());
}

/**
 * Generates the next structured turn. Tries the local model twice (a second try fixes
 * most broken JSON), then the OpenAI fallback once if it's configured and enabled.
 */
export async function generateTurn(db, cfg, settings, ctx) {
  const { messages, maxStage } = buildTurnMessages({ ...ctx, settings });
  // Each chapter lasts at least `min_turns_per_chapter` turns, so stories don't rush to the end.
  const reachableStage = Math.max(ctx.playthrough.stage, 1 + Math.floor((ctx.playthrough.turn_count + 1) / Math.max(1, settings.min_turns_per_chapter)));
  const parseOpts = { aiName: ctx.role.ai_name, maxStage, currentStage: ctx.playthrough.stage, reachableStage };
  const live = () => (ctx.onPartial ? { onText: livePartials(["scene", "dialogue"], ctx.onPartial) } : {});
  const attempts = [
    { name: settings.primary_model, call: (m) => callOllama(cfg, settings.primary_model, m, live()), fallback: false },
    { name: settings.primary_model, call: (m) => callOllama(cfg, settings.primary_model, m, live()), fallback: false },
  ];
  if (settings.fallback_enabled && cfg.openaiKey) {
    attempts.push({ name: settings.fallback_model, call: (m) => callOpenAI(cfg, settings.fallback_model, m), fallback: true });
  }
  let lastError;
  for (const a of attempts) {
    const started = Date.now();
    try {
      const turn = parseTurn(await a.call(messages), parseOpts);
      logCall(db, { playthroughId: ctx.playthrough.id, purpose: "turn", model: a.name, ok: true, fallback: a.fallback, ms: Date.now() - started });
      if (outputUnsafe(turn)) {
        // A safety problem is not a technical failure: don't retry elsewhere to get around it.
        throw new AiError("unsafe output", {
          status: 422,
          userMessage: "That direction can't continue in Kindred. Nothing was charged — try a different reply.",
        });
      }
      return { ...turn, model: a.name };
    } catch (e) {
      if (e instanceof AiError) { ctx.onPartial?.(null); throw e; } // not allowed: take back what was shown
      ctx.onPartial?.(null, { again: true }); // broken output, trying again: the app keeps its words until the new ones catch up
      lastError = e;
      logCall(db, { playthroughId: ctx.playthrough.id, purpose: "turn", model: a.name, ok: false, fallback: a.fallback, ms: Date.now() - started, error: e.message });
    }
  }
  throw new AiError(`all models failed: ${lastError?.message}`);
}

/** Folds older turns into a short running summary so prompts stay small. */
export async function summarize(db, cfg, settings, { story, role, playthrough, turns }) {
  const text = turns.map((t) => `${t.user_text ? `${playthrough.player_name}: ${t.user_text}\n` : ""}${t.scene} ${t.speaker}: ${t.dialogue}`).join("\n");
  const messages = [{
    role: "user",
    content: `Summarise this interactive story so far in at most 5 short sentences. Keep names, relationships, important events, decisions and where they are now.\n` +
      `Story: ${story.title}. Player: ${playthrough.player_name}. Character: ${role.ai_name}.\n` +
      (playthrough.summary ? `Earlier summary: ${playthrough.summary}\n` : "") + `Recent events:\n${text}`,
  }];
  const started = Date.now();
  try {
    const out = (await callOllama(cfg, settings.primary_model, messages, { json: false, maxTokens: 220 })).trim();
    logCall(db, { playthroughId: playthrough.id, purpose: "summary", model: settings.primary_model, ok: true, fallback: false, ms: Date.now() - started });
    return out.slice(0, 1200);
  } catch (e) {
    logCall(db, { playthroughId: playthrough.id, purpose: "summary", model: settings.primary_model, ok: false, fallback: false, ms: Date.now() - started, error: e.message });
    return null; // keep the old summary; the story still works
  }
}

/**
 * One structured answer outside a story (used by Foli). Same order as generateTurn: the local model twice,
 * then the fallback if it's configured. Throws AiError when every attempt fails.
 */
export async function askJson(db, cfg, settings, { purpose, messages, maxTokens = 200, parse, userMessage, onPartial }) {
  const live = () => (onPartial ? { onText: livePartials(["reply"], onPartial) } : {});
  const local = { name: settings.primary_model, fallback: false, call: () => callOllama(cfg, settings.primary_model, messages, { maxTokens, timeoutMs: 20_000, ...live() }) };
  const attempts = [local, local];
  if (settings.fallback_enabled && cfg.openaiKey) {
    attempts.push({ name: settings.fallback_model, fallback: true, call: () => callOpenAI(cfg, settings.fallback_model, messages, { maxTokens, timeoutMs: 20_000 }) });
  }
  let lastError;
  for (const a of attempts) {
    const started = Date.now();
    try {
      const out = parse(await a.call());
      logCall(db, { purpose, model: a.name, ok: true, fallback: a.fallback, ms: Date.now() - started });
      return out;
    } catch (e) {
      onPartial?.(null, { again: true });
      lastError = e;
      logCall(db, { purpose, model: a.name, ok: false, fallback: a.fallback, ms: Date.now() - started, error: e.message });
    }
  }
  throw new AiError(`all models failed: ${lastError?.message}`, { userMessage });
}

/** One short plain-text answer in the background (e.g. a summary). Null when it didn't work out. */
export async function askText(db, cfg, settings, { purpose, messages, maxTokens = 220 }) {
  const started = Date.now();
  const log = (ok, error = "") => logCall(db, { purpose, model: settings.primary_model, ok, fallback: false, ms: Date.now() - started, error });
  try {
    const text = (await callOllama(cfg, settings.primary_model, messages, { json: false, maxTokens })).trim();
    log(true);
    return text;
  } catch (e) {
    log(false, e.message);
    return null;
  }
}
