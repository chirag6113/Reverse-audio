# Set up Kindred on a new Windows PC

This takes you from an empty PC to a running server, a **new, empty database** and the app on a phone. It's written so that
Claude Code can do it with you: clone the project, open Claude in its folder and say

> Read SETUP.md and set up this project on this PC with a new database.

All commands are for PowerShell and start in the project folder, `Reverse-audio`, unless a step says otherwise.

## For Claude: read this first

1. Go through the steps in order. Each one ends with a **check**. Don't go on until it passes.
2. Before a step, look whether it's already done (a program is installed, `backend\data` exists). Don't do it twice.
3. **Never delete or overwrite `backend\data`.** It holds every player, chat and the admin account. If it already exists, ask.
4. Only the person can do these. Stop, say exactly what to do, and wait:
   - agree to installing programs, and accept the licences of Android Studio and the Android SDK
   - sign in to GitHub
   - **type the admin password.** Don't ask for it, don't type it, and don't put it in a command, a file or the chat
   - unlock the phone, switch on USB debugging and tap "Allow"
5. Never put keys, passwords or `backend\data` into git or into the app.
6. If a step fails, read "When something goes wrong" below before you change any code. The code is tested as it is.
7. At the end, say what works, what you checked, and what you couldn't check.

## What you get

```
phone app ──USB──▶ server on this PC, port 8787 ──▶ Ollama on this PC, port 11434 (the AI model)
browser ──/admin─▶        │
                          └── backend\data\kindred.db (SQLite, made by the server itself)
```

There's no separate database program to install. SQLite is part of Node.

**Tried out** on 2026-12-24 with a fresh download on Windows 11 (Node 24.13, Java 17.0.17, Ollama 0.40.24): steps 2, 4, 5, 6 and
7, a real AI reply over the server's API, and "Start again". **Not tried**, because that PC already had all of it: installing
the programs (step 1), finding Java in `C:\Program Files\Microsoft` (step 7), downloading the model (step 3), and step 8 with
that build.

## 1. Install the programs

| Program | Install | Why |
|---|---|---|
| Git | `winget install --exact --id Git.Git` | Download the project |
| Node.js 24 | `winget install --exact --id OpenJS.NodeJS.24` | Runs the server. 22.13 is the oldest that works |
| Ollama | `winget install --exact --id Ollama.Ollama` | Runs the AI model |
| Java 17 | `winget install --exact --id Microsoft.OpenJDK.17` | Builds the app |
| Android Studio | `winget install --exact --id Google.AndroidStudio` | Brings the Android SDK and `adb` |

Then:

1. Open Android Studio once and go through its first start with the standard choices. This downloads the Android SDK, and
   the person accepts the licences there.
2. In Android Studio open **More Actions → SDK Manager**, tick **Android 15 (API 35)** and press Apply.
3. Close PowerShell (and Claude) and open it again, so that it finds the new programs.

**Check:** each line prints a version or `True`.

```powershell
git --version
node --version
ollama --version
Test-Path "$env:LOCALAPPDATA\Android\Sdk\platforms\android-35"
Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
```

## 2. Download the project

Skip this if you're already in the project folder. The repository is private: a window opens where the person signs in to
GitHub with an account that may see it.

```powershell
git clone https://github.com/chirag6113/Reverse-audio.git
cd Reverse-audio
```

**Check:** `git status` says `On branch main` and `nothing to commit`.

## 3. Download the AI model

About 2 GB, once. Ollama has to be running; after installing it starts with Windows (a llama icon near the clock).

```powershell
ollama pull llama3.2:3b
```

**Check:** `ollama list` shows `llama3.2:3b`.

## 4. Install and test the server

```powershell
cd backend
npm.cmd install
npm.cmd test
node --disable-warning=ExperimentalWarning --test test/content.test.mjs
cd ..
```

It's `npm.cmd` and not `npm` because a new Windows blocks `npm` in PowerShell ("running scripts is disabled").

**Check:** `fail 0` both times (80 tests, then 2). They use their own temporary databases and don't need Ollama.

