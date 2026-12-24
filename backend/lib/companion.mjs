// Foli, the storybook guide that floats over the app.
// Two parts:
//  - hintFor(): rule-based guidance for the screen the player is on. No AI, so it's instant and always true.
//  - chat(): quick questions get rule-based answers; free text goes to the story model with a small, factual brief.
// Foli only ever sees stories the player is allowed to open, and its suggestions are checked against that list.

import { now } from "./db.mjs";
import { AiError, EXPLICIT, askJson } from "./ai.mjs";

export const SCREENS = ["home", "explore", "library", "profile", "story", "play", "credits"];
export const MOODS = ["happy", "excited", "curious", "worried", "love"];
export const QUICK = ["pick", "next", "credits", "how"];

const clip = (s, n) => String(s ?? "").replace(/\s+/g, " ").trim().slice(0, n);
const plural = (n, word) => `${n} ${word}${n === 1 ? "" : "s"}`;
const openStory = (s, label = "Show me") => ({ type: "open_story", label, id: s.id });
const continueStory = (p, label = "Continue") => ({ type: "continue_story", label, id: p.id });
const go = (type, label) => ({ type, label, id: "" });

/**
 * ctx: { firstName, credits, stories (eligible, best match first), ongoing (newest first), finished (count),
 *        buddy?: { id, name, eggName, ready: "hatch" | "grow" | null }, favorites (count), story?: { id, title, roles, locked } , playTurns? }
 */
export function hintFor(screen, ctx) {
  const { firstName, credits, stories, ongoing } = ctx;
  const day = now().slice(0, 10);
  const latest = ongoing[0];
  const fresh = stories.find((s) => !ongoing.some((p) => p.storyId === s.id));

  if (credits.total === 0 && screen !== "credits") {
    return { id: `empty-${day}`, mood: "worried", text: "You're out of credits for now. Free ones come back every day.", action: go("credits", "See credits") };
  }
  switch (screen) {
    case "home":
      if (ctx.buddy?.ready === "hatch") return { id: `buddy-hatch-${ctx.buddy.id}`, mood: "excited", text: `Did you hear that? Your ${ctx.buddy.eggName} just cracked. Come quick!`, action: go("buddy", "Go to the nest") };
      if (ctx.buddy?.ready === "grow") return { id: `buddy-grow-${ctx.buddy.id}-${ctx.buddy.stage}`, mood: "excited", text: `Something is different about ${ctx.buddy.name} today. Go and look!`, action: go("buddy", `See ${ctx.buddy.name}`) };
      if (latest) {
        // The buddy's card is on this page too, so with a buddy the line is short and speaks for both of them.
        if (ctx.buddy?.name) return { id: `continue-${latest.id}-${latest.stage}`, mood: "excited", text: `${ctx.buddy.name} and I kept your page with ${latest.characterName}.`, action: continueStory(latest) };
        return { id: `continue-${latest.id}-${latest.stage}`, mood: "excited", text: `${latest.characterName} is still waiting in “${latest.storyTitle}”. Shall we go back?`, action: continueStory(latest) };
      }
      return fresh ? { id: `pick-${fresh.id}`, mood: "happy", text: `I found one for you, ${firstName}: “${fresh.title}”. ${fresh.tagline}`, action: openStory(fresh) } : null;
    case "explore":
      return { id: "explore-ask", mood: "curious", text: "Not sure what to read? Tell me your mood and I'll find a story.", action: go("chat", "Ask Foli") };
    case "library":
      if (!latest && !ctx.finished) return { id: "library-empty", mood: "curious", text: "Your shelf is empty. Let's find your first story!", action: go("explore", "Explore") };
      if (latest) return { id: `library-${latest.id}-${latest.stage}`, mood: "happy", text: `You're on chapter ${latest.stage} of ${latest.chapters} with ${latest.characterName}.`, action: continueStory(latest) };
      return { id: "library-done", mood: "love", text: `You finished ${plural(ctx.finished, "story").replace("storys", "stories")}! Ready for another?`, action: go("explore", "Explore") };
    case "story": {
      const s = ctx.story;
      if (!s) return null;
      const mine = ongoing.find((p) => p.storyId === s.id);
      if (s.locked) return { id: `locked-${s.id}`, mood: "worried", text: "This one is part of Premium.", action: null };
      if (mine) return null; // the page's own button says where you are and takes you back
      if (s.roles > 1) return { id: `roles-${s.id}`, mood: "curious", text: `This story has ${s.roles} roles. Each one meets a different character!`, action: null };
      return { id: "story-free", mood: "happy", text: "Starting a story is free. After that, each reply uses 1 credit.", action: null };
    }
    case "play":
      return ctx.playTurns === 0 ? { id: "play-first", mood: "excited", text: "Tap a reply, or write your own. There's no wrong answer!", action: null } : null;
    case "credits":
      return { id: "credits-how", mood: "happy", text: `Your free credits go back up to ${credits.dailyFree} every day. If a reply fails, it costs nothing.`, action: null };
    case "profile":
      return { id: "profile-genres", mood: "curious", text: "Change your genres here and I'll pick better stories for you.", action: null };
    default:
      return null;
  }
}

