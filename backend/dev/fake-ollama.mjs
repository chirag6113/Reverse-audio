// Dev stand-in for Ollama's /api/chat, for testing the app + proxy without a model.
// Streams NDJSON like Ollama does, and echoes which character the system prompt named.
//   node backend/dev/fake-ollama.mjs            (listens on 127.0.0.1:11435)
//   OLLAMA_URL=http://127.0.0.1:11435 node backend/server.mjs
import http from "node:http";

const port = Number(process.env.PORT ?? 11435);

http
  .createServer(async (req, res) => {
    if (req.url === "/api/tags") {
      res.writeHead(200, { "Content-Type": "application/json" });
      return res.end(JSON.stringify({ models: [{ name: "fake" }] }));
    }
    let raw = "";
    for await (const c of req) raw += c;
    const body = JSON.parse(raw || "{}");
    const name = /You are ([^,]+),/.exec(body.messages?.[0]?.content ?? "")?.[1] ?? "someone";
    const last = body.messages?.at(-1)?.content ?? "";
    const reply = `(stand-in model) I'm ${name}. You said "${last}", and I'm streaming this back word by word.`;

    res.writeHead(200, { "Content-Type": "application/x-ndjson" });
    for (const word of reply.split(" ")) {
      res.write(JSON.stringify({ message: { role: "assistant", content: word + " " }, done: false }) + "\n");
      await new Promise((r) => setTimeout(r, 120));
    }
    res.end(JSON.stringify({ message: { role: "assistant", content: "" }, done: true }) + "\n");
  })
  .listen(port, "127.0.0.1", () => console.log(`fake ollama on http://127.0.0.1:${port}`));
