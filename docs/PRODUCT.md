# Kindred — Product (Stage 1)

**Status:** draft for approval · 2026-12-22
**Inputs:** rival research in [`../competitor-profiles/_summary.md`](../competitor-profiles/_summary.md), our own study of Tipsy (`../research/`), product-lens diagnostic, LLM council verdict (below).

## 1. What it is, for whom

Kindred is an Android app for chatting and role-playing with AI characters, with a web admin panel where the team manages the characters.

*Proposal (you didn't specify the user):* **adults who already use Tipsy or Character.AI for long-running stories and companionship, and are fed up with how those apps charge, interrupt or forget.** They chat most days, keep a few characters for weeks, and care that the character remembers them.

## 2. Rivals in one table (evidence and links in the research file)

| | Tipsy | Character.AI |
|---|---|---|
| Play rating | ≈4.2 *(unverified)* | ≈2.2 from ~2.3M reviews |
| Price | gems per message (4–246) + ≈₹1,650/month | free with ads + $9.99/month |
| Everyone has | character feed, creating characters, streaming chat, voice, images | same |
| Does badly | unpredictable gem cost, trackers despite "no data" listing | full-screen ads, heavy filters, ID age checks, forgets |
| **Nobody does** | a price you can predict · memory you can see and fix · honest privacy | |

## 3. Ten ideas, scored honestly

Scores 1–5. Effort and running cost: 1 = cheap.

| # | Idea | User value | Unique | Effort | Running cost | Verdict |
|---|---|---|---|---|---|---|
| 1 | **Memory notebook**: see, edit, pin, delete what a character remembers | 5 | 4 | 3 | 2 | Strong |
| 2 | **Flat price, no gems, no ads**, fair-use limit shown up front | 5 | 4 | 2 | 4 | Strong but the cost risk is ours |
| 3 | **Honest privacy**: no ad SDKs, chats on device, export/delete | 4 | 3 | 2 | 1 | Cheap, good trust story, weak alone as a reason to switch |
| 4 | **Rewind and branch**: restart the story from any message | 4 | 3 | 3 | 1 | Good v2 |
| 5 | **"Story so far" recap** when you come back to a chat | 4 | 3 | 2 | 2 | Good, pairs with memory |
| 6 | **Make a character from one sentence** (AI drafts persona + greeting) | 4 | 2 | 2 | 2 | Useful, rivals have versions |
| 7 | Voice calls | 3 | 1 | 5 | 5 | Not now: expensive, both rivals have it |
| 8 | Images in chat | 3 | 1 | 4 | 5 | Not now |
| 9 | Group chats with several characters | 3 | 2 | 4 | 3 | v2 at the earliest |
| 10 | Fully on-device model | 3 | 5 | 5 | 1 | **Weak today**: small phone models write poorly; revisit later |

Also judged weak: gems or any per-message currency (the top complaint we'd be copying); daily streaks and relationship levels that pressure people to come back (engagement tricks, not value); explicit 18+ content (banned on Google Play).

## 4. The main reason to switch

> **"Characters that remember you, and you decide what they remember."**
> Second line on the store page: *"No gems. No ads. No surprise bills."*

**Council result:** 4 of 5 advisors backed the memory notebook. The Outsider backed "flat price, no ads" because a stranger understands it in one second. We keep the memory notebook as the reason to switch and use the Outsider's words as the second line.

**Why memory, not price:**
- It answers Character.AI's "characters forget" complaint, and Tipsy sells memory as a metered gem cost.
- A rival can copy a price in a day. A notebook builds up over months, so it is hard to copy and hard to leave.
- A short curated memory costs fewer tokens than replaying a long chat, so it makes a fair price affordable.

**Three supporting features**
1. **"Story so far" recap** when you come back to a chat.
2. **No ads, no gems, a visible daily allowance.** You always see how many messages are left today. The server enforces the limit, and the app never hides it.
3. **Your data, plainly:** export or delete everything from Settings, and no ad or attribution SDKs. The privacy page only says what the code really does.

**What the council's peer review caught (these change the MVP):**
- **An empty notebook on day one hides the value.** The memory must visibly work within the first ~5 messages. When a reply used something it remembered, the chat shows a small "Remembered" note.
- **Model quality.** Today's local llama3.2 3B may write wrong memories. Every memory must be editable and deletable from day one, and the production model choice (Stage 2) has to be good enough.
- **Safety the Play Store requires for AI chat apps:** users must be able to report an AI reply, and admins must see those reports.
- **Name-only sign-in.** Without an account, a reinstall loses the chats and memories. Export covers this for the MVP; real accounts (email, not Google, per your call) are v2.
- **No user evidence yet.** The memory choice rests on review complaints, not interviews. A kill metric is below.

**How we'll know it works:** ≥40% of users who chat on day 1 come back on day 7, and ≥30% open or edit their notebook in the first week. If day-7 return stays under 20% after two weeks, the headline is wrong and we revisit.

## 5. Scope

### MVP (tonight's target, built on the existing slice)
- Sign-in with a name only (kept; no Google sign-in).
- Discover: characters managed in the admin panel *(built, uncommitted, needs device check)*.
- Streaming chat with saved history *(working)*.
- **Memory notebook:** memories are pulled from the chat every few messages, pinned ones are always used, and the user can add, edit, pin and delete them. The amount fed into the model is capped so cost stays predictable.
- "Remembered" note on replies that used a memory.
- "Story so far" recap card when reopening a chat.
- Daily message allowance shown in the app and enforced on the server.
- Report an AI reply, and the admin panel lists the reports.
- Export and delete my data.
- Admin panel: sign-in, characters, reports.

### Version 2
Rewind and branch a story · email accounts and sync across phones · a paid flat plan with server-checked purchases · users creating characters (with one-sentence drafting) · a cloud model host · group chats.

### Not doing
- Gems or any per-message currency.
- Ads, ad SDKs, attribution trackers.
- Explicit sexual content (not allowed on Google Play).
- Google sign-in (your decision).
- Voice calls, images and video (expensive, and both rivals already have them).
- Streaks or relationship levels that pressure people to come back.
- A fully on-device model (too weak on phones today).

## 6. Honest note on "by morning"
The MVP list above can realistically be built and tested on your phone overnight. The full brief (architecture docs, two design directions, the full QA pass and launch prep) can't all happen by morning and still be done properly. I'll say at each STOP what is finished and what isn't.
