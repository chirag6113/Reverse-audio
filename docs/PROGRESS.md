# Progress

Running log so a new session can pick up where the last one stopped.

## Direction

**The proposals are the spec** (`Proposal_1_App_Concept_and_Business.pdf`, `Proposal_2_Detailed_App_and_Technical.pdf`,
given by the user on 2026-12-22): an AI interactive-story app. The player picks a story, picks a role and a name, and
each turn gets a short scene, the character's line, 2–3 suggested replies or their own reply. This replaced the Stage 1
"memory notebook" chat direction in `docs/PRODUCT.md`, which is kept for history only.
The user asked to build without stopping for approval between stages.

## Done (2026-12-23)

| Part | Where | State |
|---|---|---|
| Story backend | `backend/` | Committed. Onboarding with age rules (under 13 refused, 18+ stories hidden and blocked on the server), home/explore/story/favourites, playthroughs, credits (free daily + saved, charged only after a good reply, in a transaction), reports, account deletion, rolling summary memory. 27 tests pass. |
| Story AI | `backend/lib/ai.mjs` | Committed. Local Ollama (`llama3.2:3b`) first, OpenAI fallback only on technical failure and only if `OPENAI_API_KEY` is set. Structured JSON checked on the server; chapters can't advance faster than `min_turns_per_chapter`. Keyword moderation on input and output; crisis message for self-harm. |
| Android app | `android/` | Committed (d9cf624). Onboarding, Home, Explore, Story details + role picker, Roleplay, My stories, Profile (preferences, privacy, delete account), Credits. 4 unit tests pass. Run on the Vivo phone; screenshots in `android/screenshots/v2/`. |
| Admin panel | `backend/admin/` | Committed (1909e77). Overview, Stories + editor, Categories, Users (credit adjustments), Reports (bulk), Story analytics, AI usage, Settings. Checked in a browser against a copy of the data. |

## Foli and live chat (2026-12-23, branch `c.p.a.i/companion-mascot`)

| Part | Where | State |
|---|---|---|
| Foli, the floating guide | `android/.../ui/foli/`, `android/art/foli/` | Animated 3D-style moth: greets, gives a tour, reacts to what you do, gives tips per screen, sleeps when left alone, can be dragged or switched off. |
| Foli's hints and chat | `backend/lib/companion.mjs` | Tips and quick answers from data; free chat through the local model, 40 messages a day (admin setting). |
| Live chat over WebSocket | `backend/lib/live.mjs`, `android/.../data/LiveSocket.kt`, `ChatRepository.kt` | Story and Foli chats stream word by word, reconnect by themselves, and fall back to HTTP. |

Tests: 45 backend, 16 Android. On the Vivo phone: sign-up, tour, hearting, story start, streaming replies, a server cut
mid-reply with retry, "different reply", chapter 2 celebration, Foli chat, hiding Foli, empty search, large text,
animations off, account deletion. 0 janky frames in a 5-second sample with Foli moving.

Not checked: turning Foli by physically tilting the phone, phones older than Android 13 (simpler 3D), TalkBack by ear,
and a story played to its real ending (the ending reaction is only covered by a unit test).

## Living companion (2026-12-24, branch `c.p.a.i/living-companion`)

| Part | Where | State |
|---|---|---|
| Buddies: hatch, grow, talk, remember | `backend/lib/buddy/`, `android/.../ui/buddy/`, `android/art/buddies/` | Done. Decisions, API, tests and limits in `docs/COMPANION.md`. |
| Admin for buddies | `backend/lib/buddy/admin.mjs`, `backend/admin/panel-buddy.js` | Done. |
| Animation and screen audit | whole app | Done, final build measured on the phone. Report and rules for new screens in `docs/AUDIT.md`. |
| Portrait only | `AndroidManifest.xml` | Done. |
| Foli and the buddy on one page | `ui/foli/FoliGuide.kt`, `FoliOverlay.kt`, `ui/home/Home.kt` | Done. A part of a page that Foli's bubble must not cover gets `Modifier.foliKeepsClear()`. |
| Foli and the buddy greet each other, play, cuddle and fall asleep together | `ui/foli/Duo.kt`, `FoliViewModel.kt`, `ui/buddy/BuddyCards.kt` | Done, watched on an emulator (Android 16, the phone's screen size). Not yet on the phone, which was locked. How it works: `docs/DESIGN.md`, "Two characters on one page". |
| Twelve new stories, each with its own character | `backend/lib/stories.mjs` (`MORE_STORIES`), `backend/public/characters/` | Done. 20 stories now, every category has at least one. Existing databases get them once, by themselves; stories an admin edited or deleted are left alone. |
| No romance for players under 18 | `buildTurnMessages` in `backend/lib/ai.mjs` | Done. 18+ stories were already hidden from them; now the AI is also told so in the open ones. |
| Admin panel, new look | `backend/admin/` | Done. Overview with a 14-day chart, most played stories, open reports; stories as covers or list; grouped menu; works on a phone. |

Tests: 82 backend, 65 Android.

**Before using it with the real data:** stop the server, copy `backend/data/kindred.db*`, start it again. It adds the
buddy tables and the new stories by itself. The new app needs the new server.

## Tested how

- Backend: `npm test` in `backend/` (node:test, fake model servers).
- Real model: played 2 stories × 4 turns against llama3.2:3b. Replies ~2.3–2.7 s on this PC.
- Android: `gradlew :app:testDebugUnitTest :app:assembleDebug`, then onboarding → story → suggested reply → own reply on the phone.
- Admin: created a story (server rejected a missing field with a clear message), saved, uploaded an image (SVG refused), deleted it, resolved a report, adjusted credits, rejected an out-of-range setting.

## Not done / known weaknesses (honest list)

- **Purchases and subscriptions**: no Google Play Billing. The Credits screen says buying isn't live. Needs a Play Console app, products and a service account for server-side receipt checks.
- **Rewarded ads**: no AdMob. Settings are stored but marked "not live". Needs AdMob and server-side reward verification (can't reach a localhost server).
- **Firebase Analytics / Crashlytics**: not added (needs `google-services.json`).
- **Purchase / subscription / ad reports in admin**: not built, because there's no purchase data to report on.
- **Database**: SQLite (`node:sqlite`), not PostgreSQL.
- **Moderation**: keyword rules only; no moderation model.
- **Small-model quality**: llama3.2:3b sometimes writes a suggestion in the character's voice instead of the player's, and the first attempt sometimes loops ("token repeat limit") — the retry usually succeeds, adding ~10 s. A bigger local model would fix both.
- **Not deployed**: runs on this PC; the phone reaches it through `adb reverse`. A real server needs HTTPS and a public host.
- **Languages**: English only.

## How to run

On a new PC, or for a new empty database: follow [`SETUP.md`](../SETUP.md). On this one:

1. `ollama serve` (with `llama3.2:3b` pulled).
2. `cd backend && npm start` (port 8787). First time only: `npm install`, then `npm run setup-admin` to create the admin account — choose your own password.
3. Admin panel: http://127.0.0.1:8787/admin
4. Phone: `adb reverse tcp:8787 tcp:8787`, then install `android/app/build/outputs/apk/debug/app-debug.apk`.

## Environment notes

- Ollama 0.40.24 with `llama3.2:3b` on the dev PC.
- JDK 17 at `C:/Users/Admin/.jdks/ms-17.0.17`; Gradle 8.11.1 wrapper.
- gstack 1.113.1.0 installed globally (`~/.claude/skills/gstack`) with its two default hooks; settings backup at `~/.claude/settings.json.bak-before-gstack`.
