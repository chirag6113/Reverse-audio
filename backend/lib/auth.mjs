// Admin authentication for the Kindred backend panel. Zero dependencies.
//
// - One admin account, stored in <dataDir>/admin.json as { username, salt, hash }.
//   The password itself is never stored: hash = scrypt(password, salt, 64).
// - Sessions are random 256-bit tokens kept in memory (a restart signs admins out),
//   sent as an HttpOnly, SameSite=Strict cookie, expiring after SESSION_TTL_MS.
// - Repeated failed logins from one address lock that address out briefly.

import { randomBytes, scrypt as scryptCb, timingSafeEqual } from "node:crypto";
import { promisify } from "node:util";
import fs from "node:fs/promises";
import path from "node:path";

const scrypt = promisify(scryptCb);

export const COOKIE_NAME = "kindred_admin";
export const SESSION_TTL_MS = 12 * 60 * 60 * 1000;
export const MAX_FAILURES = 5;
export const LOCKOUT_MS = 60 * 1000;
export const MIN_PASSWORD_LENGTH = 10;

export async function hashPassword(password, salt = randomBytes(16)) {
  const hash = await scrypt(String(password), salt, 64);
  return { salt: salt.toString("hex"), hash: hash.toString("hex") };
}

export async function verifyPassword(password, record) {
  if (!record?.salt || !record?.hash) return false;
  const expected = Buffer.from(record.hash, "hex");
  const actual = await scrypt(String(password), Buffer.from(record.salt, "hex"), expected.length);
  return timingSafeEqual(actual, expected);
}

export function adminFile(dataDir) {
  return path.join(dataDir, "admin.json");
}

export async function readAdmin(dataDir) {
  try {
    return JSON.parse(await fs.readFile(adminFile(dataDir), "utf8"));
  } catch (e) {
    if (e.code === "ENOENT") return null;
    throw e;
  }
}

export async function writeAdmin(dataDir, username, password) {
  if (!/^[a-zA-Z0-9._-]{3,32}$/.test(username)) {
    throw new Error("Username must be 3-32 letters, digits, dot, dash or underscore.");
  }
  if (String(password).length < MIN_PASSWORD_LENGTH) {
    throw new Error(`Password must be at least ${MIN_PASSWORD_LENGTH} characters.`);
  }
  await fs.mkdir(dataDir, { recursive: true });
  const record = { username, ...(await hashPassword(password)), updatedAt: new Date().toISOString() };
  const file = adminFile(dataDir);
  const tmp = `${file}.${process.pid}.tmp`;
  await fs.writeFile(tmp, JSON.stringify(record, null, 2), { mode: 0o600 });
  await fs.rename(tmp, file);
}

/** In-memory sessions plus a per-address failed-login limiter. */
export class AdminAuth {
  constructor(dataDir, { now = () => Date.now() } = {}) {
    this.dataDir = dataDir;
    this.now = now;
    this.sessions = new Map(); // token -> { username, expires }
    this.failures = new Map(); // address -> { count, lockedUntil }
  }

  isLockedOut(address) {
    const f = this.failures.get(address);
    return Boolean(f && f.lockedUntil > this.now());
  }

  /** Returns { ok, token?, error?, status } */
  async login(username, password, address) {
    if (this.isLockedOut(address)) {
      return { ok: false, status: 429, error: "Too many failed attempts. Try again in a minute." };
    }
    const admin = await readAdmin(this.dataDir);
    if (!admin) {
      return { ok: false, status: 503, error: "No admin account yet. Run: node backend/setup-admin.mjs" };
    }
    // Always run the hash, so a wrong username costs the same time as a wrong password.
    const passwordOk = await verifyPassword(String(password ?? ""), admin);
    if (!passwordOk || String(username ?? "") !== admin.username) {
      const f = this.failures.get(address) ?? { count: 0, lockedUntil: 0 };
      f.count += 1;
      if (f.count >= MAX_FAILURES) {
        f.lockedUntil = this.now() + LOCKOUT_MS;
        f.count = 0;
      }
      this.failures.set(address, f);
      return { ok: false, status: 401, error: "Wrong username or password." };
    }
    this.failures.delete(address);
    const token = randomBytes(32).toString("hex");
    this.sessions.set(token, { username: admin.username, expires: this.now() + SESSION_TTL_MS });
    return { ok: true, status: 200, token, username: admin.username };
  }

  /** The signed-in username for a session token, or null. */
  check(token) {
    if (!token) return null;
    const s = this.sessions.get(token);
    if (!s) return null;
    if (s.expires <= this.now()) {
      this.sessions.delete(token);
      return null;
    }
    return s.username;
  }

  logout(token) {
    if (token) this.sessions.delete(token);
  }
}

export function readCookie(req, name) {
  const header = req.headers.cookie ?? "";
  for (const part of header.split(";")) {
    const i = part.indexOf("=");
    if (i < 0) continue;
    if (part.slice(0, i).trim() === name) return decodeURIComponent(part.slice(i + 1).trim());
  }
  return null;
}

export function sessionCookie(token) {
  const maxAge = Math.floor(SESSION_TTL_MS / 1000);
  return `${COOKIE_NAME}=${token}; HttpOnly; SameSite=Strict; Path=/admin; Max-Age=${maxAge}`;
}

export function clearedCookie() {
  return `${COOKIE_NAME}=; HttpOnly; SameSite=Strict; Path=/admin; Max-Age=0`;
}
