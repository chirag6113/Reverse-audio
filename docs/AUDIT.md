# Animation, UI and rendering audit

2026-12-24, branch `c.p.a.i/living-companion`, commits `8a19eba` to the end of the branch.

**Goal:** every screen and animation is steady, starting with the blinking eyes and the flash in the chat.
**Proof:** screen recordings read frame by frame, frame timings, and the test suites.
**Not allowed to change:** approved artwork, story content, the server's rules, players' saved data.

Two devices were used. They are not mixed up below:

- **Phone:** Vivo V2152, Android 13, 720×1600, 60 Hz. Debug and release builds, both measured (part E).
- **Emulator:** Android 16 image, 720×1600 at 300 dpi, plus a small and a large size. Its virtual graphics card draws
  about 20 frames a second even when nothing happens, so its frame rate says nothing about the app and isn't reported.

## Inventory

| Area | Screens and parts |
|---|---|
| Start | Start screen, Welcome, name, birthday, genres |
| Main tabs | Home, Explore (search, filters), Buddy, My stories (tabs), Profile |
| Story | Story page, role sheet, story chat, chapter and ending, report, crisis help, out of credits |
| Buddy | Egg choice, nest (touch, wish), hatching, naming, buddy home, chat, evolution, journal, question / tiny story / memory of the day, three games, settings, goodbye, reminders |
| Foli | Floating guide, bubbles, tour, chat, six poses |
| Moving things | Blinking, faces, breathing, looking, hopping, talking, wings, egg shake and cracks, particles, confetti, rewards, progress bars, typing dots, streamed text, page changes, tab bar, sheets, dialogs, pictures fading in |

## A–C. Bugs, causes and fixes

### The two critical ones

| Bug | Root cause | Fix |
|---|---|---|
| **Eyes stutter or show a ghost when they close and open** (Foli and every buddy) | A new expression was cross-faded over the old one with the eyes open, so for a moment four half-transparent eyes were on screen. A change that arrived in the middle of a blink also restarted the eyelids from another position. | One eyelid clock per character (`Blinker` in `ui/components/Eyes.kt`) that nothing else can interrupt. A new face or pose waits until the lids are shut, is swapped there, and the lids open again from exactly where they are. |
| **Chat flashes when an AI reply appears** (story, buddy and Foli chats) | The reply being written and the saved reply were two different list items: at the end one was removed and another inserted. The list was also scrolled to the end after every piece of text, one frame late. When the server retried an answer, the text was emptied first. | One shared list (`ChatColumn` in `ui/components/Chat.kt`), laid out from the bottom, so growing text needs no scrolling. A message keeps the same key from sending to saved. The server now says whether text is being retried or withdrawn (`reset.again`), so the old words stay until new ones arrive. |

### Found on the way

