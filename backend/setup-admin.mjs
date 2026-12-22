// Create or reset the Kindred admin account.
//   node backend/setup-admin.mjs
// Prompts for a username and a password (typed twice, not shown on screen) and
// stores only a salted scrypt hash in <DATA_DIR>/admin.json.

import readline from "node:readline";
import { writeAdmin, MIN_PASSWORD_LENGTH } from "./lib/auth.mjs";
import { defaultDataDir } from "./lib/paths.mjs";

function ask(question) {
  const rl = readline.createInterface({ input: process.stdin, output: process.stdout });
  return new Promise((resolve) => rl.question(question, (a) => { rl.close(); resolve(a.trim()); }));
}

function askHidden(question) {
  return new Promise((resolve, reject) => {
    const stdin = process.stdin;
    if (!stdin.isTTY) return reject(new Error("Run this in an interactive terminal."));
    process.stdout.write(question);
    let value = "";
    stdin.setRawMode(true);
    stdin.resume();
    stdin.setEncoding("utf8");
    const onData = (ch) => {
      if (ch === "\r" || ch === "\n" || ch === "\u0004") {
        stdin.setRawMode(false);
        stdin.pause();
        stdin.removeListener("data", onData);
        process.stdout.write("\n");
        resolve(value);
      } else if (ch === "\u0003") {
        stdin.setRawMode(false);
        process.stdout.write("\n");
        process.exit(130);
      } else if (ch === "\u007f" || ch === "\b") {
        value = value.slice(0, -1);
      } else {
        value += ch;
      }
    };
    stdin.on("data", onData);
  });
}

const dataDir = process.env.DATA_DIR ?? defaultDataDir();
console.log(`Kindred admin setup (stored in ${dataDir})`);
const username = (await ask("Admin username [admin]: ")) || "admin";
const password = await askHidden(`Password (min ${MIN_PASSWORD_LENGTH} characters): `);
const again = await askHidden("Repeat password: ");
if (password !== again) {
  console.error("Passwords don't match. Nothing was saved.");
  process.exit(1);
}
try {
  await writeAdmin(dataDir, username, password);
  console.log(`Saved. Sign in at http://127.0.0.1:${process.env.PORT ?? 8787}/admin as "${username}".`);
  console.log("(Restart the backend if it was running, to sign out any old sessions.)");
} catch (e) {
  console.error(`Not saved: ${e.message}`);
  process.exit(1);
}
