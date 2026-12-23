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

Replies come from a **live local LLM**: `SseChatService` streams them from the
Node proxy in [`../backend`](../backend), which runs the character persona
through **Ollama**. If the backend or model is down, the chat shows a
dismissible error banner and stays usable. The offline `MockChatService` is
still there: build with `-PuseMockChat=true` to run with no backend at all.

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

To chat with the live model, start Ollama and the backend (see
[`../backend/README.md`](../backend/README.md)) and forward the port over USB:

```bash
adb reverse tcp:8787 tcp:8787
```

| Gradle property | Default | Meaning |
|---|---|---|
| `chatBaseUrl` | `http://127.0.0.1:8787` | Backend URL baked into the build |
| `useMockChat` | `false` | `true` = offline canned replies, no backend |

e.g. `./gradlew.bat :app:assembleDebug -PchatBaseUrl=http://10.0.2.2:8787` for the emulator.
Plain HTTP is allowed only to `127.0.0.1`, `localhost` and `10.0.2.2`
(`res/xml/network_security_config.xml`).

Unit tests: `./gradlew.bat :app:testDebugUnitTest` (the SSE client against a mock server).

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
  data/remote/             ChatService interface, SseChatService (live), MockChatService
  data/repo/               CharacterRepository, ChatRepository
  di/                      Hilt module (live SSE or mock ChatService by build flag)
```

## Next steps (not built yet)

Real auth,
per‑character long‑term memory, images/voice, and the gems/subscription layer —
roughly the MVP order in `../research/tipsy-apk-analysis.md` §7.
