// Live chat connection: GET /v1/ws (WebSocket), used by the story screen and Foli's chat.
// Signed in with the same `Authorization: Bearer` header as the rest of the API, and it calls the same
// handlers, so credits, ages, limits and safety checks are identical to HTTP. HTTP stays as the app's backup.
//
// App → server   { type: "turn", id, playthroughId, text } · { type: "regenerate", id, playthroughId }
//                { type: "foli", id, message | quick, screen, history } · { type: "buddy", id, message }
// Server → app   { type: "ready" }
//                { type: "working", id }                     accepted, writing
//                { type: "partial", id, scene?, dialogue? }  or  { type: "partial", id, reply }
//                { type: "reset", id }                       forget the partial text (a new attempt follows, or an error)
//                { type: "done", id, result }                same body as the HTTP endpoint
//                { type: "error", id, status, error, message, credits? }

import { WebSocketServer } from "ws";
import { HttpError } from "./errors.mjs";

const MAX_SOCKETS_PER_USER = 4;
const MAX_MESSAGES = 20; // per WINDOW_MS, per connection
const WINDOW_MS = 10_000;
const HEARTBEAT_MS = 25_000;

function refuse(socket, status, text) {
  socket.end(`HTTP/1.1 ${status} ${text}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`);
}

export function attachLive(server, { auth, turn, foli, buddy }, { onChatOpened = () => {} } = {}) {
  const wss = new WebSocketServer({ noServer: true, maxPayload: 8 * 1024 });

  server.on("upgrade", (req, socket, head) => {
    socket.on("error", () => {});
    if (new URL(req.url, "http://localhost").pathname !== "/v1/ws") return refuse(socket, 404, "Not Found");
    let user;
    try { user = auth(req); } catch { return refuse(socket, 401, "Unauthorized"); }
    const open = [...wss.clients].filter((c) => c.userId === user.id).length;
    if (open >= MAX_SOCKETS_PER_USER) return refuse(socket, 429, "Too Many Requests");
    wss.handleUpgrade(req, socket, head, (ws) => {
      ws.userId = user.id;
      connected(ws, req);
    });
  });

  function connected(ws, req) {
    ws.alive = true;
    ws.on("pong", () => { ws.alive = true; });
    ws.on("error", () => ws.terminate());
    const send = (msg) => { if (ws.readyState === ws.OPEN) ws.send(JSON.stringify(msg)); };
    let recent = [];

    ws.on("message", async (data, isBinary) => {
      const t = Date.now();
      recent = recent.filter((x) => t - x < WINDOW_MS);
      recent.push(t);
      if (recent.length > MAX_MESSAGES) return ws.close(1008, "too many messages");

      let msg;
      try { msg = isBinary ? null : JSON.parse(data.toString("utf8")); } catch { msg = null; }
      const id = typeof msg?.id === "string" ? msg.id.slice(0, 40) : "";
      if (!id) return send({ type: "error", id: "", status: 400, error: "invalid", message: "Invalid message." });

      const live = { onPartial: (p, { again = false } = {}) => send(p ? { type: "partial", id, ...p } : { type: "reset", id, ...(again ? { again } : {}) }) };
      try {
        send({ type: "working", id });
        let out;
        if (msg.type === "turn") out = await turn(req, { text: msg.text }, String(msg.playthroughId ?? ""), false, live);
        else if (msg.type === "regenerate") out = await turn(req, {}, String(msg.playthroughId ?? ""), true, live);
        else if (msg.type === "foli") out = await foli(req, msg, live);
        else if (msg.type === "buddy") out = await buddy(req, msg, live);
        else throw new HttpError(400, "invalid", "Unknown message type.");
        send({ type: "done", id, result: out[1] });
      } catch (e) {
        if (!(e instanceof HttpError)) console.error("[live]", e);
        const err = e instanceof HttpError ? e : new HttpError(500, "internal", "Something went wrong on our side.");
        send({ type: "error", id, status: err.status, error: err.code, message: err.message, ...err.extra });
        if (err.status === 401) ws.close(4401, "signed out");
      }
    });
    send({ type: "ready" });
    onChatOpened();
  }

  // Phones drop off networks without saying goodbye: clear out connections that stop answering.
  const heartbeat = setInterval(() => {
    for (const ws of wss.clients) {
      if (!ws.alive) { ws.terminate(); continue; }
      ws.alive = false;
      ws.ping();
    }
  }, HEARTBEAT_MS);
  heartbeat.unref();

  const close = server.close.bind(server);
  server.close = (cb) => {
    clearInterval(heartbeat);
    for (const ws of wss.clients) ws.terminate();
    return close(cb);
  };
}