## 5. Make the new database

The server makes it by itself on its first start. First see that there is none yet:

```powershell
Test-Path backend\data\kindred.db
```

`False` is right for a new PC. If it says `True`, a database is already here. Keep it, and ask before doing anything with it.

Start the server and **leave this window open**. Claude: run it as a background task.

```powershell
cd backend
npm.cmd start
```

It prints `Kindred backend on http://127.0.0.1:8787`. The folder `backend\data` now exists, with all tables and the
built-in content: 20 stories in 9 categories, 6 eggs, and the default settings. There are no players and no admin account yet.

**Check**, in a second window:

```powershell
Invoke-RestMethod http://127.0.0.1:8787/health
```

`ok` and `ollama` are both `True`, and `model` is `llama3.2:3b`. Then look into the database (this only reads):

```powershell
cd backend
node --disable-warning=ExperimentalWarning -e "const {DatabaseSync}=require('node:sqlite'); const d=new DatabaseSync('data/kindred.db',{readOnly:true}); for (const t of ['stories','categories','buddy_eggs','users']) console.log(t, d.prepare('SELECT count(*) AS n FROM '+t).get().n)"
cd ..
```

It prints `stories 20`, `categories 9`, `buddy_eggs 6`, `users 0`.

## 6. Make the admin account

**The person does this**, in their own PowerShell window, because it asks for a password. The server can keep running.

```powershell
cd backend
npm.cmd run setup-admin
```

Choose a user name (Enter takes `admin`) and a password of at least 10 characters, twice. Nothing shows while typing. Only
a scrambled form of it (a salted hash) is saved, in `backend\data\admin.json`.

**Check:** the person signs in at http://127.0.0.1:8787/admin and sees the Overview.

To change the password later, run the same command again and restart the server.

## 7. Build the app

Tell the build where the Android SDK is (`local.properties` isn't in git, because it's different on every PC), and which
Java to use in this window:

```powershell
if (-not (Test-Path android\local.properties)) { "sdk.dir=" + ("$env:LOCALAPPDATA\Android\Sdk" -replace '\\', '/') | Set-Content -Encoding ascii android\local.properties }
$env:JAVA_HOME = (Get-ChildItem 'C:\Program Files\Microsoft' -Directory -Filter 'jdk-17*' | Select-Object -Last 1).FullName
cd android
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
cd ..
```

The first time it downloads a lot and can take many minutes. Claude: run it in the background.

**Check:** `BUILD SUCCESSFUL`, and this file exists: `android\app\build\outputs\apk\debug\app-debug.apk`.

If you'd rather use Android Studio: open the folder `android` (not the whole project), set **Settings → Build Tools → Gradle →
Gradle JDK** to the Java 17 from above, and say no when it offers to upgrade the Android Gradle Plugin.

## 8. Put the app on a phone

The person, on the phone: Settings → About phone → tap **Build number** seven times, then Developer options → **USB
debugging** on. Connect the cable and tap **Allow**. Some phones, such as Vivo, also ask before every install.

```powershell
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb devices
& $adb install -r android\app\build\outputs\apk\debug\app-debug.apk
& $adb reverse tcp:8787 tcp:8787
```

`adb reverse` lets the phone reach the server through the cable. **It has to be run again after the cable was unplugged or
the phone was restarted.** An emulator works the same way.

**Check:** `adb devices` shows the phone as `device`, and the install says `Success`. In the app, the person signs up with a
first name and a birth date, opens a story, starts it and sends one reply. An answer from the character means that the app,
the server, the database and the AI all work together. The first answer takes longer, because the model has to load.
The Overview in the admin panel then counts the new player.

## Every day

1. Ollama runs by itself after Windows starts.
2. Start the server: `cd backend`, then `npm.cmd start`. Ctrl+C stops it.
3. Connect the phone and run the `adb reverse` line from step 8.

## Start again with an empty database

Stop the server first. This doesn't delete the old one, it moves it next to the project folder, out of reach of git:

```powershell
Move-Item backend\data ("..\kindred-data-" + (Get-Date -Format yyyyMMdd-HHmmss))
```

