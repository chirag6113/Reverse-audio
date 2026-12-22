// Admin panel + character API routes for the Kindred backend.
//
//   GET    /characters                    public: the character list the app shows
//   GET    /admin                         the panel page (sign-in or character manager)
//   GET    /admin/panel.js|panel.css      its assets
//   POST   /admin/api/login               { username, password } -> session cookie
//   POST   /admin/api/logout
//   GET    /admin/api/me                  { username } or 401
//   GET    /admin/api/characters          (signed in)
//   POST   /admin/api/characters          (signed in) create
//   PUT    /admin/api/characters/:id      (signed in) replace
//   DELETE /admin/api/characters/:id      (signed in)
//
// Mutating admin calls must be JSON and same-origin; the session cookie is
// SameSite=Strict, so another site can't drive the panel.

import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { AdminAuth, COOKIE_NAME, readCookie, sessionCookie, clearedCookie } from "./auth.mjs";
import { CharacterStore, ValidationError } from "./characters.mjs";

const PANEL_DIR = path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "admin");
const MAX_JSON_BYTES = 64 * 1024;

const SECURITY_HEADERS = {
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  "Referrer-Policy": "no-referrer",
  "Content-Security-Policy": "default-src 'self'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
};

function json(res, status, body, extra = {}) {
  res.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", ...SECURITY_HEADERS, ...extra });
  res.end(JSON.stringify(body));
}

async function readJson(req) {
  if (!String(req.headers["content-type"] ?? "").startsWith("application/json")) {
    const e = new Error("expected application/json");
    e.status = 415;
    throw e;
  }
  let size = 0;
  const chunks = [];
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_JSON_BYTES) {
      const e = new Error("request body too large");
      e.status = 413;
      throw e;
    }
    chunks.push(chunk);
  }
  try {
    return JSON.parse(Buffer.concat(chunks).toString("utf8") || "{}");
  } catch {
    const e = new Error("invalid JSON");
    e.status = 400;
    throw e;
  }
}

/** Reject cross-site requests: if the browser sent an Origin, it must be this server. */
function sameOrigin(req) {
  const origin = req.headers.origin;
  if (!origin) return true;
  try {
    return new URL(origin).host === req.headers.host;
  } catch {
    return false;
  }
}

const ASSETS = {
  "/admin": ["panel.html", "text/html; charset=utf-8"],
  "/admin/": ["panel.html", "text/html; charset=utf-8"],
  "/admin/panel.js": ["panel.js", "text/javascript; charset=utf-8"],
  "/admin/panel.css": ["panel.css", "text/css; charset=utf-8"],
};

export function createAdminRoutes(dataDir, options = {}) {
  const auth = new AdminAuth(dataDir, options);
  const store = new CharacterStore(dataDir);

  /** Returns true if it handled the request. */
  return async function handle(req, res, url) {
    const { pathname } = url;

    if (req.method === "GET" && pathname === "/characters") {
      json(res, 200, { characters: await store.list() });
      return true;
    }

    if (!pathname.startsWith("/admin")) return false;

    if (req.method === "GET" && ASSETS[pathname]) {
      const [file, type] = ASSETS[pathname];
      res.writeHead(200, { "Content-Type": type, "Cache-Control": "no-cache", ...SECURITY_HEADERS });
      res.end(await fs.readFile(path.join(PANEL_DIR, file)));
      return true;
    }

    if (!pathname.startsWith("/admin/api/")) {
      json(res, 404, { error: "not found" });
      return true;
    }

    const mutating = req.method !== "GET";
    if (mutating && !sameOrigin(req)) {
      json(res, 403, { error: "cross-origin request refused" });
      return true;
    }

    try {
      const address = req.socket.remoteAddress ?? "unknown";
      const token = readCookie(req, COOKIE_NAME);

      if (req.method === "POST" && pathname === "/admin/api/login") {
        const body = await readJson(req);
        const r = await auth.login(body.username, body.password, address);
        if (r.ok) json(res, 200, { username: r.username }, { "Set-Cookie": sessionCookie(r.token) });
        else json(res, r.status, { error: r.error });
        return true;
      }

      if (req.method === "POST" && pathname === "/admin/api/logout") {
        auth.logout(token);
        json(res, 200, { ok: true }, { "Set-Cookie": clearedCookie() });
        return true;
      }

      // Everything below needs a signed-in admin.
      const username = auth.check(token);
      if (!username) {
        json(res, 401, { error: "Please sign in." });
        return true;
      }

      if (req.method === "GET" && pathname === "/admin/api/me") {
        json(res, 200, { username });
        return true;
      }

      if (pathname === "/admin/api/characters" && req.method === "GET") {
        json(res, 200, { characters: await store.list() });
      } else if (pathname === "/admin/api/characters" && req.method === "POST") {
        json(res, 201, { character: await store.create(await readJson(req)) });
      } else if (/^\/admin\/api\/characters\/[^/]+$/.test(pathname) && (req.method === "PUT" || req.method === "DELETE")) {
        const id = decodeURIComponent(pathname.slice("/admin/api/characters/".length));
        if (req.method === "PUT") {
          const c = await store.update(id, await readJson(req));
          if (c) json(res, 200, { character: c });
          else json(res, 404, { error: "no such character" });
        } else if (await store.remove(id)) {
          json(res, 200, { ok: true });
        } else {
          json(res, 404, { error: "no such character" });
        }
      } else {
        json(res, 404, { error: "not found" });
      }
      return true;
    } catch (e) {
      if (e instanceof ValidationError) json(res, 400, { error: e.message });
      else if (e.status) json(res, e.status, { error: e.message });
      else {
        console.error("[admin]", e);
        json(res, 500, { error: "internal error" });
      }
      return true;
    }
  };
}
