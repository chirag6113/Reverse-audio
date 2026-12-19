# Tipsy (`com.tipsyturbo.app`): reverse-engineering report

**Source analysed:** APKs pulled from the user's own device (`adb pull`) and attached to the private release `tipsy-apk`.
**Version:** 1.4.20 (versionCode 142003), minSdk 24, targetSdk 36.

| File | SHA-256 |
|---|---|
| `base.apk` (131 MB) | `a750e2c9775c9b4cbdbfea42bbe83faa7ea5b2a91b64c8b5739408951624a8fe` |
| `split_config.arm64_v8a.apk` (123 MB) | `9671748eeddd659d9b2f1c39998adfe6c0139373ef306813f75e7186f2c03326` |
| `split_config.en.apk` | `fbb037ac430a6b6397259b7037c4f4d9e338aaa0aece8ac3c79cad7209e03cae` |
| `split_config.xhdpi.apk` | `e1d6f1287198ae141004dfa56cdf98de568cf6bef26a0e9a4399560c3e667c7d` |

Tools: jadx 1.5.3, apktool 2.12.1, androguard 4.1.4, and **a full decompile of the Hermes bytecode to readable JS with hermes-dec 0.1.8** (3.3M lines). An earlier pass only did string extraction; §9 is the full-decompile addendum and corrects a few earlier inferences.

> **How to read this.** Every finding is labelled:
> **Observed** = read directly from the shipped files. **Inferred** = a reasonable conclusion from observed facts, not yet confirmed by watching the app run.
> Sections 1–7 are static analysis. §9 (full decompile) is still static — read from the shipped JS, not from live traffic. §10 (UI review) is the only part observed by running the app.

---

## 1. Short answer

**Yes, the app is driven almost entirely by its own backend API.** It's a thin React Native client.
Each AI feature (chat, images, video, voice) is a call to `https://api.tipsy.chat`.
**No AI model runs on the phone, and no OpenAI/Anthropic key is in the app (Observed).**
So the AI providers are called from Tipsy's servers, where their keys stay hidden (Inferred).

---

## 2. Tech stack (Observed)

| Layer | What they use | Evidence |
|---|---|---|
| Framework | **React Native + Expo** (managed workflow with a custom dev client) | `assets/app.config` (Expo), `libreactnative.so`, `libexpo-modules-core.so` |
| JS engine | **Hermes** (bytecode v98) | `index.android.bundle` = Hermes bytecode v98 |
| App logic | **One 38 MB JS bundle.** All screens, API calls and business rules | `assets/index.android.bundle` |
| Native shell | Thin Kotlin/Java in `ai.lightspeed.tipsy.*` | see §2.1 |
| Over-the-air updates | **expo-updates** | `libexpo-updates.so`, `app.manifest` (update id `992488d8…`) |
| Drawing/animation | react-native-skia, Reanimated, Worklets | `librnskia.so`, `libreanimated.so`, `libworklets.so` |
| Local storage | **MMKV** (fast key-value store) | `libmmkv.so`, `libNitroMmkv.so` |
| Crypto | react-native-quick-crypto, OpenSSL | `libQuickCrypto.so`, `libcrypto.so`, `libssl.so` |
| Navigation | React Navigation, react-native-screens | bundle strings, `librnscreens.so` |

The vendor is **Lightspeed Intelligence** (Java namespace `ai.lightspeed.tipsy`; Expo owner `tipsy_chat`).

### 2.1 The native shell is small (Observed)
Only these app-specific classes exist. Everything else is library code:

- `shell/MainActivity`, `shell/TipsyApplication`, `shell/PageContainer`: the React Native host
- `voicecallsystemsession/VoiceCallForegroundService`: keeps a **voice call alive in the background** (uses microphone foreground-service permission)
- `widget/Widget2x2Receiver`, `Widget4x4Receiver`, `WidgetRefreshWorker`, `WidgetMidnightRefreshReceiver`: **home-screen widgets** (Jetpack Glance), refreshed at midnight
- `videoshare/VideoShareResultActivity`: result screen after sharing a video to other apps
- `startup/TipsyStartupPackage`, `statusbartap/StatusBarTapReceiverView`: small helpers

**Takeaway:** to build a similar app, almost all the work is in JS/TypeScript screens plus your backend. The native code is limited to widgets, a background voice-call service and share handling.

---

## 3. How data comes into the app

### 3.1 Servers it talks to (Observed in the bundle)

