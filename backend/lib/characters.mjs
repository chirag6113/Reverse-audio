// Character store for the Kindred backend: a JSON file in the data directory,
// seeded from seed/characters.json on first use. Writes are atomic (temp file + rename)
// and serialized, so concurrent admin edits can't interleave.

import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";

const SEED_FILE = path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "seed", "characters.json");

const LIMITS = { name: 50, tagline: 100, description: 2000, greeting: 2000, creator: 40, tag: 24, tags: 8 };

export class ValidationError extends Error {}

export function slugify(name) {
  return String(name)
    .toLowerCase()
    .normalize("NFKD")
    .replace(/[^\p{Letter}\p{Number}]+/gu, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 40) || "character";
}

/** Returns a clean character object or throws ValidationError naming the first bad field. */
export function validateCharacter(input) {
  const str = (key, { required = false } = {}) => {
    const v = input?.[key];
    if (v === undefined || v === null || String(v).trim() === "") {
      if (required) throw new ValidationError(`${key} is required`);
      return "";
    }
    if (typeof v !== "string") throw new ValidationError(`${key} must be text`);
    const t = v.trim();
    if (t.length > LIMITS[key]) throw new ValidationError(`${key} must be at most ${LIMITS[key]} characters`);
    return t;
  };

  const tagsIn = input?.tags ?? [];
  if (!Array.isArray(tagsIn)) throw new ValidationError("tags must be a list");
  const tags = [...new Set(tagsIn.map((t) => String(t).trim()).filter(Boolean))];
  if (tags.length > LIMITS.tags) throw new ValidationError(`at most ${LIMITS.tags} tags`);
  if (tags.some((t) => t.length > LIMITS.tag)) throw new ValidationError(`each tag must be at most ${LIMITS.tag} characters`);

  const accentColor = String(input?.accentColor ?? "#E23B5A").trim();
  if (!/^#[0-9a-fA-F]{6}$/.test(accentColor)) throw new ValidationError("accentColor must look like #RRGGBB");

  const image = String(input?.image ?? "").trim();
  if (image && !/^\/media\/(characters|uploads)\/[a-z0-9-]+\.(jpg|png|webp)$/.test(image)) {
    throw new ValidationError("image must be a picture uploaded in this panel");
  }

  return {
    image,
    name: str("name", { required: true }),
    tagline: str("tagline"),
    description: str("description", { required: true }),
    greeting: str("greeting", { required: true }),
    tags,
    creator: str("creator") || "@studio",
    accentColor: accentColor.toUpperCase(),
  };
}

export class CharacterStore {
  constructor(dataDir) {
    this.file = path.join(dataDir, "characters.json");
    this.dataDir = dataDir;
    this.queue = Promise.resolve();
  }

  async list() {
    try {
      return JSON.parse(await fs.readFile(this.file, "utf8"));
    } catch (e) {
      if (e.code !== "ENOENT") throw e;
      return JSON.parse(await fs.readFile(SEED_FILE, "utf8"));
    }
  }

  async get(id) {
    return (await this.list()).find((c) => c.id === id) ?? null;
  }

  /** Runs fn(list) -> { list, result } under a lock and saves the new list. */
  mutate(fn) {
    const run = this.queue.then(async () => {
      const { list, result } = await fn(await this.list());
      await fs.mkdir(this.dataDir, { recursive: true });
      const tmp = `${this.file}.${process.pid}.tmp`;
      await fs.writeFile(tmp, JSON.stringify(list, null, 2));
      await fs.rename(tmp, this.file);
      return result;
    });
    this.queue = run.catch(() => {});
    return run;
  }

  create(input) {
    const clean = validateCharacter(input);
    return this.mutate((list) => {
      const base = slugify(clean.name);
      let id = base;
      for (let n = 2; list.some((c) => c.id === id); n++) id = `${base}-${n}`;
      const character = { id, ...clean };
      return { list: [...list, character], result: character };
    });
  }

  update(id, input) {
    const clean = validateCharacter(input);
    return this.mutate((list) => {
      const i = list.findIndex((c) => c.id === id);
      if (i < 0) return { list, result: null };
      const character = { id, ...clean };
      const next = [...list];
      next[i] = character;
      return { list: next, result: character };
    });
  }

  remove(id) {
    return this.mutate((list) => {
      const next = list.filter((c) => c.id !== id);
      return { list: next, result: next.length !== list.length };
    });
  }
}
