# Tipsy (`com.tipsyturbo.app`): reverse-engineering notes

Status: **pre-decompile.** The APK isn't in hand yet, so there are no findings from the code yet.
Everything below comes from the public Google Play listing (fetched 2026-12-19) and is labelled as such.

## Source: Google Play listing (observed)

| Field | Value |
|---|---|
| Title | Tipsy: Live Your Story |
| Developer | krachdev |
| Category tag | AI Stories & RPG |
| Installs | 5M+ |
| Monetization | In-app purchases (subscription + "gems" currency, per reviews and the FAQ link) |
| Last updated | Dec 17, 2026 |
| Ranking | #8 top grossing, Entertainment |
| Web domain | `tipsy.chat` (privacy policy, ToS, subscription FAQ) |

Advertised features (developer's own description):
- AI character chat (role-play) with user-created characters: personality, style, voice, backstory
- Real-time **image and video generation** inside stories
- **Voice calls** with characters (so TTS, probably with STT)
- "ScenePlay Mode": cinematic stories with interactive choices
- Character diaries and story moments unlocked as you progress
- Creator economy: publish characters/worlds, communities, earnings
- 20+ languages
- Sister product: "Tipsy AI Tavern"

## Source: Play "Data safety" declaration (developer self-reported, not verified)

- **Shared**: email address (app functionality), crash logs (analytics), device or other IDs (personalization)
- **Collected**: "No data collected" (this contradicts a chat app with accounts; the code needs checking)
- Encrypted in transit; account/data deletion can be requested

## What this implies (inference, to verify in code)

- Almost certainly a **thin client + backend API** (probably `*.tipsy.chat`) that proxies the LLM,
  image, video and TTS models. The model API keys should be server-side.
- Expect: auth SDK (Google/Firebase), billing (Google Play Billing, maybe RevenueCat),
  crash/analytics (Firebase Crashlytics / Sentry / AppsFlyer-like attribution), push (FCM),
  realtime transport for chat streaming (SSE/WebSocket) and for voice calls (WebRTC/LiveKit/Agora).

## Questions for the decompile pass

1. Framework: native Kotlin, Flutter (`libapp.so`), React Native (`index.android.bundle`), or Unity?
2. Base URLs, endpoints and auth scheme (Bearer/JWT, request signing, cert pinning)
3. Chat transport: REST, SSE streaming, or WebSocket
4. Voice-call stack and media generation flow (sync vs job polling)
5. Third-party SDKs, any hard-coded keys, and paywall/gem logic (client vs server enforced)
6. Permissions and exported components from `AndroidManifest.xml`

## Tooling prepared

jadx 1.5.3, apktool 2.12.1 and androguard 4.1.4 are ready in the session scratchpad.