| Host | Purpose |
|---|---|
| `https://api.tipsy.chat/api/v1/…` and `/api/v2/…` | **Main backend.** All features |
| `https://img.tipsy.chat` | **Image CDN** (character art, generated images, event art) |
| `https://apk.tipsy.chat/release/tipsychat-latest.apk` | Direct APK download (sideload/update outside the Play Store) |
| `identitytoolkit.googleapis.com` | **Firebase Authentication** |
| Firebase project `fantasy-e63c4` | Auth, Cloud Messaging (push), Analytics |
| `*.ingest.sentry.io` | Crash/error reporting (Sentry) |
| `quicktracking-…alibabacloud.com` | Alibaba Cloud "QuickTracking" analytics |

### 3.2 Request flow

1. **Sign-in (Observed):** Google Sign-In, **Apple** Sign-In, **Facebook** login and email codes (`/user/email/send_code`), all via **Firebase Auth**.
   The app then trades the Firebase token for its own session: `/auth/token/exchange` → access + `refresh_token` → `/auth/refresh_token`; `/auth/logout`.
2. **Every API call (Observed headers):** `Authorization`, plus custom headers such as `X-App-Version`, `X-Request-Id`, a device id, the `X-Tipsy-*` header family, and a **request `Signature`**.
   *Inferred:* requests are signed so that only the official app can call the API. Your own app needs **your own** backend and auth, so you won't need theirs.
3. **Chat replies stream in (Observed):** `EventSource` is used, and the endpoints are named `…_stream`.
   So AI replies arrive **token by token over Server-Sent Events (SSE)**, not as one finished response and not over WebSockets.
4. **Images and videos are async jobs (Observed endpoint naming):** start a job (`generate`, `gen_options`) → poll for the result (`query`, `get_…_result`, `latest_task`) → load the file from `img.tipsy.chat`.
5. **Uploads (Observed):** `/image/upload/presign` means **pre-signed URL uploads**: the app gets a signed URL from the API and uploads directly to cloud storage.
6. **Push notifications (Observed):** FCM device token → `/api/v2/push/updateDeviceToken`. The backend sends "your character messaged you" prompts (`proactive_call`, `engagement_message_notification`).

---

## 4. Feature → API map (Observed endpoint names)

The paths come from the Hermes string table. Some are glued to neighbouring strings, so exact spellings and HTTP methods need confirming from live traffic.

### Characters (creation and discovery)
`/character/create`, `/character/update`, `/character/get`, `/character/public`, `/character/list/self`, `/character/list/creator/v2`, `/character/tags`, `/characters/starter_picks`, `/character_search`,
`/character/generate_image_v2`, `/character/generate_reference_image`, `/character/upload_avatar`, `/character/upload_greeting_video`, `/character/upload_world_book`, `/character/upload_plot_file`,
`/character/describe_img`, `/character/gen_img_prompt`, `/character/get_image_style_v2`, `/character/parse_background_text`, `/character/translate`, `/character/publish_precheck`, `/character/block`, `/character/watermark/ensure`

### Chat (core)
`/chat/send_msg_stream`, `/chat/reply_msg_stream`, `/chat/continue_reply_stream`, `/chat/edit_reply`, `/chat/retell_stream`, `/chat/reset`, `/chat/backtrack`, `/chat/history_after`, `/chat/search_history`, `/chat/detail`,
`/chat/:charId/memory_length`, `/chat/:charId/conversation-style/editor`, `/chat/:charId/savedChat`, `/chat/:charId/moments`
- **Story / role-play mode:** `/chat/story/send_msgs`, `/chat/story/reply_msg`, `/chat/story/retell`, `/chat/story/edit_reply`, `/chat/story/history`
- **Rich text:** `/chat/richtext/completions`, `/chat/richtext/reply_msg`, `/chat/richtext/history`, `/chat/richtext/retell`
- **Group chat:** `/chat_group/create`, `/chat_group/get`, `/chat/group/member-picker`
- **"What if" scenarios:** `/chat/what_if/task/create`, `/chat/what_if/task/query`, `/chat/what_if/template/list`, `/chat/what_if/archive/list`
- **Random/stranger chat:** `/chat/stranger/generate_stream`, `/chat/stranger/recommend/recommend_feed`

### Memory (long-term character memory)
`/character_memory/save`, `/character_memory/get_user_profile`, `/character_memory/pin_memory`, `/character_memory/get_pin_memory`, `/character_memory/update_pin_memory`, `/character_memory/choose_user_profile`

