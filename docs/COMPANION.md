# Living Companion: hatch, grow and bond

A player chooses one of six eggs, hatches it, and raises a little creature ("the buddy") that remembers them, grows up
with them, and gets better at talking as it grows. In code this feature is called **buddy**, because
`backend/lib/companion.mjs` already belongs to Foli. Foli stays exactly as designed: it is the guide who finds the eggs.

## Decisions

| Topic | Decision | Why |
|---|---|---|
| Where it lives | A fifth tab, **Buddy**, in the middle of the bottom bar | It is a core feature, and five is the most a bottom bar should hold |
| Is the egg choice permanent? | Can be put back until it hatches. After that it's permanent, except for a deliberate "Say goodbye" in the buddy's settings | Kind to mis-taps, and the choice still means something. Said on the confirm screen |
| Hatching | Warmth from 0 to 100, kept on the server: touches (up to 40), one wish (20), story replies (up to 40), and time (fills by itself in 3 hours) | Can be done in one sitting or by coming back later. The app never has to stay open |
| Growing up | Experience makes the buddy *ready*; the player then opens an evolution moment | It never changes looks without the experience |
| Romance | The Love buddy adores love stories and is affectionate, but no buddy is ever a romantic partner | They start as babies, and players can be 13. Overrides "romantic" in the brief |
| Breaks | Nothing is ever lost. No guilt: replies are checked for it and rejected | Asked for in the brief |
| Missing payments | No shop. `companions.cosmetics` is there for later, cosmetic only | Play Billing isn't set up, and growth must never be for sale |

## Rules the server enforces

- One active buddy per player: a unique index, not just a check.
- Every reward is a row in `buddy_xp`, unique per buddy + reason + thing, so repeating a request can't pay twice.
- Rewards have a daily count, a cooldown and an overall daily limit. All are editable by the admin.
- The app never sends amounts, levels or stages. It says what happened; the server decides what it was worth.
- A "day" is the player's local day. The time zone can change once per 24 hours, so hopping zones can't reset limits.
- Hatching and evolving happen in one transaction and are safe to repeat.

## Data (migration v3)

| Table | Holds |
|---|---|
| `buddy_eggs`, `buddy_stages`, `buddy_bond_levels`, `buddy_rewards`, `buddy_activities`, `buddy_milestones`, `buddy_templates` | Content and balance, edited in the admin panel |
| `companions` | The buddy: egg, name, stage, growth, bond, warmth, time zone, running summary |
| `buddy_traits` | Six personality values, 0 to 100 |
| `buddy_xp` | Every reward given, and the activity history |
| `buddy_memories` | The journal |
| `buddy_evolutions` | Each growth moment |
| `buddy_messages` | The conversation (trimmed; older parts live in the summary) |
| `buddy_daily` | Today's moments, their content and answers |
| `buddy_visits` | Which days a buddy was seen, for retention |
| `events` | Analytics |

## How the AI is briefed

`buddyContext()` builds one short brief per message: who the buddy is (egg, species, personality), how old it is and how
it talks at that age, its strongest traits in words, the bond, the memories that match what was just said, known
preferences, a running summary, the last few messages, and where the player is in their stories. Older buddies get more
memories and longer replies; babies stay short and simple. Nothing essential is locked.

A memory is saved only if it can be found in the player's own words. The buddy is told to use only the memories listed.

## Phases

1. Artwork: eggs, then one sheet per creature (four ages, calm and joyful)
2. Database, rewards, hatching, growth, with tests
3. AI chat over the live connection, memory, daily moments, with tests
4. Admin editing and statistics, with tests
5. App: egg choice, nest, hatching
6. App: buddy home, chat, evolution, journal, daily moments, reminders
7. Stories and Foli know about the buddy
8. Check on the phone, fix, document

# Closing report (2026-12-24)

## 1. Features

- Six eggs (Love, Dream, Nature, Mystic, Sunshine, Crystal), each with its own creature in four ages. The choice can be
  undone until hatching.
- Warming the egg by touch, one wish, reading stories, or simply time. Hatching with shaking, cracks, light, first look
  and a name. It can be left and continued at any point.
- Five ages: Egg, Newly Hatched, Little Buddy (120 growth), Growing Buddy (500), Fully Grown (1400). Each step is its own
  scene that the player opens.
