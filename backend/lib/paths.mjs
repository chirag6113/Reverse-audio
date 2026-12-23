import path from "node:path";
import { fileURLToPath } from "node:url";

/** backend/data — runtime data (admin account, edited characters). Git-ignored. */
export function defaultDataDir() {
  return path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "data");
}