### Media generation
- **Cinema / ScenePlay:** `/chat/cinema/gen_options`, `/chat/cinema/regenerate_image`, `/chat/cinema/setting/save`, `/chat/cinema/bgm/tracks`, `/chat/multi_cinema/send_msg_stream`, `/chat/multi_cinema/get_image_result`, `/chat/multi_cinema/get_video_result`
- **Images:** `/chat/media/image/…`, `/chat/media/free_image_count`, `/chat/media/get_background`, `/user/auto_img/generate`
- **Video:** `/chat/media/video/query`, `/chat/media/video/download`, `/chat/media/longVideo/latest_task`, `/chat/media/longVideo/query`
- **"Polaroid" photo album:** `/chat/polaroid/generate`, `/chat/polaroid/scene/list`, `/chat/polaroid/album/overview`, `/chat/polaroid/free_count`

### Voice
- **Voice calls:** `/chat/voice_call/gen_reply`, `/user/chatted/character/proactive_call`, `/chat_call/invitation`. The real-time audio runs over **Agora RTC** (see §5).
- **Speech-to-text:** `/chat/voice_input_asr/stream` (streaming)
- **Custom voices:** `my-voice` creation endpoints

### Social / creator economy
`/user/follow`, `/user/followed`, `/user/follower_list`, `/user/likes/character_list`, `/user/created/list`, `/user/moment/list`, `/user/moment/albums`, `/user/profile_card/create`, `/user/invitation/enter`, `/comment/report`, `/chat/:charId/comments`, `/user/reports`

### Monetization (gems + subscriptions)
- **Subscriptions:** `/subscription/product/list`, `/subscription/product/price/list`, `/subscription/product/monthly/price/list`, `/subscription/playstore/handle`, `/subscription/paypal/create_order`, `/billing/plansWithPrices`, `/student/subscription`
- **Gems (virtual currency):** `/user/gem_bill_v2`, `/gem/fusion_notice`, `/user/coin/exchange`, `/profile/daily-gem-entry`
- **Engagement rewards:** `/user/campaign/daily`, `/user/campaign/collect`, `/task/memory_increase`, `/chat/relationship-rewards`, `/user/character/relationship/gift/inventory`, `/chat/gift_reply_streaming`, plus seasonal events (Halloween, tarot)
- Tiers seen in assets: **free, standard, premium, deluxe, "taste"**

### Safety / compliance (Observed)
`/character/get/self_harm_word` (self-harm keyword list), `/user/age_assurance/policy` (age verification), `CRISIS_SUPPORT_WEB_URL` and a link to `988lifeline.org` (crisis hotline), plus report/block flows.

---

## 5. Third-party SDKs (Observed)

| Purpose | SDK | Evidence |
|---|---|---|
| **Voice/video calls** | **Agora RTC**, including lip-sync, spatial audio, AI noise suppression, AI echo cancellation, face capture/segmentation | `libagora-rtc-sdk.so` (28 MB) and ~20 `libagora_*_extension.so` |
| Auth | Firebase Auth, Google Sign-In, Apple Sign-In, Facebook Login | manifest + bundle |
| Push | Firebase Cloud Messaging + expo-notifications | manifest services |
| In-app purchases | **react-native-iap / NitroIap**, Google Play Billing 8.3.0, plus PayPal for web/alt payments | `libNitroIap.so`, billing meta-data |
| Attribution / ads | **AppsFlyer**, Adjust, TikTok SDK (ByteDance), Facebook SDK, Android Ad-ID / Privacy Sandbox | bundle, manifest meta-data, Ad-ID permissions |
| Analytics | Firebase Analytics, Amplitude, Alibaba QuickTracking, Measure.sh | bundle, `MeasureInitProvider` |
| Crashes | **Sentry** (+ Measure.sh) | `libsentry.so`, Sentry DSN hosts |
| Media | Glide, AVIF/WebP decoders, image crop (uCrop, CanHub), ffmpeg (via Agora) | native libs |

**Data-safety mismatch (Observed):** the Play listing says "No data collected". The app nonetheless ships Firebase Analytics with **ad-ID and SSAID collection enabled** (`google_analytics_adid_collection_enabled = true`), AppsFlyer, Adjust, Amplitude and the TikTok/Facebook SDKs. That matters if you copy the model: declare your own data collection honestly.

---

## 6. Permissions (Observed)

Purpose-relevant: `RECORD_AUDIO` (voice calls/ASR), `CAMERA`, `FOREGROUND_SERVICE_MICROPHONE` (background calls), `POST_NOTIFICATIONS`, `READ_MEDIA_VISUAL_USER_SELECTED` (photo picker), `USE_BIOMETRIC`, `com.android.vending.BILLING`, `AD_ID` + `ACCESS_ADSERVICES_*` (ad attribution), `RECEIVE_BOOT_COMPLETED` (widgets/notifications).
The rest are launcher-badge permissions for various manufacturers (Samsung, Huawei, Oppo, …).

