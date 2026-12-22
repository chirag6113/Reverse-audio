// App users for the Kindred backend. Zero dependencies.
//
// Sign-in is name-only by design (no Google, no passwords yet), so each install
// gets a random server-issued token. Everything the server limits or records is
// keyed to that token: the daily message allowance and the user's reports.
// Message text is never stored here.

import { randomBytes, createHash } from "node:crypto";
import fs from "node:fs/promises";
import path from "node:path";

export const DAILY_MESSAGE_LIMIT = Number(process.env.DAILY_MESSAGE_LIMIT ?? 60);
export const SESSIONS_PER_ADDRESS_PER_DAY = Number(process.env.SESSIONS_PER_ADDRESS_PER_DAY ?? 10);

const dayKey = (now) => new Date(now).toISOString().slice(0, 10); // UTC day
const hash = (token) => createHash("sha256").update(token).digest("hex");

/** Next UTC midnight, when allowances reset. */
export function resetsAt(now) {
  const d = new Date(now);
  return new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + 1)).toISOString();
}

export class UserStore {
  constructor(dataDir, { now = () => Date.now(), dailyLimit = DAILY_MESSAGE_LIMIT, sessionsPerAddress = SESSIONS_PER_ADDRESS_PER_DAY } = {}) {
    this.file = path.join(dataDir, "users.json");
    this.dataDir = dataDir;
    this.now = now;
    this.dailyLimit = dailyLimit;
    this.sessionsPerAddress = sessionsPerAddress;
    this.queue = Promise.resolve();
    this.newSessions = new Map(); // address -> { day, count }  (memory only)
  }

  async load() {
    try {
      return JSON.parse(await fs.readFile(this.file, "utf8"));
    } catch (e) {
      if (e.code === "ENOENT") return { users: {} };
      throw e;
    }
  }

  /** Serialized read-modify-write; fn(db) returns a result and may mutate db. */
  mutate(fn) {
    const run = this.queue.then(async () => {
      const db = await this.load();
      const result = await fn(db);
      await fs.mkdir(this.dataDir, { recursive: true });
      const tmp = `${this.file}.${process.pid}.tmp`;
      await fs.writeFile(tmp, JSON.stringify(db, null, 2));
      await fs.rename(tmp, this.file);
      return result;
    });
    this.queue = run.catch(() => {});
    return run;
  }

  /** Creates a user and returns its token. Only the token's hash is stored. */
  async create(name, address) {
    const day = dayKey(this.now());
    const seen = this.newSessions.get(address);
    const count = seen?.day === day ? seen.count : 0;
    if (count >= this.sessionsPerAddress) {
      const e = new Error("Too many new sign-ins from this network today. Try again tomorrow.");
      e.status = 429;
      throw e;
    }
    this.newSessions.set(address, { day, count: count + 1 });

    const clean = String(name ?? "").trim().slice(0, 40) || "Guest";
    const token = randomBytes(32).toString("hex");
    const id = randomBytes(8).toString("hex");
    await this.mutate((db) => {
      db.users[hash(token)] = { id, name: clean, createdAt: new Date(this.now()).toISOString(), usage: { day, count: 0 } };
    });
    return { token, id, name: clean };
  }

  async find(token) {
    if (!token) return null;
    const db = await this.load();
    return db.users[hash(token)] ?? null;
  }

  usageOf(user) {
    const day = dayKey(this.now());
    const used = user.usage?.day === day ? user.usage.count : 0;
    return { used, limit: this.dailyLimit, remaining: Math.max(0, this.dailyLimit - used), resetsAt: resetsAt(this.now()) };
  }

  /** Counts one message if the allowance allows it. Returns { ok, usage }. */
  consume(token) {
    return this.mutate((db) => {
      const user = db.users[hash(token)];
      if (!user) return { ok: false, usage: null };
      const day = dayKey(this.now());
      if (user.usage?.day !== day) user.usage = { day, count: 0 };
      if (user.usage.count >= this.dailyLimit) return { ok: false, usage: this.usageOf(user) };
      user.usage.count += 1;
      return { ok: true, usage: this.usageOf(user) };
    });
  }

  /** Gives back a message that never got a reply (model down, empty reply). */
  refund(token) {
    return this.mutate((db) => {
      const user = db.users[hash(token)];
      if (user?.usage?.count > 0 && user.usage.day === dayKey(this.now())) user.usage.count -= 1;
    });
  }

  /** Deletes the user record. Returns the deleted user's id, or null. */
  remove(token) {
    return this.mutate((db) => {
      const key = hash(token);
      const user = db.users[key];
      delete db.users[key];
      return user?.id ?? null;
    });
  }

  async count() {
    return Object.keys((await this.load()).users).length;
  }
}

export function bearer(req) {
  const h = req.headers.authorization ?? "";
  return h.startsWith("Bearer ") ? h.slice(7).trim() : null;
}
