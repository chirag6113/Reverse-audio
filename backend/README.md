# Kindred backend

A zero‑dependency Node streaming proxy between the Kindred Android app and a
**local Ollama model**. It builds the character's persona prompt, calls Ollama's
`/api/chat` with streaming on, and re‑emits the reply to the app as
Server‑Sent Events, token by token. No API keys, no cloud, no `npm install`.

```
phone app ──POST /chat/stream──▶ backend (this, :8787) ──▶ Ollama (:11434)
          ◀──── SSE tokens ─────                       ◀── NDJSON stream
```

## Run it

```powershell
ollama pull llama3.2:3b          # once (2.0 GB)
node backend/server.mjs          # or: cd backend; npm start
adb reverse tcp:8787 tcp:8787    # lets the phone reach the backend over USB
```

Then open any character in the app and chat.

| Env var | Default | Meaning |
|---|---|---|
| `PORT` | `8787` | Port the backend listens on (127.0.0.1 only) |
| `OLLAMA_URL` | `http://127.0.0.1:11434` | Where Ollama is |
| `OLLAMA_MODEL` | `llama3.2:3b` | Any model you've pulled, e.g. `qwen2.5:7b` |
| `MAX_HISTORY` | `30` | How many past messages go to the model |

## API

`POST /chat/stream` with JSON
`{ "character": {id, name, description, greeting}, "history": [{sender: "USER"|"CHARACTER", text}], "message": "..." }`
returns `text/event-stream`:

- `data: {"t":"<chunk>"}` for each piece of the reply
- `event: done` when the reply is complete
- `event: error` with `{"message": "..."}` if Ollama is down or the model isn't pulled

`GET /health` returns `{ ok, model, ollama }` (whether Ollama answered).

## Test

```powershell
cd backend; npm test             # node:test, uses a fake Ollama, no model needed
```

`dev/fake-ollama.mjs` is a stand‑in model for trying the app without Ollama:
`node backend/dev/fake-ollama.mjs` then run the backend with `OLLAMA_URL=http://127.0.0.1:11435`.

## Swapping providers

Only `server.mjs` knows about Ollama. Pointing the app at a cloud model (Claude,
OpenAI, …) later means changing the upstream call here; the app and its SSE
contract stay the same.
