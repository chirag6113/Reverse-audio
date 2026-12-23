# Rivals: Tipsy and Character.AI — quick profiles

**Generated:** 2026-12-22 · **Depth:** quick scan, mobile-app focused (no SEO data source connected, so SEO metrics are left out rather than guessed).
**Method:** web search plus what we observed first-hand in Tipsy on our own phone (`research/tipsy-apk-analysis.md` §9–10).
Google Play pages render with JavaScript and couldn't be fetched directly, so store numbers come from search results and are marked *(unverified)*. Check the live listings before quoting them publicly.

## Tipsy Chat (Lightspeed Intelligence) — `com.tipsyturbo.app`

| | |
|---|---|
| Rating | Google Play ≈4.1–4.2 from 21K–49K reviews, depending on region *(unverified, search results)*; iOS ≈4.6 from ~10K ratings *(unverified, [Appshunter](https://appshunter.io/ios/app/tipsy-chat-live-your-story/id6572296119))* |
| Price (observed in the app, India, 2026-12-19) | Free to install; **Standard** ₹1,650/month or ₹10,500/year; gem packs ₹160–₹22,000; new users get 350 gems (250 permanent + 100 daily) |
| Price elsewhere | $4.99 / $14.99 / $44.99 a month tiers reported *(unverified, [ai-best-chat](https://ai-best-chat.com/review/tipsy-chat))* |
| Cost per message | 4–246 gems depending on the model and how much memory is used (observed in its Memory & Model screen); auto-image 20 gems |
| Content | 18+ roleplay, "Content Warning – 18+" labels on cards; age assurance and a child-account flow exist in its code |

**Features (observed):** huge character feed with rankings, story mode and long "world book" backgrounds, model picker, memory slider (4K–1M tokens), pinned memories, images / "polaroids" / video / cinema scenes, voice calls (Agora + Hume AI), gifts, relationship levels, creator profiles, comments, daily tasks and events, home-screen widgets.

**What 1–3 star reviews complain about:**
- **The gem economy, by far the most common complaint.** A short message costs the same as a long one, about 10 free gems a day isn't enough, subscribers still run out, and long threads cost more per message. ([App Store reviews](https://apps.apple.com/us/app/tipsy-chat-character-ai-chat/id6572296119), [Product Hunt](https://www.producthunt.com/products/tipsy-chat-your-ai-tavern/reviews?page=2))
- "Not worth the price" *(small sample, [saas.com.ai](https://saas.com.ai/tool/tipsy-chat/))*.
- Memory: forgetting plot points *(mentioned in one review round-up, unverified)*.
- **Observed by us:** the Play listing says "no data collected", yet the app ships Firebase Analytics with ad-ID collection on, plus AppsFlyer, Adjust, Amplitude and the TikTok and Facebook SDKs.

## Character.AI (Character Technologies) — `ai.character.app`

| | |
|---|---|
| Rating | Google Play **≈2.2 from ~2.3–2.45M reviews, 50M+ downloads, rated Teen** *([Play event page, May 2026](https://play.google.com/store/apps/eventdetails/4829193483958635705); [Quash, Oct 2026](https://quashbugs.com/release-health/character-ai))*; another analysis says ≈1.9 *([Unstar](https://unstar.app/ar/blog/is-character-ai-safe-legit-app-reviews-2026), unverified)* |
| Price | Free with ads; **c.ai+ $9.99/month (~$94.99/year)**; a $4.99 "lite" tier is reported but unconfirmed ([aicompanionguides](https://aicompanionguides.com/blog/character-ai-subscription-2026/), [TechPresso](https://academy.techpresso.co/reviews/is-character-ai-worth-it)) |
| Company | Several sites report a Chapter 11 filing in October 2026 to run a sale, with the app still running *(unverified, [aivario](https://aivario.com/tools/character-ai))*; teen open-ended chat removed |

**Features:** the largest character library, user-made characters, voice, rooms; c.ai+ adds speed and priority, not a smarter model or looser filters (reported).

**What 1–3 star reviews complain about** ([PocketAnimus](https://pocketanimus.com/reviews/character-ai-review/), [Perplexity AI Magazine](https://perplexityaimagazine.com/ai-tools/character-ai-review-2026-free-roleplay-filters-memory/), [Trustpilot](https://au.trustpilot.com/review/character.ai)):
- **Full-screen ads** breaking immersion (the 2026 backlash).
- **Filters** interrupting harmless creative roleplay, and refusals of things that used to be allowed.
- **ID-based age verification** required to keep using it.
- **Memory**: characters forget.
- **Free-tier limits**: a daily swipe limit, paid "charms" for regenerations.

## Side by side

| | Tipsy | Character.AI | Gap for Kindred |
|---|---|---|---|
| Rating | ~4.2 | ~2.2 | Users are angry with C.AI and are open to switching |
| Price model | Gems, unpredictable | Ads + $9.99 subscription | **A clear, predictable price** |
| Ads | No full-screen ads seen | Yes, hated | No ads |
| Memory | Paid, by the token | Weak | **Memory the user can see and fix** |
| Privacy | Many trackers despite a "no data" listing | Big-company data use; ID checks | **Honest privacy** |
| Filters | Loose, 18+ | Strict, teen | A deliberate middle: see PRODUCT.md |

## What nobody does well (from the evidence above)
1. A price you can predict before you hit send.
2. Memory the user can see, correct and pin, without paying per token.
3. Being honest about data: no ad SDKs, nothing sold.
