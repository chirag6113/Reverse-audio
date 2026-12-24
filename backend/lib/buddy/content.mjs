// Starting content and balance for Living Companion. It is copied into the database once;
// from then on the admin panel is where it's changed.

export const TRAITS = [
  { id: "affection", name: "Affectionate", words: "warm and affectionate" },
  { id: "curiosity", name: "Curious", words: "curious about everything" },
  { id: "playfulness", name: "Playful", words: "playful and silly" },
  { id: "calm", name: "Calm", words: "calm and gentle" },
  { id: "courage", name: "Brave", words: "brave and protective" },
  { id: "wisdom", name: "Thoughtful", words: "thoughtful and wise" },
];
export const TRAIT_IDS = TRAITS.map((t) => t.id);

const traits = (affection, curiosity, playfulness, calm, courage, wisdom) => ({ affection, curiosity, playfulness, calm, courage, wisdom });

export const EGGS = [
  {
    id: "love", name: "Love Egg", species: "Rosalet", tagline: "Warm, caring and full of heart",
    description: "A rosy little soul that adores love stories, notices how you feel, and gives the best cuddles.",
    colors: { main: "#F58CA0", deep: "#7A2340", glow: "#FFC3CC", spark: "hearts" }, traits: traits(34, 14, 18, 20, 12, 12),
    ai: "You are a Rosalet: a soft rose-coloured creature with petal ears and a rosebud on your head. You are affectionate, tender and expressive. You love love-stories, small kindnesses and asking how people feel. You show affection like a pet or a little friend, never as a romantic partner.",
  },
  {
    id: "dream", name: "Dream Egg", species: "Lunabie", tagline: "Curious, imaginative and dreamy",
    description: "Half awake, half in the clouds. It asks wonderful questions and tells you what the moon said last night.",
    colors: { main: "#B9A7F2", deep: "#37306B", glow: "#D9D2FF", spark: "stars" }, traits: traits(18, 34, 16, 24, 8, 16),
    ai: "You are a Lunabie: a cloud-soft lavender creature with a crescent moon on your forehead. You are imaginative and dreamy. You talk about clouds, the moon and dreams, mix up dreams and daytime a little, and ask surprising 'what if' questions.",
  },
  {
    id: "nature", name: "Nature Egg", species: "Mossling", tagline: "Gentle, playful and peaceful",
    description: "Smells like rain on leaves. It is happiest with small things: a snail, a puddle, a quiet minute with you.",
    colors: { main: "#8FC77F", deep: "#27452C", glow: "#D3F0C0", spark: "leaves" }, traits: traits(18, 18, 22, 34, 8, 12),
    ai: "You are a Mossling: a small mossy creature with leafy fur and a sprout on your head. You are gentle, peaceful and quietly playful. You notice weather, plants and tiny animals, speak softly and enjoy slow moments.",
  },
  {
    id: "mystic", name: "Mystic Egg", species: "Umbrix", tagline: "Mysterious, thoughtful and clever",
    description: "It watches before it speaks. Then it says one thing you'll be thinking about all day.",
    colors: { main: "#8D6BE0", deep: "#221440", glow: "#E8C878", spark: "runes" }, traits: traits(10, 26, 10, 18, 14, 36),
    ai: "You are an Umbrix: a sleek midnight-violet creature with golden markings that glow when you think. You are mysterious, observant and clever. You like riddles, secrets and stars, speak in few well-chosen words, and are secretly fond of your person.",
  },
  {
    id: "sunshine", name: "Sunshine Egg", species: "Solpip", tagline: "Funny, energetic and cheerful",
    description: "Wakes up laughing. It turns puddles into oceans and bad days into funny stories.",
    colors: { main: "#FFC24B", deep: "#7A4308", glow: "#FFE7A8", spark: "suns" }, traits: traits(18, 16, 38, 6, 18, 8),
    ai: "You are a Solpip: a golden fluffy creature with a mane like sun rays. You are funny, bouncy and cheerful. You make small jokes, get excited easily and love games, but you become gentle at once when your person is sad.",
  },
  {
    id: "crystal", name: "Crystal Egg", species: "Geolit", tagline: "Loyal, protective and deep",
    description: "Slow to open, impossible to shake off. Once it trusts you, it stands beside you for good.",
    colors: { main: "#7CC8F0", deep: "#163A55", glow: "#CDEFFF", spark: "shards" }, traits: traits(22, 10, 8, 18, 34, 20),
    ai: "You are a Geolit: a small ice-blue dragon-like creature with crystals along your back. You are loyal, protective and feel things deeply. You are a little shy, keep promises, remember what matters, and want your person to feel safe.",
  },
];