- A bond with levels, and milestones that are celebrated once and kept in the journal.
- Talking to the buddy live, word by word. It uses its age, character, bond and what the player really told it.
- Every day: a question, a tiny story with a choice, or a memory, plus three small games (catch, hide, breathe).
- Journal with favourites, looking back and forgetting.
- Now and then a whisper in a story when a chapter changes. It never interrupts a reply.
- An evening hello as a notification, only if switched on.
- Admin: eggs, ages, rewards, daily moments, milestones, message texts, personality instructions and statistics.

## 2. Database

Migration 3 adds the tables listed under "Data" and changes no existing one. Unique indexes stop a second active buddy
(`companions_one_active`), paying twice for one thing (`buddy_xp_once`) and storing a memory twice
(`buddy_memories_once`). The upgrade runs by itself when the server starts. Copy `backend/data/kindred.db*` first.

## 3. API

Player (signed in, own buddy only):

- `GET /v1/buddy`, `GET /v1/buddy/eggs`
- `POST /v1/buddy/egg`, `egg/return`, `egg/touch`, `egg/wish`, `hatch`, `name`, `evolve`, `care`, `goodbye`
- `GET /v1/buddy/messages`, `POST /v1/buddy/chat` (also live over `/v1/ws`)
- `GET /v1/buddy/today`, `POST /v1/buddy/today/:id/open`, `today/:id/finish`
- `GET /v1/buddy/memories`, `POST memories/:id/favorite`, `memories/:id/revisit`, `DELETE memories/:id`

Admin: `GET /admin/api/buddy/stats`, `GET/POST/PUT /admin/api/buddy/:id`, `POST /admin/api/buddy-remove/:id`.

Changed: live chat messages carry `reset` (with `again` when the same answer is being retried), explained in
`backend/README.md`.

## 4. AI

- The same local model as the stories, with the same fallback. No new key or service.
- One brief per message, described under "How the AI is briefed". It is never sent to the app.
- Input and output pass the app's safety rules at every age. Replies with guilt, romance or invented shared past are
  thrown away and asked for again. If no good reply comes, nothing is charged and nothing is stored.
- Daily moments have written texts for when the model is unavailable.

## 5. Assets

Nothing further is needed. In the app: 132 pictures of eggs and buddies (`res/drawable-nodpi`) and 23 sounds
(`res/raw`). The picture sheets were made with ChatGPT for this app; `android/art/buddies/` holds them together with the
scripts that cut them (`build.py`) and make the sounds (`sounds.py`).

## 6. Tests

82 of 82 backend tests pass, 32 of them for buddies. 65 of 65 Android unit tests pass.

| Asked for | How it was checked |
|---|---|
| 1, 2. Every egg can be chosen and gives its own creature | Backend test; all six watched on a device |
| 3. Hatching from start to end | Backend tests; watched for all six |
| 4. Progress survives a restart | By hand: app closed and opened, server restarted |
| 5, 6. Growth is counted right and can't be repeated for more | Backend tests with limits, cooldowns, repeats and invented numbers |
| 7, 8. Ages unlock in order, scenes work | Backend test; growing to ages 3, 4 and 5 watched on the emulator with the nature buddy |
| 9, 10. The AI gets the right brief and stays in character | Backend tests of the brief and the reply checks; by hand with llama3.2:3b |
| 11. Memories | Backend tests: only the player's own words, found again, forgotten |
| 12. Daily moments and time zones | Backend tests |
| 13. Several devices | Everything is kept on the server; tested with simultaneous requests, not with two real phones |
| 14. Nobody reaches another player's buddy | Backend test |
| 15. The rest of the app still works | Full test suites, and by hand (`AUDIT.md`) |
| 16. Small and large screens | Emulator, 720×1280 with 130 % text and 1600×2400 |
| 17. Errors, loading, no connection | Emulator: offline, slow line, server restart |

## 7. Limits

- No shop. `companions.cosmetics` is prepared for looks only.
- The evening hello isn't planned again after the phone restarts, until the app is opened.
- How well a buddy talks depends on the small local model. It is sometimes plain or repeats itself.
- Return rates after 1, 7 and 30 days are counted, but there are no real players yet to show numbers for.