Start the server (step 5) and make the admin account again (step 6). Phones that were signed in have to sign up again.

## Bring the data from the old PC instead

Only if you do want the old players, chats and admin account. Stop the server on **both** PCs, copy the whole folder
`backend\data` from the old one (with a USB stick, never through git), and put it in `backend\` here before you start the
server. Then skip step 6.

## Settings

The server reads these from the environment. None is needed for a normal setup.

| Name | Default | Meaning |
|---|---|---|
| `PORT`, `HOST` | `8787`, `127.0.0.1` | Where the server listens |
| `DATA_DIR` | `backend\data` | Where the database, uploads and the admin account are |
| `OLLAMA_URL` | `http://127.0.0.1:11434` | Where Ollama is |
| `OPENAI_API_KEY` | none | Switches on a second AI (OpenAI, costs money) for when Ollama fails. Only here, never in the app or in git |
| `SIGNUPS_PER_ADDRESS_PER_DAY` | `10` | New players per day from one network address |

Models, credits, limits and prompts are changed in the admin panel under Settings, not in the code.

## When something goes wrong

| You see | Do this |
|---|---|
| `npm.ps1 cannot be loaded because running scripts is disabled` | Use `npm.cmd` instead of `npm` |
| `git`, `node` or `ollama` is not recognized | Open a new PowerShell window. Still missing: install it again (step 1) |
| `No such built-in module: node:sqlite` | Node is too old. Install Node 24 |
| `EADDRINUSE` with port 8787 | The server is already running in another window. Use that one |
| `/health` says `ollama: False` | Start Ollama from the Start menu |
| The app says the AI didn't answer | `ollama list` must show `llama3.2:3b` (step 3). Then look at **AI usage** in the admin panel |
| The app can't connect | Is the server running? Then run `adb reverse` again (step 8) |
| `No admin account yet` | Step 6 |
| `Too many new accounts from this network today` | More than 10 test players in one day. Wait a day or raise `SIGNUPS_PER_ADDRESS_PER_DAY` |
| `SDK location not found` | `android\local.properties` is missing or wrong (step 7) |
| `Unsupported class file major version`, or `JAVA_HOME is set to an invalid directory` | The build uses another Java. Set `$env:JAVA_HOME` as in step 7 |
| `licences have not been accepted` | The person accepts them: Android Studio → SDK Manager → Apply |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | The phone has a Kindred that was built on another PC. Ask first, then uninstall it there: this signs the player out on that phone |
| `unauthorized` in `adb devices` | Unlock the phone and tap "Allow" |

## Working on the project

- Start with [`docs/PROGRESS.md`](docs/PROGRESS.md): what's done, what isn't, and known weaknesses.
- Server: [`backend/README.md`](backend/README.md). Design: [`docs/DESIGN.md`](docs/DESIGN.md). Buddies:
  [`docs/COMPANION.md`](docs/COMPANION.md). Rules for new screens and animations: [`docs/AUDIT.md`](docs/AUDIT.md).
- [`android/README.md`](android/README.md) describes the very first version and is out of date. Where it says something
  else, this file is right.
- Before the first commit on a new PC: `git config user.name "…"` and `git config user.email "…"`. The person gives both.
- `research/` and `competitor-profiles/` are notes about other apps. Nothing in there is needed to run Kindred.

The owner's rules for Claude in this project:

- Ask before deploying, publishing, pushing, spending money or deleting data.
- Never put API keys or secrets in the app or in git.
- Check permissions, limits and purchases on the server, never only in the app.
- Never fake features, data or test results. Say clearly what is unfinished or untested.
- No dead buttons, dummy data or "coming soon" screens. Don't copy a rival's code, artwork, text or branding.
- Work on a git branch with small commits. Save decisions in `docs/` and keep `docs/PROGRESS.md` updated.
- Stay in scope. List other findings at the end under "Noticed, not changed".
- Test the changed area once, then run the full suite, lint and build once at the end.
- Final report: result, verified, not verified.