| Where | Bug | Cause | Fix |
|---|---|---|---|
| Every page with a character | One small moving character redrew the whole screen 60 times a second | A Compose Canvas that reads a changing value records the full window again, and a turning layer doesn't tell Android where it ends | `LiveCanvas` and `Modifier.patch()` in `ui/components/Patch.kt`: only the character's own area is drawn again |
| Page changes | Old page visible through the new one, tab bar jumping, double taps opening a page twice | Default cross-fade, bar inside each page | Own transitions, one bar that slides, guard against double taps (`ui/nav/NavGraph.kt`) |
| All loading pages | Spinner flashed for a few milliseconds, content popped in | Spinner shown at once, no transition | Spinner only after 280 ms, content fades in (`LoadingState`, `Loaded`) |
| Story page | Blank page before the story appeared | Waited for the server although Home already knew the story | Opens at once with what is known, details follow |
| App start | Start screen in another colour, then an empty page | Theme background differed; the first frame was drawn before the app knew who is signed in | Same colour in light and dark, start screen stays until the first real page is ready |
| Bubbles and cards fading in | Shadow cut off to a grey box for a moment | A see-through layer ends at its own edges | `Modifier.spill` gives the shadow room |
| Typed text (hints, buddies) | Words jumped to the next line while being typed | Text grew letter by letter, so lines broke again | The full text is laid out at once and uncovered |
| Hatching | Open shell lost its shadow | Shadow belonged to the closed egg only | Shell halves keep it |
| Evolution | Seconds of nothing before growing started | Animation waited for the server's answer | Starts at once, the result joins in |
| Games | Buddy stood in the air; the end replaced the page abruptly | Each game placed the buddy itself | Shared floor, each game ends on its own page |
| Catch game | Pale green lights on a pale green page could hardly be seen; glow cut off at the edges | Bright colour made for the dark theme | Deep colour on the light theme, bright on the dark one, full width |
| Hide game | At the start the buddy stood there without the eggs; a grown one's antlers always stuck out above its egg | The eggs were still loading; its resting place was made for a small buddy | Eggs are loaded while it explains the game, and it ducks while hidden |
| Foli's tour | Kept talking about a page the player had left | Steps didn't look at the open page | The tour follows the player |
| Dark covers | Black clock on a dark picture | Status icons followed the theme only | White while a dark picture is behind them |
| Tiny stories | Ending could be half a sentence ("and make a cozy bed…") | The model continued the option instead of writing a sentence | Clearer instruction, and the server completes it |
| Unsent message | Disappeared from the buddy chat when the connection failed | Only kept in the retry button | Stays in the chat above "Try again" |
| Small screens, large text | Reply ideas covered the chat, buttons broke their words, tab labels wrapped | Fixed heights and rows | Ideas scroll by themselves, buttons stack, tab labels stop growing at 110 % |
| First run | Button moved between steps, last row of choices cut off, picture gap, hard cut into Home | Steps laid out separately | Same place for every button, soft edge, fade into Home |
| Birthday dialog | "Select date" and "Entered date" as titles | Library defaults | "Your birthday", "Type the date" |
| Question of the day | Own answer could not be sent: the button was hidden behind the keyboard | Not scrolled into view, no Send key | Page follows, keyboard sends |
| Memory of the day | If the player had deleted that memory, the page was empty and ended in an error | The day's choice was never looked at again | The server picks another memory, or drops the item; the app reloads the list |
| Out of credits | Top of the chat still showed the old number | Only the sheet used the server's answer | The number is corrected too |
| New chapter | Foli's bubble covered the buddy's whisper | Both spoke at once | Foli throws confetti and stays quiet when the buddy speaks |
| Milestones | When two were reached together, "Lovely" did nothing: the first card stayed and swallowed the taps. The tab bar was still lit under it | The card remembered the first milestone for ever; it was drawn inside the page | Own window, each card follows the last, Back closes it |
| New bond level | Reached through a milestone it was never celebrated | Only rewards for single actions reported the level | The server reports it along with the milestone |
| Turning the phone | App rotated | Not locked | Portrait only |
| Sending a message of several lines (3 chats) | The conversation dropped 45 pixels for one frame, then slid up | The emptied text field shrank in one step, and the chat hangs on its upper edge | `Modifier.shrinksSoftly()`: the field gives its space back gradually |
| Home, with a buddy | Foli's bubble lay over the buddy's card | The bubble only looked for room above Foli | It goes beside Foli and under the card (`Modifier.foliKeepsClear()`), and the tip is one short line from both |
| Foli's tour, with a buddy or an egg | Told the player to pick an egg | The text didn't know about the buddy | Three texts: buddy (by name), egg, nobody yet |
| Foli's chat | Now and then read out a line of its notes ("Title, Title, Mystery") once there were twenty stories | The small model copied the table it was given | Stories are given as sentences; a copied list is asked for again |

## D. Animation audit

"Checked" means: recorded, read frame by frame, left and reopened. The device is named.

| Animation | State | Checked on |
|---|---|---|
| Blinking, sleepy eyes, change of face, change of pose | Fixed | Phone and emulator |
| Breathing, looking, hopping, talking mouth, wings | Runs steadily, stops in the background | Phone and emulator |
| Streaming text, typing dots, message appearing (3 chats) | Fixed | Phone and emulator (all) |
| Foli and the buddy together: Home, tour, story whisper | Fixed | Phone |
| Chapter confetti, buddy's whisper | Fixed | Emulator |
| Hatching: love, dream, mystic, sunshine, crystal | Fixed | Emulator |
| Hatching: nature | Works, hatched before the last changes | Phone |
| Growing up (Newly Hatched to Little Buddy) | Fixed | Emulator |
| Growing up to Growing Buddy and Fully Grown | Fine, watched with the nature buddy | Emulator |
| Milestone cards, several in a row | Fixed | Emulator |
| Breathe, hide and catch games | Fixed | Emulator |
| Page changes, tab bar, back, double taps | Fixed | Emulator |
| Role sheet, credits sheet, all dialogs | Fine | Emulator |
| Pictures fading in, also on a slow line | Fine | Emulator |
| Progress bars (first run, growth, bond) | Fixed (first run) | Emulator |
| Foli's tour, hints, reactions | Fixed | Emulator |
| Everything with "remove animations" on | Appears at once and works | Emulator |

## E. Performance

Measured on the phone. Its display runs at 60 Hz, so about 60 frames a second is the most it can show. A "gap" is a
pause of more than 25 ms between two frames, out of the 119 gaps between the last 120 frames.

| | Debug build | Release build |
|---|---|---|
| Cold start | 2.4 to 2.5 s (the first one 2.8 s) | 1.63 to 1.70 s, five starts |
| At rest: Home, Explore, Buddy, My stories | 60.8 frames/s, 0 gaps | 60.8 frames/s, 0 gaps |
| Scrolling Home fast | 50.2 frames/s, 14 gaps | 58.3 frames/s, 3 gaps |
| Story chat during five replies, with a new chapter and confetti | – | 58.8 to 60.8 frames/s, 0 to 2 gaps |
| Buddy chat during three replies | – | 60.3 to 60.8 frames/s, 0 to 1 gap |
| Memory | 238 MB | 203 MB |

The release build was signed with the debug key for this. After these numbers only Home's picture height, where Foli's
bubble stands and texts were changed; the frame rates were not measured again.

