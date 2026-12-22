# Progress

Running log so a new session can pick up where the last one stopped.
Process: the 6-stage brief (idea → architecture → UI design → build → QA → launch prep),
with a STOP for approval after each stage.

## Current stage

**Stage 1 — Idea and features: done, waiting for approval (STOP).**
`docs/PRODUCT.md` written; rival research in `competitor-profiles/_summary.md`.
Skills used: competitor-profiling, product-lens, llm-council (5 advisors, 3 anonymous peer reviews, then my synthesis).
Main reason to switch: a memory notebook the user can see and fix.

Decided so far:
- The product is **Kindred**, the AI character chat / roleplay app already started here.
- Reference rivals: **Tipsy** and **Character.AI**.

## What already exists (built before the staged process started)

To be studied, screenshotted and sorted into keep / fix / remove before Stage 2.

| Part | Where | State |
|---|---|---|
| Tipsy reverse-engineering study | `research/` | Committed. Reference only; nothing of Tipsy's is reused. |
| Android app "Kindred" (Kotlin, Compose, M3) | `android/` | Committed: name-only sign-in, character grid, streaming chat with Room history. |
| Chat backend (zero-dep Node proxy → local Ollama) | `backend/server.mjs` | Committed, 5 tests pass, verified live on a phone with llama3.2:3b. |
| Admin sign-in + character management panel | `backend/lib/`, `backend/admin/` | **Uncommitted.** 13 backend tests pass. Not yet tried in a browser. |
| App loads characters from the backend | `android/.../CharacterRepository.kt` | **Uncommitted.** 6 unit tests pass, debug build OK. Not yet tried on the phone. |

Known gaps in the existing code: no real accounts on the server, chat history only on the
device, no moderation or age checks, admin data stored in a JSON file.

## Environment notes

- Ollama 0.40.24 with `llama3.2:3b` installed on the dev PC; backend reached from the phone via `adb reverse tcp:8787 tcp:8787`.
- gstack 1.113.1.0 installed globally (`~/.claude/skills/gstack`) with its two default hooks; settings backup at `~/.claude/settings.json.bak-before-gstack`.
