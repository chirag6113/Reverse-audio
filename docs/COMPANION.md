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