Exported entry points: `MainActivity` (deep links: scheme `tipsy://`), `VideoShareResultActivity`, Facebook/Firebase auth activities.

---

## 7. Blueprint for building a similar app

This maps what Tipsy does to a reasonable architecture for **your own** product. Build your own backend, branding and art; don't reuse theirs.

| Concern | Tipsy (Observed) | Recommended for you |
|---|---|---|
| Mobile client | React Native + Expo, Hermes | Same: Expo (TypeScript), Expo Router, expo-updates for OTA fixes |
| Backend | Custom REST API `/api/v1`, `/api/v2` | Node (NestJS/Fastify) or Python (FastAPI); PostgreSQL; Redis for rate limits/sessions |
| Auth | Firebase Auth → token exchange → own JWT + refresh | Same pattern: Firebase Auth or Supabase Auth, then issue your own short-lived JWT |
| AI chat | Server-side LLM, **SSE streaming** | Server calls your LLM provider; stream to the app over SSE. **Never put model keys in the app** |
| Memory | Pinned memories + user-profile memory per character | Summaries + pinned facts in Postgres; vector search (pgvector) for recall |
| Images/video | Async job + poll + CDN | Job queue (BullMQ/Celery) → provider → object storage (S3/R2) → CDN; client polls or receives a push |
| Uploads | Pre-signed URLs | Same: S3/R2 pre-signed PUT |
| Voice calls | Agora RTC + server-generated replies + streaming ASR | Agora or LiveKit for audio; STT → LLM → TTS pipeline on the server |
| Payments | Play Billing (react-native-iap) + PayPal; gems + tiered subs | react-native-iap or RevenueCat; **verify every purchase on the server** and keep the gem balance server-side |
| Push | FCM + expo-notifications | Same |
| Safety | Self-harm word list, age assurance, crisis links, report/block | **Required** for AI companion apps: moderation on input and output, age gating, crisis resources, reporting |
| Observability | Sentry, Firebase Analytics, attribution SDKs | Sentry + one analytics tool; add attribution SDKs only if you run paid ads |

**MVP order suggestion:** auth → character browse/create → streaming chat with memory → gems + subscription (server-validated) → image generation → voice calls → creator/social features → widgets.

---

## 8. Not covered / open items