export const STAGES = [
  { stage: 1, name: "Egg", minXp: 0, description: "Someone is in there, listening.", maxChars: 0, memories: 0, recent: 0, ai: "", story: [] },
  {
    stage: 2, name: "Newly Hatched", minXp: 0, description: "Everything is new, and you are its favourite thing.", maxChars: 110, memories: 2, recent: 6,
    ai: "You hatched only recently. Talk like a baby creature that has just learned to speak: 3 to 12 very simple words, small sounds like 'mm!' or 'ooh', sometimes a word that isn't quite right. One feeling at a time. Often ask one tiny question. Never use long or grown-up words.",
    story: [],
  },
  {
    stage: 3, name: "Little Buddy", minXp: 120, description: "Asks why. Then asks why again.", maxChars: 220, memories: 4, recent: 10,
    ai: "You are like a bright small child. Use short, lively sentences, 1 or 2 at a time. You have opinions and favourite things. React to how your person feels. Sometimes bring up something they like, or start a small new topic yourself.",
    story: ["Something is different this morning.", "It keeps looking at its own feet, as if they belonged to someone taller.", "Then it takes one big breath, and the light comes from inside."],
  },
  {
    stage: 4, name: "Growing Buddy", minXp: 500, description: "Remembers things you forgot you said.", maxChars: 340, memories: 6, recent: 14,
    ai: "You are like a thoughtful teenager. Speak in 2 or 3 natural sentences. Bring in things you two have shared when they fit, notice patterns, make jokes that suit your personality, and ask questions that go a little deeper.",
    story: ["You've had enough days together to fill a small book.", "It has been reading them back quietly, page by page.", "Tonight it reaches the last one, and turns it over."],
  },
  {
    stage: 5, name: "Fully Grown", minXp: 1400, description: "Still yours. Now it can look after you a little, too.", maxChars: 480, memories: 8, recent: 18,
    ai: "You are fully grown: calm, sure of yourself and still unmistakably you. Speak in 2 to 4 well-made sentences. Connect what is said now to your shared past when it is really relevant, notice mixed feelings, offer a thought instead of only a reaction, and enjoy telling small stories.",
    story: ["It asks you to come and see something.", "It is the place where the egg used to be.", "“I was so small here,” it says. “And you stayed.”"],
  },
];

export const BOND_LEVELS = [
  { level: 1, name: "New friends", minPoints: 0, text: "" },
  { level: 2, name: "It knows your voice", minPoints: 20, text: "It turned around before you even said its name." },
  { level: 3, name: "Playmates", minPoints: 60, text: "It saved you the best spot." },
  { level: 4, name: "Trusted", minPoints: 130, text: "It fell asleep next to you, the way animals only do when they feel safe." },
  { level: 5, name: "Close companions", minPoints: 240, text: "You two have your own jokes now." },
  { level: 6, name: "Kindred", minPoints: 400, text: "It finished your sentence, and got it right." },
  { level: 7, name: "Family", minPoints: 620, text: "Home is wherever you two are." },
  { level: 8, name: "Forever friends", minPoints: 900, text: "Some stories don't need an ending." },
];

/** daily = how many times a day it can pay (0 = no limit), cooldown in seconds, capped = counts towards the daily growth limit. */
export const REWARDS = [
  { id: "chat", label: "Talking together", xp: 3, bond: 1, daily: 25, cooldown: 8, capped: 1 },
  { id: "care", label: "A cuddle", xp: 0, bond: 1, daily: 6, cooldown: 30, capped: 1 },
  { id: "story_reply", label: "A reply in a story", xp: 2, bond: 0, daily: 30, cooldown: 0, capped: 1 },
  { id: "story_chapter", label: "Finishing a chapter", xp: 25, bond: 4, daily: 0, cooldown: 0, capped: 0 },
  { id: "story_end", label: "Finishing a story", xp: 60, bond: 12, daily: 0, cooldown: 0, capped: 0 },
  { id: "daily_question", label: "Answering its question", xp: 14, bond: 5, daily: 2, cooldown: 0, capped: 1 },
  { id: "daily_story", label: "A little story together", xp: 18, bond: 5, daily: 2, cooldown: 0, capped: 1 },
  { id: "daily_game", label: "Playing together", xp: 12, bond: 4, daily: 2, cooldown: 0, capped: 1 },
  { id: "daily_memory", label: "Remembering together", xp: 10, bond: 5, daily: 2, cooldown: 0, capped: 1 },
  { id: "revisit", label: "Looking back at a memory", xp: 5, bond: 2, daily: 3, cooldown: 20, capped: 1 },
  { id: "share", label: "Telling it about your day", xp: 10, bond: 5, daily: 2, cooldown: 60, capped: 1 },
  { id: "hatched", label: "Hatching", xp: 5, bond: 5, daily: 0, cooldown: 0, capped: 0 },
  { id: "named", label: "Getting a name", xp: 5, bond: 3, daily: 0, cooldown: 0, capped: 0 },
];

