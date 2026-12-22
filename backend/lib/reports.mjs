// Reports of AI replies, made from the app ("Report this reply") and reviewed in
// the admin panel. A report stores only what the user chose to send: the
// reported reply, a reason and an optional note.

import { randomBytes } from "node:crypto";
import fs from "node:fs/promises";
import path from "node:path";
import { ValidationError } from "./characters.mjs";

export const REPORT_REASONS = ["harmful", "sexual", "hateful", "self-harm", "wrong-character", "other"];

export class ReportStore {
  constructor(dataDir, { now = () => Date.now() } = {}) {
    this.file = path.join(dataDir, "reports.json");
    this.dataDir = dataDir;
    this.now = now;
    this.queue = Promise.resolve();
  }

  async list() {
    try {
      return JSON.parse(await fs.readFile(this.file, "utf8"));
    } catch (e) {
      if (e.code === "ENOENT") return [];
      throw e;
    }
  }

  mutate(fn) {
    const run = this.queue.then(async () => {
      const list = await this.list();
      const { list: next, result } = await fn(list);
      await fs.mkdir(this.dataDir, { recursive: true });
      const tmp = `${this.file}.${process.pid}.tmp`;
      await fs.writeFile(tmp, JSON.stringify(next, null, 2));
      await fs.rename(tmp, this.file);
      return result;
    });
    this.queue = run.catch(() => {});
    return run;
  }

  create(userId, input) {
    const reason = String(input?.reason ?? "");
    if (!REPORT_REASONS.includes(reason)) throw new ValidationError(`reason must be one of: ${REPORT_REASONS.join(", ")}`);
    const reply = String(input?.reply ?? "").trim();
    if (!reply) throw new ValidationError("reply is required");
    const report = {
      id: randomBytes(6).toString("hex"),
      createdAt: new Date(this.now()).toISOString(),
      status: "open",
      userId,
      characterId: String(input?.characterId ?? "").slice(0, 60),
      characterName: String(input?.characterName ?? "").slice(0, 60),
      reason,
      note: String(input?.note ?? "").trim().slice(0, 500),
      reply: reply.slice(0, 4000),
    };
    return this.mutate((list) => ({ list: [report, ...list], result: report }));
  }

  setStatus(ids, status) {
    if (!["open", "resolved", "dismissed"].includes(status)) throw new ValidationError("status must be open, resolved or dismissed");
    const wanted = new Set(ids);
    return this.mutate((list) => {
      let changed = 0;
      const next = list.map((r) => (wanted.has(r.id) ? (changed++, { ...r, status, reviewedAt: new Date(this.now()).toISOString() }) : r));
      return { list: next, result: changed };
    });
  }

  /** Detach a deleted user's id from their reports (the report itself stays for moderation). */
  forgetUser(userId) {
    return this.mutate((list) => ({ list: list.map((r) => (r.userId === userId ? { ...r, userId: null } : r)), result: null }));
  }
}
