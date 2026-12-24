# Kindred backend

The server behind the Kindred app: stories, accounts, credits, safety, buddies, Foli the guide, and the admin panel.
Node 22.13+ with SQLite built in. One dependency: [`ws`](https://github.com/websockets/ws) for the live chat connection.

```
app ──HTTP /v1/*──────▶ backend (:8787) ──▶ Ollama (:11434), the local AI model
    ◀─WebSocket /v1/ws─▶                └──▶ OpenAI, only if the local model fails and OPENAI_API_KEY is set
browser ──/admin──────▶
```

## Run it

```powershell
ollama pull llama3.2:3b          # once (2 GB)
cd backend; npm install          # once
npm run setup-admin              # once: choose the admin panel's password
npm start
adb reverse tcp:8787 tcp:8787    # lets a phone on USB reach the backend
```

Admin panel: http://127.0.0.1:8787/admin

| Env var | Default | Meaning |
|---|---|---|
| `PORT`, `HOST` | `8787`, `127.0.0.1` | Where it listens |
| `DATA_DIR` | `backend/data` | Database, uploads and the admin account |
| `OLLAMA_URL` | `http://127.0.0.1:11434` | Where Ollama is |
| `OPENAI_API_KEY` | none | Turns the fallback model on. Server only, never in the app or git |

Models, credits, limits and prompts are changed in the admin panel, not in code.

## Live chat (`/v1/ws`)

One WebSocket serves the story chat and Foli's chat. It takes the same `Authorization: Bearer` token and runs the same
handlers as HTTP, so credits, ages, limits and safety are identical. The message format is at the top of `lib/live.mjs`.

- Words are streamed as the model writes them. The explicit-content check runs on every piece before it is sent.
- `reset` says that the words sent so far don't count. With `again: true` new ones follow, so the app keeps the old words
  on screen until they arrive; without it the reply was withdrawn. This is what keeps the chat from flashing.
- One reply at a time per story, so a double tap or a second phone can't spend two credits on one line.
- If the phone drops off, the reply is still finished, saved and charged once; the app asks for it when it's back.
- Limits: 4 connections per player, 20 messages per 10 seconds, 8 KB per message.

## Foli (`lib/companion.mjs`)

`GET /v1/companion/hint` gives a tip for the current screen and `POST /v1/companion/chat` answers messages. Tips and quick
questions come from real data without the AI. Free text goes to the AI with a list of the stories this player may open;
a story button appears only if the reply names one of them. Chat is free, with a daily limit (admin → Settings).
Messages aren't stored, only how many were sent today.

## Buddies (`lib/buddy/`)

Six eggs, hatching, growing up, the bond, memories, daily moments and the buddy's chat, all under `/v1/buddy/*`.
The rules, tables and how the AI is briefed: [`docs/COMPANION.md`](../docs/COMPANION.md). The database upgrades itself
on the first start; only new tables and stories are added. Still, copy `data/kindred.db*` somewhere safe first.

## Stories (`lib/stories.mjs`)

Twenty stories ship with the server. `SEED_STORIES` go into an empty database, `MORE_STORIES` are added once by the
upgrade to version 4, also to databases that are already in use. From then on the database is the truth: edit stories in
the admin panel, not in the file. To ship more, add a new list to `CONTENT` in `lib/db.mjs` with the next version.

18+ stories are hidden and blocked for players under 18. In the stories they can open, the AI is told not to write
romance for them.

## Test

```powershell
npm test                         # fake model servers, so Ollama isn't needed
```