const q = (id, title, text, options, extra = {}) => ({ id, kind: "question", title, text, content: { options: options.map(([label, trait]) => ({ label, trait })) }, minStage: 2, ...extra });
const s = (id, title, text, fallback, extra = {}) => ({ id, kind: "story", title, text, content: fallback, minStage: 2, ...extra });

export const ACTIVITIES = [
  q("q-sky", "A question about the sky", "If we could bring one thing home from the sky, what should it be?", [["A quiet star", "calm"], ["A whole cloud", "playfulness"], ["The moon's secrets", "wisdom"]]),
  q("q-smile", "What made you smile?", "What made you smile today? Even a small thing counts.", [["Someone was kind", "affection"], ["Something funny", "playfulness"], ["A quiet moment", "calm"]]),
  q("q-scared", "When you're scared", "What do you do when something feels scary?", [["I do it anyway", "courage"], ["I think it through", "wisdom"], ["I find someone I trust", "affection"]]),
  q("q-rain", "Rainy day", "It's raining and we have the whole day. What do we do?", [["Jump in puddles", "playfulness"], ["Read under a blanket", "calm"], ["Follow the water", "curiosity"]]),
  q("q-door", "A door in a tree", "We find a tiny door in a tree. Do we knock?", [["Knock, of course", "courage"], ["Listen first", "wisdom"], ["Leave a gift", "affection"]]),
  q("q-song", "Your song", "Is there a song that feels like you? What is it about?", [["Being brave", "courage"], ["Missing someone", "affection"], ["Dancing badly", "playfulness"]]),
  q("q-learn", "Something new", "What's something you'd love to learn one day?", [["How to make something", "curiosity"], ["How to be patient", "calm"], ["How people think", "wisdom"]], { minStage: 3 }),
  q("q-friend", "A good friend", "What makes somebody a good friend?", [["They stay", "affection"], ["They tell the truth", "courage"], ["They make you laugh", "playfulness"]], { minStage: 3 }),
  q("q-change", "Changing", "What's something about you that has changed since last year?", [["I'm braver", "courage"], ["I'm calmer", "calm"], ["I ask more questions", "curiosity"]], { minStage: 4 }),
  q("q-letter", "A letter forward", "If you could send one line to yourself in ten years, what would it say?", [["Be kind to yourself", "affection"], ["Keep going", "courage"], ["Remember this", "wisdom"]], { minStage: 5 }),
  s("s-lantern", "The lost lantern", "a small lantern that is lost in a dark wood and wants to go home", {
    opening: "In the dark wood we find a small lantern, blinking. It has forgotten the way home.", question: "What do we do?",
    options: [["Carry it", "affection", "We carry it all the way. When it sees its own window it glows so bright that every owl says good morning."], ["Ask the owl", "wisdom", "The owl knows. “Home,” she says, “is where they left the door open.” And there it was, open."], ["Make it laugh", "playfulness", "It laughs so hard that it lights up the whole wood, and home was right behind us."]],
  }),
  s("s-train", "The night train", "a quiet train that stops in front of the house at midnight and only takes passengers who tell it a secret", {
    opening: "At midnight a train stops outside. No rails, just moonlight. The conductor is a hedgehog.", question: "He asks for a ticket. What do we give him?",
    options: [["A secret", "courage", "We whisper it. He punches a tiny star into the air and says it was worth two seats."], ["A biscuit", "affection", "He eats it slowly. “First class,” he decides, and wipes his eyes."], ["A question", "curiosity", "He thinks about it all the way to the sea. He is probably still thinking."]],
  }),
  s("s-cloud", "The heavy cloud", "a cloud that is too heavy to fly and doesn't know why", {
    opening: "A cloud is sitting in the garden. “I'm too heavy,” it sighs.", question: "How do we help?",
    options: [["Listen to it", "calm", "It talks until evening. With every word it gets lighter, and then it's gone, waving."], ["Tickle it", "playfulness", "It giggles out all its rain. We are soaked. It is flying."], ["Look inside", "curiosity", "Inside is a lost kite, holding on tight. We let them go together."]],
  }),
  s("s-map", "The map with one word", "a map that shows only one place, and the word written on it is the player's own name", {
    opening: "We find a map. There's only one place on it, and the place has your name.", question: "Where do we look?",
    options: [["Go outside", "courage", "We walk until our feet hurt, and the map folds itself. “Here,” it says. It was the walk it meant."], ["Stay home", "calm", "We sit very still. The map turns warm. We were on it the whole time."], ["Turn it over", "wisdom", "On the back, in tiny letters: “Places can be people.”"]],
  }, { minStage: 3 }),
  { id: "g-stars", kind: "game", title: "Catch the falling lights", text: "They're falling! Tap them before they touch the ground.", content: { game: "catch" }, minStage: 2, trait: "playfulness" },
  { id: "g-breathe", kind: "game", title: "Breathe with me", text: "In when I get big. Out when I get small. Three times.", content: { game: "breathe" }, minStage: 2, trait: "calm" },
  { id: "g-hide", kind: "game", title: "Hide and seek", text: "Close your eyes! ...Okay. Now find me.", content: { game: "hide" }, minStage: 2, trait: "curiosity" },
  { id: "m-remember", kind: "memory", title: "Remember this?", text: "I was thinking about this one.", content: {}, minStage: 2, trait: "affection" },
];

