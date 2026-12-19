# Tipsy (`com.tipsyturbo.app`): reverse-engineering report

**Source analysed:** APKs pulled from the user's own device (`adb pull`) and attached to the private release `tipsy-apk`.
**Version:** 1.4.20 (versionCode 142003), minSdk 24, targetSdk 36.

| File | SHA-256 |
|---|---|
| `base.apk` (131 MB) | `a750e2c9775c9b4cbdbfea42bbe83faa7ea5b2a91b64c8b5739408951624a8fe` |
| `split_config.arm64_v8a.apk` (123 MB) | `9671748eeddd659d9b2f1c39998adfe6c0139373ef306813f75e7186f2c03326` |
| `split_config.en.apk` | `fbb037ac430a6b6397259b7037c4f4d9e338aaa0aece8ac3c79cad7209e03cae` |
| `split_config.xhdpi.apk` | `e1d6f1287198ae141004dfa56cdf98de568cf6bef26a0e9a4399560c3e667c7d` |

Tools: jadx 1.5.3, apktool 2.12.1, androguard 4.1.4, plus string extraction from the Hermes bytecode.

> **How to read this.** Every finding is labelled:
> **Observed** = read directly from the shipped files. **Inferred** = a reasonable conclusion from observed facts, not yet confirmed by watching the app run.
> This is static analysis only. Nothing here was observed by running the app or capturing its network traffic.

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

- **UI review:** pending, as you asked. Needs the app running on the phone (screenshots or a local Claude session on your PC with `adb`).
- **Live traffic:** exact HTTP methods, request/response JSON shapes and the signing scheme weren't captured. This analysis is static only.
- **Hermes decompilation to readable JS:** not done. Endpoint names and flows came from the bytecode string table, which is enough for architecture. Full decompilation would only be needed for exact business rules (for example gem prices).
- The APK binaries are kept out of git (they're in the private `tipsy-apk` release instead), since they exceed GitHub's 100 MB file limit and are third-party code.
