// Product analytics: what happened, when, to which account. No free text and nothing personal.
// When an account is deleted its events stay as anonymous counts (user_id becomes NULL).

import { now } from "./db.mjs";

/** The few events only the app can know about. Everything else is recorded by the server itself. */
export const APP_EVENTS = ["eggs_viewed", "egg_previewed", "journal_opened", "hatch_opened", "evolution_opened"];

export function track(db, userId, name, props = {}) {
  db.prepare("INSERT INTO events (user_id, name, props, day, created_at) VALUES (?,?,?,?,?)")
    .run(userId, name, JSON.stringify(props), now().slice(0, 10), now());
}