Earlier numbers from the same phone, debug build, before the last page and screen fixes:

| | Before the audit | After the redraw and chat fixes |
|---|---|---|
| Story chat during a reply | visible flashes | 60.8 frames/s, 0 of 119 gaps over 25 ms, no flash in the recordings |
| Buddy page | – | 60.8 frames/s, 0 of 119 gaps over 25 ms |
| Graphics time per frame (median), Home | 12 ms | 8 ms |
| Graphics time, talking to the buddy | 15 ms | 8 ms |
| Graphics time, buddy page | 15 ms | 14 ms |
| Graphics time, My stories | 20 ms | 19 ms |

The story page's graphics time went from 13 to 22 ms in the same series. The phone lowers its graphics clock when there
is less to do, so single values can't be compared directly; the frame gaps above are the reliable number.

Measured on the emulator (memory and processor only):

| | |
|---|---|
| Opening and closing the story and journal again and again | 146 to 167 MB, always 1 activity, no growth after the first rounds |
| Chat with 200 messages | 158 MB, scrolls, sending returns to the newest message |
| App in the background | 0 processor ticks in 8 seconds |
| Work on the main thread per frame in the long chat | 2.3 ms median, 25.5 ms for the slowest 5 % while scrolling fast (debug build) |

**Not claimed:** anything on displays faster than 60 Hz or on other phones, and a perfectly even 60 while scrolling.

## F. Tests

| | Result |
|---|---|
| Backend, `npm test` | 82 of 82 pass |
| Android unit tests | 65 of 65 pass |
| Android debug and release build | Success, no compiler warnings (the release file is unsigned) |
| Android lint | No errors. 54 warnings: 42 newer library versions, 5 launcher icon shape, 3 unused files, 2 about the portrait lock (wanted), 2 about Android versions |
| By hand on the emulator: first run, story, buddy, journal, games, Foli, settings, dialogs, light and dark | Pass |
| Small (720×1280, 320 dpi, text 130 %) and large (1600×2400, 320 dpi) screens | Pass |
| Rapid tabs, double taps, home and back, lock and unlock, leaving during a reply | Pass, the reply is there and costs 1 credit |
| No connection, server restarted during a chat, slow line (0.7 s delay, 30 KB/s) | Pass |

New tests: when Foli and the buddy greet each other and play, where Foli's bubble may stand, eyelids, growing text, rows of the three chats, Foli's tour with and without a buddy, picture placement, whole endings, retried and
withdrawn text, replaced memories, bond levels reached through a milestone.

There are no automated screen tests. Sign-in with a real store account and payments don't exist in the app yet, so
there was nothing to test there.

## G. Still open

- With the largest text size (130 %), or a long tip on a phone with a gesture bar, Foli's bubble still covers the lower edge of the buddy's card.
- The scenes between Foli and the buddy were watched on an emulator only; their frame rate on the phone isn't measured.
- Growing up was watched with the nature buddy only. The other five use the same scene with their own pictures.
- Turning Foli by tilting the phone, Android versions before 13, and TalkBack by ear are not checked.
- Reply times depend on the local model: 2 to 10 seconds here.

### Noticed, not changed

- A page that shows "You're offline" waits for "Try again"; it doesn't reload by itself when the connection returns.
- The evening hello from the buddy is not planned again after the phone restarts, until the app is opened.
- Foli can cover the end of a line for a moment while a reply grows. It can be dragged away.
- Android's own cloud backup includes the app's settings and with them the sign-in token (`allowBackup="true"`; the two
  rule files in `res/xml` are empty and not connected). Decide before the first release.
- The release build has no code shrinking (`isMinifyEnabled = false`).

## H. Changed files

`git diff --stat 8a19eba~1..HEAD` lists them all. The ones that carry the design:

- New: `ui/components/Chat.kt`, `ui/components/Patch.kt`, `ui/play/StoryRows.kt`, `values-night/themes.xml`, `values-v31/themes.xml`
- App: `MainActivity.kt`, `ui/nav/NavGraph.kt`, `ui/components/{Components,Eyes,Load}.kt`, `ui/play/PlayScreen.kt`,
  `ui/foli/*`, `ui/buddy/*`, `ui/onboarding/Onboarding.kt`, `ui/{home,explore,library,profile,story}/*`,
  `data/{KindredApi,LiveSocket,ChatRepository,BuddyRepository}.kt`
- Server: `lib/live.mjs`, `lib/ai.mjs`, `lib/companion.mjs`, `lib/buddy/{daily,rules,talk}.mjs`

## Rules for new screens

1. Anything that moves all the time is drawn with `LiveCanvas` inside `Modifier.patch()`.
2. A face or pose changes only through `Blinker.closeThen`.
3. A chat uses `ChatColumn`, and a message keeps its key from sending to saved. Never scroll to follow growing text.
4. Pages load through `Loaded` and `LoadingState`, never with a bare spinner.
5. Text that types itself is laid out in full first (`typed()`).
6. If it fades and has a shadow, give it `Modifier.spill`.