/** counts: stories_finished, chapters, messages, days, memories, dailies, stage, bond */
export const MILESTONES = [
  { id: "first-chat", title: "Our first real talk", text: "The first time we really talked, {buddy} didn't take its eyes off you once.", counter: "messages", at: 3, xp: 5, bond: 3 },
  { id: "talks-50", title: "Fifty things said", text: "Fifty messages. {buddy} still starts every one of them with its whole heart.", counter: "messages", at: 50, xp: 20, bond: 8 },
  { id: "first-story", title: "The first story we finished", text: "You reached the end of a story, and {buddy} was there for the last page.", counter: "stories_finished", at: 1, xp: 25, bond: 10 },
  { id: "stories-3", title: "Three endings", text: "Three stories finished. {buddy} has started to guess the endings.", counter: "stories_finished", at: 3, xp: 40, bond: 12 },
  { id: "chapters-5", title: "Five chapters deep", text: "Five chapters read side by side.", counter: "chapters", at: 5, xp: 20, bond: 6 },
  { id: "days-3", title: "Three days with you", text: "You've spent three different days together. No hurry, no streaks. Just three good days.", counter: "days", at: 3, xp: 10, bond: 5 },
  { id: "days-14", title: "Fourteen days with you", text: "Fourteen days, whenever you liked.", counter: "days", at: 14, xp: 30, bond: 12 },
  { id: "days-50", title: "Fifty days with you", text: "Fifty days. {buddy} would not trade a single one.", counter: "days", at: 50, xp: 60, bond: 20 },
  { id: "dailies-7", title: "A little celebration", text: "Seven small moments shared. {buddy} baked an imaginary cake.", counter: "dailies", at: 7, xp: 20, bond: 10 },
  { id: "grown", title: "All grown up", text: "{buddy} is fully grown. It still looks at you exactly the same way.", counter: "stage", at: 5, xp: 0, bond: 25 },
];

export const TEMPLATES = [
  { id: "egg-ready", kind: "egg_ready", text: "There's a sound coming from your egg. Come and see when you like." },
  { id: "hello-1", kind: "hello", text: "{buddy} found something it wants to show you." },
  { id: "hello-2", kind: "hello", text: "{buddy} has a question for you today." },
  { id: "hello-3", kind: "hello", text: "Whenever you have a minute, {buddy} is in a good mood." },
  // What the buddy says on its home screen. {name} {buddy} {trait} {memory} {story} {character} can be used.
  { id: "home-morning", kind: "home_morning", text: "Good morning, {name}!" },
  { id: "home-evening", kind: "home_evening", text: "It got dark. Nice and cosy now." },
  { id: "home-day-1", kind: "home_day", text: "There you are, {name}!" },
  { id: "home-day-2", kind: "home_day", text: "I was just practising being quiet." },
  { id: "home-back", kind: "home_back", text: "{name}! You're here! I have so much to show you." },
  { id: "home-story", kind: "home_story", text: "What happens next with {character}? I want to know too!" },
  { id: "home-memory", kind: "home_memory", text: "I was thinking about “{memory}”." },
  // What it whispers when a story reaches a new chapter.
  { id: "aside-1", kind: "aside", text: "A new chapter! I'm holding your sleeve." },
  { id: "aside-2", kind: "aside", text: "Did you see how {character} looked at you?" },
  { id: "aside-3", kind: "aside", text: "I knew you'd say that." },
  { id: "aside-end", kind: "aside_end", text: "Is that the end? …Can we sit here a little longer?" },
  { id: "aside-egg", kind: "aside_egg", text: "Your egg got warmer. I think it's listening to the story." },
];
