# Kindred (Android)

An original AI‑companion / roleplay Android app, built natively in Kotlin. The
architecture is informed by the Tipsy reverse‑engineering study in
[`../research/`](../research/) — **reference only**; none of Tipsy's code, assets,
branding or API is used. "Kindred" is a placeholder name.

## Status — first vertical slice

The core loop runs end‑to‑end on a device:

1. **Sign in** — local stub (enter a name). Real auth (Google / email) comes later.
2. **Discover** — a 2‑column grid of seeded characters.
3. **Chat** — open a character, read its greeting, send messages and get a
   **streaming** reply rendered token‑by‑token. History is persisted per character.

The LLM sits behind a `ChatService` interface with an offline
`MockChatService` that streams a canned reply, so the app runs with **no backend
or API key**. Swapping in a real SSE backend is a one‑file change.

See [`screenshots/`](screenshots/) for captures of the running app.

## Stack

- Kotlin, Jetpack Compose, Material 3 (dark theme)
- minSdk 24, compile/target SDK 35, JDK 17
- MVVM + repository; Hilt DI; Coroutines/Flow
- Navigation Compose
- Room (chat history), DataStore (session)
- Retrofit / OkHttp + okhttp‑sse (wired for the real streaming backend), kotlinx.serialization
- Coil (image loading)

## Build & run

```bash
# from this android/ folder, with JAVA_HOME pointing at a JDK 17
./gradlew.bat :app:assembleDebug          # Windows
./gradlew :app:assembleDebug              # macOS/Linux
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`local.properties` (git‑ignored) must set `sdk.dir` to your Android SDK path.

## Layout

```
app/src/main/java/com/kindred/app/
  KindredApp.kt            Hilt application
  MainActivity.kt          Compose host
  ui/theme/                colors + Material 3 theme
  ui/nav/                  NavGraph, routes, RootViewModel (auth gate)
  ui/auth/                 sign-in screen + VM
  ui/home/                 character grid + VM
  ui/chat/                 chat screen + VM (streaming)
  data/model/              Character, ChatMessage
  data/local/              SeedData, Room (ChatDatabase/MessageDao), SessionStore
  data/remote/             ChatService interface + MockChatService
  data/repo/               CharacterRepository, ChatRepository
  di/                      Hilt module (binds MockChatService -> ChatService)
```

## Next steps (not built yet)

Real auth, a backend that streams from an LLM over SSE into `ChatService`,
per‑character long‑term memory, images/voice, and the gems/subscription layer —
roughly the MVP order in `../research/tipsy-apk-analysis.md` §7.