export function quickAnswer(kind, ctx) {
  const { firstName, credits, stories, ongoing } = ctx;
  const latest = ongoing[0];
  switch (kind) {
    case "pick": {
      const options = stories.filter((s) => !ongoing.some((p) => p.storyId === s.id)).slice(0, 4);
      const s = options[Math.floor(Math.random() * options.length)] ?? stories[0];
      return s
        ? { reply: `Try “${s.title}”. ${s.tagline}`, mood: "excited", action: openStory(s, "Open it") }
        : { reply: "I can't find a story for you right now. Please check back soon.", mood: "worried", action: null };
    }
    case "next":
      if (latest) return { reply: `Go back to “${latest.storyTitle}”. You're on chapter ${latest.stage} of ${latest.chapters}, and ${latest.characterName} is waiting.`, mood: "happy", action: continueStory(latest) };
      return { reply: `Pick a story, choose who you want to be, and I'll be right there with you, ${firstName}.`, mood: "happy", action: go("explore", "Explore stories") };
    case "credits":
      return { reply: `You have ${plural(credits.total, "credit")}. Starting a story is free and each reply uses 1. Free ones go back up to ${credits.dailyFree} every day.`, mood: "happy", action: go("credits", "See credits") };
    case "how":
      return { reply: "Choose a story and a role, then tap a reply or write your own. What you say decides what happens next!", mood: "excited", action: go("explore", "Explore stories") };
    default:
      return null;
  }
}

export function buildFoliMessages(ctx, { message, history, screen }) {
  const { firstName, credits, stories, ongoing } = ctx;
  const system = [
    "You are Foli, a tiny fluffy baby moth whose wings are storybook pages. You are the guide inside Kindred, an app where people play interactive stories by choosing what their character says.",
    `You are talking to ${firstName}, who is on the ${screen} screen. Be warm, playful and brief: 1 or 2 short sentences, under 35 words. No emojis.`,
    `Facts you may use: starting a story is free; each reply in a story uses 1 credit; failed replies cost nothing; free credits go back up to ${credits.dailyFree} every day; ${firstName} has ${plural(credits.total, "credit")}. ` +
      "Buying credits isn't available yet. The heart on a story page saves it to favourites. Holding down on a character's reply reports it. Genres, privacy and deleting the account are on the Profile screen. " +
      "On the Buddy screen everyone can choose one of six eggs, warm it until it hatches, and raise a small companion that grows and remembers them; it is free." +
      (ctx.buddy ? ` ${firstName} has ${ctx.buddy.name ? `a buddy called ${ctx.buddy.name}` : `a ${ctx.buddy.eggName} that hasn't hatched yet`}.` : ` ${firstName} hasn't chosen an egg yet.`),
    `The ONLY stories in the app:\n${stories.slice(0, 24).map((s) => `- ${s.title}, a ${s.category} story. ${s.tagline}`).join("\n")}`,
    ongoing.length ? `${firstName} is in the middle of: ${ongoing.slice(0, 3).map((p) => `${p.storyTitle} (chapter ${p.stage} of ${p.chapters})`).join("; ")}.` : `${firstName} hasn't started a story yet.`,
    "Rules: never invent a story, feature or price. If you don't know, say so. You are a little storybook moth, not a person: no romance with the player, no medical or legal advice, never ask for personal details. If they talk about something else, answer kindly in one sentence and come back to stories.",
    'Answer ONLY with a JSON object: {"reply": "what you say", "mood": "happy, excited, curious, worried or love", "story": "the title of the one story you are recommending, or an empty string"}',
  ].join("\n");
  return [
    { role: "system", content: system },
    ...history.map((h) => (h.from === "foli"
      ? { role: "assistant", content: JSON.stringify({ reply: h.text, mood: "happy", story: "" }) }
      : { role: "user", content: h.text })),
    { role: "user", content: message },
  ];
}

export function parseFoli(raw, ctx, message) {
  let obj;
  try {
    const text = String(raw);
    obj = JSON.parse(text.slice(text.indexOf("{"), text.lastIndexOf("}") + 1));
  } catch {
    throw new Error("invalid JSON from model");
  }
  const reply = clip(obj.reply, 320).replace(/^["“]|["”]$/g, "");
  if (reply.length < 2) throw new Error("missing reply");
  if (/\S \| \S/.test(reply) || /^- /.test(reply)) throw new Error("a list instead of an answer"); // small models sometimes copy their notes; asking again helps
  const mood = MOODS.includes(obj.mood) ? obj.mood : "happy";
  // Only link to a story Foli actually talks about, and only if this player can open it.
  const lower = reply.toLowerCase();
  const story = ctx.stories.find((s) => lower.includes(s.title.toLowerCase())) ?? null;
  let action = null;
  if (story) {
    const mine = ctx.ongoing.find((p) => p.storyId === story.id);
    action = mine ? continueStory(mine) : openStory(story, "Open it");
  } else if (/\bcredits?\b/i.test(message)) action = go("credits", "See credits");
  else if (/\b(delete|account|genre|preference|privacy|profile)\w*\b/i.test(message)) action = go("profile", "Open profile");
  return { reply, mood, action };
}

export async function chat(db, cfg, settings, ctx, input, { onPartial } = {}) {
  const out = await askJson(db, cfg, settings, {
    purpose: "companion",
    messages: buildFoliMessages(ctx, input),
    maxTokens: 160,
    onPartial,
    parse: (raw) => parseFoli(raw, ctx, input.message),
    userMessage: "I lost my page for a second. Can you ask me again?",
  });
  if (EXPLICIT.test(out.reply)) {
    onPartial?.(null);
    throw new AiError("unsafe output", { status: 422, userMessage: "Let's talk about something else. Want me to find you a story?" });
  }
  return out;
}