- **Live traffic:** exact HTTP methods and request/response JSON shapes still weren't captured. §9 settles the hosts, auth headers, endpoint list and gem model from readable code, but the on-the-wire body shapes and the server's own validation remain unconfirmed.
- The APK binaries are kept out of git (they're in the private `tipsy-apk` release instead), since they exceed GitHub's 100 MB file limit and are third-party code. The decompiled output (`decompiled/`) is also git-ignored — it's ~400 MB and regenerable.

---

## 9. Full decompile addendum (Observed, from readable JS)

The 38 MB Hermes bytecode (`assets/index.android.bundle`, bytecode v98) was decompiled to **3.3M lines of readable pseudo-JS** with `hermes-dec`. jadx produced 22,510 Java files and apktool decoded all resources. Everything below is **Observed** in the shipped code unless marked otherwise. The four APK SHA-256s were re-verified and match §1.

### 9.1 Corrections to the string-only analysis

| Earlier claim (§3–§5) | Corrected finding |
|---|---|
| Requests carry an `Authorization` header **plus a `Signature`** | **No request signing.** Auth is a **`token`** header. There is no HMAC/signature over requests; the `hmac`/`signature` strings in the bundle belong to `react-native-quick-crypto` and to **expo-updates** manifest verification (`UpdateHasInvalidSignature`), not to API calls. |
| Voice = Agora RTC + server replies | Voice = **Agora RTC for transport + Hume AI for the conversational voice** (native module `HumeVoiceAudio`, endpoint `/voice_call/hume_connected`, playback states `LISTENING`/`SPEAKING`/`THINKING`). Agora still provides the real-time audio pipeline; Hume is the voice-AI brain. |
| Payments = Play Billing + PayPal | **Nine payment rails**: Play Store, App Store, PayPal, **Stripe**, **AIGlobalPay**, **NowPayments (crypto)**, **useePay**, Facebook, plus **Tipalti** for *creator payouts/commission* (`/subscription/tipalti/commission/withdraw_detail`). |

### 9.2 Hosts (Observed)

`https://api.tipsy.chat/api/v1` and `/api/v2` (the base URL is literally in code at the request layer), `https://img.tipsy.chat` (CDN), `https://tipsy.chat`, `https://apk.tipsy.chat` (sideload), `http://tipsy.local` (dev only). Third parties: `identitytoolkit.googleapis.com` (Firebase Auth), `o447951.ingest.sentry.io`, `quicktracking-qlc-ap-southeast.alibabacloud.com`. No backend host other than `*.tipsy.chat` is used for app data.

### 9.3 Real request headers (Observed)

`token`, `platform: android`, `Platform: android`, `X-App-Version`, `X-Download-Channel`, `X-Tipsy-Lane`, `X-Request-Id`, and (one activity probe) `X-Tipsy-Activity-Route-Probe`. Uploads use `Content-Type: multipart/form-data`. Auth flow endpoints: `/auth/token/exchange`, `/auth/refresh_token`, `/auth/refresh`, `/auth/logout` — i.e. Firebase token → own session `token` → refresh, as in §3, but with no signing step.

### 9.4 Client stack, exact versions (Observed — bundle embeds `package.json`)

React Native **0.86.3**, React **19.2.3**, Expo **57**, Reanimated **4.5.5**, Skia **2.6.2**, `react-native-agora` **4.5.3**, `react-native-iap` **14.7.1**, `react-native-sse` **1.2.1** (confirms SSE streaming), **zustand 5** (state), **SWR 2.3.7** (data fetching/caching), **axios 1.13.2**, **i18next** (localization — the bundle ships full translations, e.g. Portuguese), **`gpt-tokenizer`** (on-device token counting, used to preview gem cost), `react-native-mmkv` 4, `expo-secure-store` (token storage), `react-native-tiktok-business-sdk` 1.6.2, `react-native-fbsdk-next`, `react-native-appsflyer` 6.17.7.
Private first-party modules (git submodules under `github.com/Lightspeed-Intelligence`): `tipsy-auth-sdk`, `tipsy-activity-core`, `tipsy-time-travel` (a "business-clock" for timed events), `tipsy-tracking`, plus local modules `hume-voice-audio`, `streaming-tts-player`, `voice-call-system-session`, `voice-input-pcm`, `tipsy-age-signals`, `widget`.

### 9.5 Embedded client-side keys (Observed — not private secrets)

These ship in every copy of the app and are not server secrets, but document them if you clone the model: Firebase project `fantasy-e63c4`, `google_app_id 1:295986448748:android:3ee5f608eb67e0455c0b49`, Firebase API key `AIzaSyB2Jn8KfrlLIbDByIvfCm_nDPWUtF4mEHw`, sender id `295986448748`, Facebook app id `1028647368835223` + client token, TikTok client key `awcl7v0hrbruz7a7`, AppsFlyer devKey `zKPEYSNLAwCP5vu3hnCUxm`, Sentry DSN on `o447951.ingest.sentry.io`. iOS: bundle id `chat.beta.tipsy`, Apple team `5LCHM69U3Z`. (The Agora App ID is **not** a plain literal in the bundle — it's fetched/assembled at runtime; the 32-hex values in the bundle are asset hashes, not the Agora key.)

### 9.6 Gem economy (Observed in UI copy)

Gems are **token-metered pay-as-you-go**, not flat per-action: *"we calculate your Gem cost based on the exact number of tokens you use"* and *"Model Rate: The Gem cost per 10,000 tokens used."* Exceptions are fixed-price actions, e.g. **auto-image = 20 gems each**. The on-device `gpt-tokenizer` lets the client estimate cost before sending. Actual rates live server-side (`/subscription/product/price/list`, `/user/gem_bill_v2`), so they aren't hardcoded in the app.

### 9.7 Endpoint inventory (Observed)

**567 distinct REST endpoints** were recovered from readable code (vs. the ~120 names from the string-table pass). Full list: [`tipsy-endpoints.txt`](tipsy-endpoints.txt). Rough breakdown: chat 97, user 128, character 58, subscription 37, voice 22, comment 9, task 5. Notable groups the first pass missed:
- **Safety / age:** `/user/age_assurance/policy|outcome|country|restrict`, a **child-account flow** `/user/age_assurance/kid/…`, `/share/moderation`, `/plagiarism/appeal/submit`, `/plot/report`, `/log/report`.
- **Payments:** the nine rails in §9.1, plus `/subscription/wallet/coin/log`, `/subscription/*/subscribe/cancel|restore|update`.
- **Voice cloning:** `/voice/clone`, `/voice/clone/preview|confirm|draft|slot/purchase` (users can buy custom-voice slots).
- **Engagement/economy:** `/task/daily/*`, `/user/campaign/daily/draw`, `/task/memory_increase/*`, timed "activity" events driven by the `tipsy-time-travel` clock.

---

## 10. UI review (Observed — app run on a physical device)

Captured by running Tipsy **1.4.20** on a connected Android phone (Vivo V2152, 720×1600 @ 300 dpi, Android 13) via `adb`: a PNG screenshot and a `uiautomator` view-hierarchy dump per screen. Files are in [`research/ui/`](ui/) (27 screens, each a `NN-name.png` screenshot with a matching `NN-name.xml` view-hierarchy dump). The account signed in during capture; the profile form (gender, date of birth) was completed by the device owner, and nothing that spends gems, buys, or posts publicly was triggered — the gem balance stayed at **350** throughout. Resource-ids below come from the `uiautomator` dumps, so they're the app's own screen/element names.

This is an **18+ AI-companion / roleplay** app. Characters are romance/NSFW-leaning; every chat carries the disclaimer *"All responses are AI-generated. All characters are depicted as adults aged 18 or above."* Screens are described structurally and factually.

### 10.1 Navigation structure

- **Root tab bar** (`tabbar.*`, bottom, 5 items, festive icon skins at capture time): **Home** (`tabbar.screen`, house), **Discover/Compass** (`tabbar.home`), **Create** (`tabbar.create`, centre "+"), **Chat list** (`tabbar.chatList`), **Profile** (`tabbar.profile`). (The resource-ids are offset by one from the visual order — the house is `tabbar.screen`.)
- **Home** is a discovery feed with a secondary tab row: **For You**, **Trending**, **Hot Chats** (red-dot badge), **Rising Star**, plus a **Filter** button; a **Gems/crown** button and a **Search** bar sit above it.
- **Chat** is a full-screen stack pushed from a card tap (`rn.chatDetail.screen`): entry **cover** → **conversation**, with a **character-detail** sheet, **Chat Setting**, and **Memory & Model** reachable from its header.
- **Modals/overlays:** new-user promo splash (`splashPV.*`), the chat "+" action sheet, the gem/subscription store, bottom-sheet pickers.
- **Deep links:** `tipsy://` and `tipsy.chat://` (from the manifest, §7).

### 10.2 Screen-by-screen

| # | Screen (file) | Key components (resource-ids / labels) |
|---|---|---|
| 1 | **Login** (`01-login`) | Logo, tagline "LIVE YOUR STORY", three auth buttons `login.googleButton` / `login.appleButton` / `login.emailButton`, two consent checkboxes `login.termsConsentButton` (Community Guidelines/ToS/Privacy) and `login.aiConsentButton` (share content with third-party AI partners). |
| 1b | **Consent error** (`01b`) | Tapping an auth button without both consents shows `login.consentErrorLabel` "Please agree to continue." and outlines the boxes red. Both consents are mandatory to proceed. |
| 2 | **Onboarding profile** (`02`) | "Personalize Your Tipsy Experience": Name (prefilled from the social account), Gender (Male/Female/Non-binary), Date of Birth (opens a wheel picker, `02b`), optional invitation code ("earn gems"), Continue. "This information is not shown publicly." |
| 3 | **New-user promo splash** (`03`) | Full-screen interstitial (`splashPV.*`) with a countdown ("Event ends in"), a CTA ("Link Email" / "View reward" — +200 gems) and a close "×". These recur as inline feed banners too. |
| 4 | **Home – For You** (`04`) | Two-column masonry of character cards (`home.card.<id>`): cover image, name (with a speaker/voice glyph), intro snippet, `@creator`, chat-count (e.g. 2.2M), 18+ content-warning lines on some. Inline promo cards (e.g. Advent Calendar) with page-dots. `home.subscriptionButton`, `home.searchBar`, `home.filterButton`. |
| 5–7 | **Trending / Hot Chats / Rising Star** (`05`–`07`) | Same card grid as For You, re-ranked; inline gem/event promo cards ("Link your email +200 Gems" with countdown). Layout identical to For You. |
| 8 | **Chat entry cover** (`08`) | On opening a character, a full-bleed "cover" with the character title/subtitle plays before the conversation. |
| 9 | **Chat – normal** (`09`) | Header: back, avatar, **relationship level** (`chat.relationshipButton`, "LV 0 · Waiting to glow"), model-switch icon, settings (hamburger). Body: AI disclaimer, collapsible **Description** card, greeting narrative in a translucent bubble over the character art (`chat.greetingView`, `chat.message.N`). Input row: role/persona (`chat.input.roleCardButton`), **text/hold-to-talk** field (`chat.input.textField`), **inspiration** lightbulb (`chat.inspirationButton`), **voice** mic (`chat.input.voiceButton` — ASR hold-to-talk), **"+" more** (`chat.input.moreButton`). Floating activity-gift button; a newbie-reward panel. |
| 10 | **Chat "+" menu** (`10`) | Four actions: **Image**, **Texts**, **Gifts**, **Polaroid**. Image/Gifts/Polaroid spend gems; not triggered. |
| 13 | **Chat Setting** (`13`,`13b`) | *Chat Experience:* Conversation Style (Default), **Temperature** ("No effect on Sake Pro V5" — names the LLM), Max Reply Length (Auto), Relationship toggle, Character Check-ins toggle. *History & Memory:* Chat Archives, Reset OC, Search Chat History, Save Memories, Pinned Memory. *Media & Assets:* My Moments, **Auto-Create Videos**, **Auto-Create Images**, Narration Voice, Voice Autoplay, Video Sound On. *Appearance:* Chat Bubble Style, Font Size, Background, **Streaming Replies** toggle (SSE). |
| 14 | **Memory & Model** (`14`,`14b`) | Gem balance header; **Memory Capacity** (usage vs. **Max Memory Limit** slider, 4K–1M tokens) with "Apply to all characters"; **Choose Model** tabs Message/Image/Video with per-model gem cost ranges — e.g. **Sake Pro V5 ~5 gems (5–50)** "Most Recommended… balanced price", Sake Pro V3, and premium models up to **22–246 gems**. Tooltip: "Estimated gem cost changes based on your memory usage and the model you choose." |
| 15 | **Subscription paywall** (`15`) | Tabs **Subscription / Buy Gems**. Tier carousel ("Standard": +2500 gems, 4,000 monthly gems, up to 20 personas, unlimited inspirations, 2k pinned memory, download w/o watermark, custom backgrounds, up to 1M memory, create characters, priority image gen). Pricing **Yearly ₹10,500 (Save 46%) / Monthly ₹1,650**, new-user countdown, Cancel Anytime + legal links. |
| 16 | **Buy Gems** (`16`) | Three-bucket wallet — **Permanent 250 / Monthly 0 / Daily 100 = 350**. Gem packs: Christmas event packs (+2000…+27000, ₹1,100–₹11,200, "30–50% value"), New User (+500 ₹160), First-Top-up bonus packs (strike-through base + bonus, ₹650–₹22,000), "Complete tasks to earn free Gems". |
| 17–18 | **Create** (`17` story, `18` character) | Story/Character segmented toggle. Create Avatar (required), Watermark toggle, Dynamic Cover toggle, Name (0/50), **Background (0/1,000,000 chars)**, World Book (0/10), Upload TXT; Character adds a Gender field. "Tipsy AI Features: Terms of Use", Save / Next. |
| 19 | **Chat list** (`19`) | Segments Chat / Notifications, a "Rescue Your Santa" promo banner, empty state "You haven't chatted with anyone yet." |
| 20 | **Profile** (`20`) | Banner avatar, UID (copyable), settings gear. Name, Edit Profile, stats (Followers/Following/Likes/Interactions), bio, cards **Gems 350 / Subscription Free / Tasks Earn Gems**, sub-tabs Created / Memory / Role-card / Favorites (locked) / Liked, empty "Create your first character". |
| 21 | **Settings** (`21`) | Content Preference (`22` — discovery gender filter Male/Female/Non-binary/All), Language, Add Widget, **App Lock / Prevent Access by Minors** (Off), Account & Security, Preferences (New), Feedback, Community Guidelines, ToS, Privacy Policy, AI Features ToU, About Tipsy (V1.4.20), Contact Us. |
| 23–24 | **Character detail** (`23`) + overflow (`24`) | Cover, name, level, gender + tags (Action/Romantic/Wholesome/Mafia), stats (Interactions 2.5M, Connectors 27.3K, likes 3,991, favorites 3,572), creator row with **+Follow**, **Hot Comments** (View All 542) with per-comment likes and **View Translation**. Overflow menu: **Report / Block**. |

### 10.3 Visual style

- **Theme:** dark throughout (`userInterfaceStyle: dark`, `backgroundColor #180201`). Deep maroon/near-black backgrounds (`#180201`–`#2a1512`), warm off-white text, with a **pink→red gem/CTA accent** (gradients on primary buttons and the gem brand colour). Selected tabs/pills use a muted red fill.
- **Typography:** a rounded sans for UI; a decorative serif on character "cover" titles and some banners (e.g. "Merry Christmas", character name plates). Letter-spaced small-caps for the logo tagline.
- **Layout:** generous rounded cards (large corner radii), two-column masonry for discovery, full-bleed imagery behind translucent "glass" panels in chat, comfortable spacing and large touch targets. Seasonal (Christmas) skinning layered over the base — tab icons wore Santa hats and feed/chat carried festive banners at capture time.
- **Imagery:** heavy use of high-res AI-generated character art as both card covers and chat backgrounds.

### 10.4 Interactions & animation

- Streaming chat replies (toggle "Streaming Replies"), hold-to-talk voice input, swipeable tier/pack carousels and feed promo carousels (page dots), bottom-sheet pickers (DOB wheel, model/memory), countdown timers on promos, and a Lottie "return gift" animation shipped in `res/raw/return_gift_motion.json`. Reanimated/Skia/Worklets power transitions and the gem/vector effects (§2).

### 10.5 Empty / loading / error states (Observed)

- **Error:** login consent error label (`01b`).
- **Empty:** chat list empty state (`19`), profile "Create your first character" (`20`).
- **Loading:** the new-user promo splash rendered its frame + countdown before its media finished loading (`03`) — a visible placeholder/loading moment.

### 10.6 Screen → API map (how the UI lines up with §4/§9 endpoints)

| UI area | Endpoints (Observed in bundle) |
|---|---|
| Login + consents | Firebase Auth → `/auth/token/exchange`, `/auth/refresh_token`, `/auth/logout` |
| Onboarding profile / invite code | profile save; `/user/invitation/enter`, `/user/invitation/info` |
| Home feeds (For You / rankings) | `/characters/starter_picks`, `/character/get/public_list`, `/character/list/creator/v2`, ranking feeds; `/search/*` for the search screen |
| Character detail / comments / follow | `/character/get/public`, `/comment/list`, `/comment/like`, `/comment/translate`, `/user/follow/character` |
| Chat (normal) | `/chat/send_msg_stream`, `/chat/reply_msg_stream`, `/chat/continue_reply_stream`, `/chat/retell_stream`, `/chat/history`, `/chat/detail` |
| Story / roleplay mode | `/chat/story/send_msgs`, `/chat/story/reply_msg`, `/chat/story/history` (`/chat/richtext/*` for rich text) |
| "+" Image / Polaroid / Gifts | `/chat/media/image/*`, `/user/auto_img/generate`, `/chat/polaroid/generate`, `/chat/gift_reply_stream` |
| Cinema / video | `/chat/cinema/*`, `/chat/multi_cinema/*`, `/chat/media/video/query`, `/chat/media/longVideo/*` |
| Voice (input / call) | `/chat/voice_input_asr/stream` (hold-to-talk), `/voice/character_speak/stream`; **voice call = Agora RTC + Hume** (`/voice_call/hume_connected`, `/chat/voice_call/gen_reply`, `/chat_call/invitation`) |
| Memory & Model | `/character/get_conversation_style`, `/character_memory/*`, model/price via `/subscription/product/price/list` |
| Chat Setting | conversation-style editor, `/chat/reset_oc`, `/character_memory/save|pin_memory`, archives |
| Gems / Subscription store | `/subscription/product/list`, `/subscription/product/price/list`, `/user/gem_bill_v2`, `/subscription/{playstore,stripe,paypal,…}/*` |
| Create (story/character) | `/character/create`, `/character/update`, `/character/upload_avatar`, `/character/upload_world_book`, `/character/upload_plot_file`, `/character/publish_precheck` |
| Profile / social | `/user/created/list`, `/user/moment/list`, `/user/follower_list`, `/user/likes/character_list` |
| Settings | `/user/age_assurance/policy|kid/*` (App Lock/minors), content-preference, account/security |
| Safety | overflow Report/Block → `/comment/report`, `/plot/report`, `/character/block/add`, `/user/reports`, `/share/moderation` |

### 10.7 Not captured (would require spending gems or posting)

- **Live voice call** screen (Agora + Hume): entering a call starts a billable session, so it wasn't triggered. UI stack is documented from the decompile (§9.1/§9.4).
- **Image / Cinema generation in progress**: the chat "+" opens the composer, but running a generation spends gems (auto-image = 20 gems; models 5–246 gems), so it was stopped before "generate".
- **Story-mode conversation body**: the mode's endpoints are confirmed (`/chat/story/*`); exercising it means sending paid messages.
These can be captured on request if a small gem spend is approved.
