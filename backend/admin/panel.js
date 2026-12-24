// Kindred admin panel. Plain JS, no dependencies. Every value from the server is
// put on the page with textContent (never innerHTML), and the CSP forbids inline code.
"use strict";

// ---------------------------------------------------------------- helpers
const app = document.getElementById("app");

function h(tag, attrs, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs ?? {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k.startsWith("on")) el.addEventListener(k.slice(2), v);
    else if (k === "class") el.className = v;
    else if (k === "value") el.value = v;
    else if (k === "checked") el.checked = Boolean(v);
    else el.setAttribute(k, v === true ? "" : v);
  }
  for (const kid of kids.flat(Infinity)) {
    if (kid === null || kid === undefined || kid === false) continue;
    el.append(kid instanceof Node ? kid : document.createTextNode(String(kid)));
  }
  return el;
}
/** replaceChildren that skips null/false and flattens arrays (plain replaceChildren prints "null"). */
const fill = (el, ...kids) => el.replaceChildren(...kids.flat(Infinity).filter((k) => k !== null && k !== undefined && k !== false));
// Simple line icons drawn for this panel (24×24, stroke). Decorative: hidden from screen readers.
const ICONS = {
  overview: "M4 4h7v7H4z M13 4h7v7h-7z M4 13h7v7H4z M13 13h7v7h-7z",
  stories: "M3 5h6a3 3 0 0 1 3 3v12a2 2 0 0 0-2-2H3z M21 5h-6a3 3 0 0 0-3 3v12a2 2 0 0 1 2-2h7z",
  categories: "M3 12V4h8l10 10-8 8z M8 8.5a.5.5 0 1 0 0-1 .5.5 0 0 0 0 1",
  users: "M16 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M4 21a8 8 0 0 1 16 0",
  companions: "M12 3c4 0 7 5.2 7 10a7 7 0 0 1-14 0c0-4.8 3-10 7-10z M6 12l3 2 3-2.5 3 2.5 3-2",
  reports: "M5 21V4h12l-2.5 4L17 12H5",
  analytics: "M3 20h18 M6 20v-7 M11 20V5 M16 20v-10",
  ai: "M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8z M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8z",
  settings: "M4 7h9 M17 7h3 M4 17h3 M11 17h9 M15 5v4 M9 15v4",
  bolt: "M13 2L4 14h7l-1 8 9-12h-7z",
  clock: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18 M12 7v5l3 2",
  alert: "M12 3l10 18H2z M12 10v4 M12 17.5v.5",
  play: "M8 5v14l11-7z",
  chat: "M4 5h16v11H9l-5 4z",
  inbox: "M3 13l3-8h12l3 8v6H3z M3 13h5l1 2h6l1-2h5",
  covers: "M4 4h6v7H4z M14 4h6v7h-6z M4 14h6v6H4z M14 14h6v6h-6z",
  list: "M8 6h13 M8 12h13 M8 18h13 M3.5 6h.01 M3.5 12h.01 M3.5 18h.01",
  menu: "M4 7h16 M4 12h16 M4 17h16",
};
function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24"); svg.setAttribute("class", "icon"); svg.setAttribute("aria-hidden", "true"); svg.setAttribute("focusable", "false");
  const p = document.createElementNS("http://www.w3.org/2000/svg", "path");
  p.setAttribute("d", ICONS[name] ?? ""); svg.append(p);
  return svg;
}
const fmt = new Intl.NumberFormat();
const n = (v) => fmt.format(Number(v) || 0);
const when = (iso) => (iso ? new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" }) : "—");
const day = (iso) => (iso ? new Date(iso + (iso.length === 10 ? "T00:00:00Z" : "")).toLocaleDateString(undefined, { dateStyle: "medium" }) : "—");
const pct = (a, b) => (b ? Math.round((a / b) * 100) : 0);
const some = (v, one, many = `${one}s`) => `${n(v)} ${Number(v) === 1 ? one : many}`;
function ageFrom(birth) {
  if (!birth) return "—";
  const b = new Date(birth + "T00:00:00Z"), t = new Date();
  let a = t.getUTCFullYear() - b.getUTCFullYear();
  if (t.getUTCMonth() < b.getUTCMonth() || (t.getUTCMonth() === b.getUTCMonth() && t.getUTCDate() < b.getUTCDate())) a--;
  return a;
}

class ApiError extends Error {
  constructor(status, message) { super(message.charAt(0).toUpperCase() + message.slice(1)); this.status = status; }
}
async function api(method, path, body) {
  let res;
  try {
    res = await fetch(path, {
      method, credentials: "same-origin",
      headers: body ? { "Content-Type": "application/json" } : {},
      body: body ? JSON.stringify(body) : undefined,
    });
  } catch {
    throw new ApiError(0, "Can't reach the server. Is it running?");
  }
  const data = await res.json().catch(() => ({}));
  if (res.status === 401 && path !== "/admin/api/login") {
    state.user = null;
    renderLogin("Your session ended. Please sign in again.");
    throw new ApiError(401, "Please sign in.");
  }
  if (!res.ok) throw new ApiError(res.status, data.error || `Request failed (${res.status})`);
  return data;
}

function toast(msg, kind = "ok") {
  const t = h("div", { class: `toast ${kind}` }, msg);
  document.getElementById("toasts").append(t);
  setTimeout(() => t.remove(), kind === "err" ? 6000 : 3000);
}

/** Resolves true/false. Destructive actions always go through this. */
function confirmBox({ title, body, ok = "Confirm", danger = false }) {
  return new Promise((resolve) => {
    const d = h("dialog", {},
      h("h2", {}, title),
      h("p", {}, body),
      h("div", { class: "buttons" },
        h("button", { class: "btn", type: "button", onclick: () => d.close("cancel") }, "Cancel"),
        h("button", { class: `btn ${danger ? "danger" : "primary"}`, type: "button", onclick: () => d.close("ok") }, ok)));
    d.addEventListener("close", () => { resolve(d.returnValue === "ok"); d.remove(); });
    document.body.append(d);
    d.showModal();
  });
}

// ---------------------------------------------------------------- state & routing
const state = { user: null, openReports: 0, dirty: false };

const MENU = [
  ["", [["overview", "Overview"]]],
  ["What players see", [["stories", "Stories"], ["categories", "Categories"], ["companions", "Companions"]]],
  ["Players", [["users", "Players"], ["reports", "Reports"]]],
  ["How it's going", [["analytics", "Story analytics"], ["ai", "AI usage"]]],
  ["Server", [["settings", "Settings"]]],
];
const ROUTES = MENU.flatMap(([, items]) => items);

function currentRoute() {
  const parts = location.hash.replace(/^#\/?/, "").split("/").filter(Boolean);
  return { name: parts[0] || "overview", arg: parts[1] };
}

let lastHash = location.hash;
window.addEventListener("hashchange", async () => {
  document.querySelectorAll("dialog[open]").forEach((d) => d.close()); // an edit window belongs to the page it was opened on
  if (state.dirty) {
    const leave = await confirmBox({ title: "Leave without saving?", body: "Your unsaved changes will be lost.", ok: "Leave", danger: true });
    if (!leave) { history.replaceState(null, "", lastHash || "#/overview"); return; }
    state.dirty = false;
  }
  lastHash = location.hash;
  route();
});
window.addEventListener("beforeunload", (e) => { if (state.dirty) e.preventDefault(); });

async function boot() {
  try {
    const me = await fetch("/admin/api/me", { credentials: "same-origin" });
    if (me.ok) { const m = await me.json(); state.user = m.username; state.openReports = m.openReports; route(); }
    else renderLogin();
  } catch {
    fill(app, h("p", { class: "boot" }, "Can't reach the Kindred server. Start it and reload this page."));
  }
}

// ---------------------------------------------------------------- sign in
function renderLogin(message) {
  state.dirty = false;
  const err = h("div", { class: "error-box", hidden: !message }, message ?? "");
  const user = h("input", { type: "text", name: "username", autocomplete: "username", required: true });
  const pass = h("input", { type: "password", name: "password", autocomplete: "current-password", required: true });
  const submit = h("button", { class: "btn primary", type: "submit" }, "Sign in");
  const form = h("form", {
    onsubmit: async (e) => {
      e.preventDefault();
      submit.disabled = true; err.hidden = true;
      try {
        const r = await api("POST", "/admin/api/login", { username: user.value.trim(), password: pass.value });
        state.user = r.username;
        if (!location.hash) location.hash = "#/overview"; else route();
      } catch (ex) {
        err.textContent = ex.message; err.hidden = false; pass.value = ""; pass.focus();
      } finally { submit.disabled = false; }
    },
  },
  h("img", { class: "foli", src: "/admin/foli-wave.webp", alt: "" }),
  h("h1", {}, "Kindred admin"),
  h("p", {}, "Sign in with the account made by setup-admin."),
  err,
  h("div", { class: "field" }, h("label", {}, "Username", user)),
  h("div", { class: "field" }, h("label", {}, "Password", pass)),
  submit);
  const art = h("div", { class: "art", "aria-hidden": "true" }, ["vivienne", "caelum", "juno"].map((who) => h("img", { src: `/media/characters/${who}.jpg`, alt: "" })));
  fill(app, h("div", { class: "login" }, art, form));
  user.focus();
}

// ---------------------------------------------------------------- shell
function shell(content) {
  const { name } = currentRoute();
  const nav = h("nav", { class: "nav", id: "menu", "aria-label": "Sections" }, MENU.map(([group, items]) => [
    group ? h("h2", {}, group) : null,
    items.map(([id, label]) => h("a", { href: `#/${id}`, class: name === id ? "active" : null, "aria-current": name === id ? "page" : null },
      icon(id), label, id === "reports" && state.openReports ? h("span", { class: "count" }, n(state.openReports)) : null))]));
  const menu = h("button", { class: "btn small menu", type: "button", "aria-expanded": "false", "aria-controls": "menu",
    onclick: () => { const open = side.classList.toggle("open"); menu.setAttribute("aria-expanded", String(open)); } }, icon("menu"), "Menu");
  const side = h("aside", { class: "side" },
    h("a", { class: "brand", href: "#/overview" }, h("img", { src: "/admin/icon.png", alt: "" }), h("div", {}, h("b", {}, "Kindred"), h("small", {}, "Admin panel"))),
    menu, nav,
    h("div", { class: "who" }, h("span", {}, "Signed in as", h("b", {}, state.user)),
      h("button", {
        class: "btn small", type: "button",
        onclick: async () => {
          if (state.dirty && !(await confirmBox({ title: "Sign out without saving?", body: "Your unsaved changes will be lost.", ok: "Sign out", danger: true }))) return;
          await fetch("/admin/api/logout", { method: "POST", credentials: "same-origin" });
          state.user = null; state.dirty = false; renderLogin("You're signed out.");
        },
      }, "Sign out")));
  fill(app, h("div", { class: "shell" }, side, h("main", { id: "main" }, content)));
}

function header(title, sub, ...actions) {
  return h("div", { class: "head" }, h("div", {}, h("h1", {}, title), sub ? h("p", {}, sub) : null), h("div", { class: "actions" }, actions));
}

function loading() { return h("p", { class: "muted" }, "Loading…"); }
function failed(e, retry) {
  return h("div", { class: "card" }, h("h2", {}, "Couldn't load this page"), h("p", { class: "sub" }, e.message),
    h("button", { class: "btn", type: "button", onclick: retry }, "Try again"));
}

async function route() {
  if (!state.user) return renderLogin();
  const { name, arg } = currentRoute();
  const view = VIEWS[name] ?? VIEWS.overview;
  shell(loading());
  document.title = `${(ROUTES.find((r) => r[0] === name) ?? ["", "Overview"])[1]} · Kindred admin`;
  try {
    const node = await view(arg);
    if (currentRoute().name === name) fill(document.getElementById("main"), node);
    refreshReportCount();
  } catch (e) {
    if (e.status === 401) return;
    fill(document.getElementById("main"), failed(e, route));
  }
}

async function refreshReportCount() {
  try {
    const o = await api("GET", "/admin/api/me");
    state.openReports = o.openReports;
    const link = document.querySelector('.nav a[href="#/reports"]');
    if (link) {
      link.querySelector(".count")?.remove();
      if (o.openReports) link.append(h("span", { class: "count" }, n(o.openReports)));
    }
  } catch { /* the badge is a convenience; ignore */ }
}

// ---------------------------------------------------------------- small table helper
/** columns: [{ label, key?, num?, sort?(row) => value, cell(row) => node }] */
function dataTable({ columns, rows, empty, onRow, initialSort }) {
  let sort = initialSort ?? null; // { i, dir }
  const wrap = h("div", { class: "table-wrap" });
  function draw() {
    let list = rows.slice();
    if (sort) {
      const c = columns[sort.i];
      list.sort((a, b) => {
        const x = c.sort(a), y = c.sort(b);
        return (x > y ? 1 : x < y ? -1 : 0) * sort.dir;
      });
    }
    const thead = h("thead", {}, h("tr", {}, columns.map((c, i) => h("th", {
      class: [c.num ? "num" : "", c.sort ? "sortable" : ""].join(" ").trim() || null,
      scope: "col",
      "aria-sort": sort?.i === i ? (sort.dir > 0 ? "ascending" : "descending") : null,
      onclick: c.sort ? () => { sort = { i, dir: sort?.i === i ? -sort.dir : (c.num ? -1 : 1) }; draw(); } : null,
    }, c.label, sort?.i === i ? h("span", { class: "arrow" }, sort.dir > 0 ? " ↑" : " ↓") : null))));
    const tbody = h("tbody", {}, list.length ? list.map((r) => h("tr", {
      class: onRow ? "clickable" : null,
      onclick: onRow ? (e) => { if (!e.target.closest("button, input, a, label")) onRow(r); } : null,
    }, columns.map((c) => h("td", { class: c.num ? "num" : null }, c.cell(r)))))
      : h("tr", {}, h("td", { colspan: columns.length, class: "empty" }, icon("inbox"), empty)));
    fill(wrap, h("table", {}, thead, tbody));
  }
  draw();
  return wrap;
}

function img(src, cls = "thumb") {
  return src ? h("img", { class: cls, src, alt: "", loading: "lazy" }) : h("div", { class: cls });
}

// ---------------------------------------------------------------- overview
const shortDay = (iso) => new Date(`${iso}T00:00:00Z`).toLocaleDateString(undefined, { day: "numeric", month: "short", timeZone: "UTC" });

/** The steps of the scale: whole, round numbers, at most four above zero, the last one at or above `max`. */
function scaleSteps(max) {
  let step = 1;
  while (max / step > 4) step = [2, 5, 10].map((m) => m * 10 ** Math.floor(Math.log10(step))).find((x) => x > step);
  return Array.from({ length: Math.max(1, Math.ceil(max / step)) + 1 }, (_, i) => i * step);
}

/** One column per day. The same columns stay when another number is chosen, so they grow and shrink instead of jumping. */
function dayChart(days) {
  const scale = h("div", { class: "scale", "aria-hidden": "true" }), rules = h("div", {}), none = h("div", { class: "none", hidden: true });
  const tip = h("div", { class: "tip", hidden: true });
  const cols = days.map(() => h("i"));
  let now = null;
  const point = (i) => {
    const v = days[i][now.key], cell = cols[i].parentNode, w = plot.clientWidth;
    fill(tip, h("b", {}, some(v, now.one, now.many)), i === days.length - 1 ? "Today so far" : shortDay(days[i].day));
    tip.hidden = false;
    const half = tip.offsetWidth / 2;
    tip.style.left = `${Math.min(Math.max(cell.offsetLeft + cell.offsetWidth / 2, half), w - half)}px`;
    tip.style.bottom = `min(calc(${cols[i].style.height} + 8px), calc(100% - 28px))`;
  };
  const plot = h("div", { class: "plot", role: "img", onpointerleave: () => { tip.hidden = true; } }, rules,
    days.map((_, i) => h("div", { class: "day", onpointerenter: () => point(i) }, cols[i])), none, tip);
  const el = h("div", { class: "chart" }, scale, plot,
    h("div", { class: "days", "aria-hidden": "true" }, days.map((d, i) => h("span", {}, i === 0 || d.day.endsWith("-01") ? shortDay(d.day) : Number(d.day.slice(8))))));
  return { el, show(metric) {
    now = metric; tip.hidden = true;
    const values = days.map((d) => d[metric.key]), max = Math.max(...values), steps = scaleSteps(max), top = steps.at(-1);
    const at = (v) => `${(v / top) * 100}%`;
    const mark = (tag, cls, v, ...kids) => { const m = h(tag, { class: cls }, ...kids); m.style.bottom = at(v); return m; };
    fill(scale, h("span", { class: "widest" }, n(top)), steps.map((v) => mark("span", null, v, n(v))));
    fill(rules, steps.slice(1).map((v) => mark("div", "rule", v)));
    cols.forEach((c, i) => { c.style.height = at(values[i]); });
    none.hidden = max > 0; none.textContent = `No ${metric.many} in these ${days.length} days yet.`;
    plot.setAttribute("aria-label", `${metric.label} per day for the last ${days.length} days. Highest: ${n(max)}. Today: ${n(values.at(-1))}. Choose “Table” for every number.`);
  } };
}

async function viewOverview() {
  const o = await api("GET", "/admin/api/overview");
  state.openReports = o.openReports;
  const yesterday = o.days.at(-2);
  const stat = (label, value, hint, ico, href) => h(href ? "a" : "div", { class: "stat", href }, icon(ico), h("div", { class: "label" }, label), h("div", { class: "value" }, value), h("div", { class: "hint" }, hint));
  const facts = (rows) => h("dl", { class: "facts" }, rows.map(([k, v]) => h("div", {}, h("dt", {}, k), h("dd", {}, v))));
  const head = (title, sub, extra) => h("div", { class: "card-head" }, h("div", {}, h("h2", {}, title), h("p", {}, sub)), extra);

  // The chart, or the same numbers as a table.
  const METRICS = [
    { key: "replies", label: "Replies", one: "reply", many: "replies" }, { key: "players", label: "Players", one: "player", many: "players" },
    { key: "joined", label: "New players", one: "new player", many: "new players" }];
  const chart = dayChart(o.days), tabs = h("div", { class: "tabs", role: "group", "aria-label": "What to show" }), body = h("div", { class: "dash-body" });
  let shown = METRICS[0], table = false;
  function draw() {
    fill(tabs, METRICS.map((m) => h("button", { type: "button", class: !table && shown === m ? "on" : null, "aria-pressed": String(!table && shown === m), onclick: () => { shown = m; table = false; draw(); } }, m.label)),
      h("button", { type: "button", class: table ? "on" : null, "aria-pressed": String(table), onclick: () => { table = true; draw(); } }, "Table"));
    if (table) {
      fill(body, dataTable({ rows: o.days.slice().reverse(), empty: "", columns: [{ label: "Day", cell: (d) => day(d.day) }, ...METRICS.map((m) => ({ label: m.label, num: true, cell: (d) => n(d[m.key]) }))] }));
    } else { if (!chart.el.isConnected) fill(body, chart.el); chart.show(shown); }
  }
  draw();

  return h("div", {},
    header("Overview", `${new Date().toLocaleDateString(undefined, { dateStyle: "full" })}. “Today” starts at midnight UTC.`, h("a", { class: "btn primary", href: "#/stories/new" }, "New story")),
    o.openReports ? h("div", { class: "notice warn" }, icon("reports"), h("span", {}, h("b", {}, some(o.openReports, "open report")), " waiting. Players flagged these AI replies."), h("a", { class: "btn small", href: "#/reports" }, "Review")) : null,
    o.aiFailuresToday ? h("div", { class: "notice warn" }, icon("alert"), h("span", {}, h("b", {}, some(o.aiFailuresToday, "failed AI call")), " today. Players weren't charged for them."), h("a", { class: "btn small", href: "#/ai" }, "See errors")) : null,
    h("div", { class: "stats" },
      stat("Active players today", n(o.activeToday), `of ${some(o.users, "player")}`, "users", "#/users"),
      stat("Replies today", n(o.turnsToday), `${n(yesterday.replies)} yesterday`, "chat"),
      stat("Stories started today", n(o.storiesStartedToday), "Starting is free", "play", "#/analytics"),
      stat("Average reply time", o.aiAvgMsToday ? [(o.aiAvgMsToday / 1000).toFixed(1), h("small", {}, " s")] : "—", o.aiAvgMsToday ? "Story replies today" : "No replies yet today", "clock", "#/ai")),
    h("div", { class: "dash" },
      h("section", { class: "card" }, head("Last 14 days", "What players did, day by day", tabs), body),
      h("section", { class: "card" }, head("Most played", "By replies, last 7 days", h("a", { href: "#/analytics" }, "All stories")),
        o.topStories.length ? h("ol", { class: "rank" }, o.topStories.map((s) => h("li", {}, h("a", { href: `#/stories/${s.id}` }, img(s.cover), h("div", {}, h("b", {}, s.title), h("span", {}, some(s.players, "player"))), h("div", { class: "n" }, n(s.replies))))))
          : h("p", { class: "muted" }, "Nobody has played in the last 7 days."))),
    h("div", { class: "dash three" },
      h("section", { class: "card" }, head("Reports", "The newest open ones", o.openReports ? h("a", { href: "#/reports" }, "Review") : null),
        o.latestReports.length ? o.latestReports.map((r) => h("div", { class: "report" }, h("span", { class: "pill open" }, REASONS[r.reason] ?? r.reason), h("p", { class: "quote" }, r.content || "—"), h("span", { class: "small muted" }, `${r.storyTitle ?? "Deleted story"}, ${when(r.createdAt)}`)))
          : h("div", { class: "calm" }, h("img", { src: "/admin/foli-sleep.webp", alt: "" }), h("div", {}, h("b", {}, "All clear"), "No open reports. Foli can nap."))),
      h("section", { class: "card" }, head("AI today", "Story replies", h("a", { href: "#/ai" }, "AI usage")),
        facts([["Replies written", n(o.turnsToday)], ["Failed tries", n(o.aiFailuresToday)], ["Answered by the fallback", n(o.aiFallbacksToday)], ["Credits spent", n(o.creditsSpentToday)]])),
      h("section", { class: "card" }, head("In the app", "Stories and companions", h("a", { href: "#/companions" }, "Companions")),
        facts([["Published stories", n(o.publishedStories)], ["Drafts", n(o.draftStories)], ["Hatched buddies", n(o.buddies)], ["Eggs being warmed", n(o.eggs)]]))));
}

// ---------------------------------------------------------------- stories list
async function viewStories() {
  const [{ stories }, { categories }] = await Promise.all([api("GET", "/admin/api/stories"), api("GET", "/admin/api/categories")]);
  const q = h("input", { type: "search", class: "search", placeholder: "Search title or character", "aria-label": "Search stories" });
  const cat = h("select", { "aria-label": "Category" }, h("option", { value: "" }, "All categories"), categories.map((c) => h("option", { value: c.id }, c.name)));
  const order = h("select", { "aria-label": "Order" }, [["updatedAt", "Changed last"], ["plays", "Most played"], ["title", "Title A to Z"]].map(([v, l]) => h("option", { value: v }, l)));
  let status = "all", view = "covers";
  try { view = localStorage.getItem("kindred.stories") === "list" ? "list" : "covers"; } catch { /* storage can be switched off */ }
  const views = h("div", { class: "tabs icons", role: "group", "aria-label": "Show as" });
  const tabs = h("div", { class: "tabs", role: "group", "aria-label": "Status" });
  const holder = h("div", {});

  async function setStatus(s, next) {
    const verb = next === "published" ? "Publish" : "Unpublish";
    const ok = await confirmBox({
      title: `${verb} “${s.title}”?`,
      body: next === "published" ? "Players will see it in the app right away." : "It disappears from Home and Explore. Players already in it can still finish it.",
      ok: verb, danger: next !== "published",
    });
    if (!ok) return;
    try {
      const r = await api("PUT", `/admin/api/stories/${s.id}`, { ...s, status: next });
      Object.assign(s, r.story);
      toast(`${r.story.title} is ${r.story.status === "published" ? "published" : "a draft again"}.`);
      draw();
    } catch (e) { toast(e.message, "err"); }
  }

  function coverCard(s) {
    const live = s.status === "published";
    return h("article", { class: `cover-card ${s.status}` },
      h("div", { class: "pic" }, s.cover || s.roles[0]?.aiImage ? h("img", { src: s.cover || s.roles[0].aiImage, alt: "", loading: "lazy" }) : null,
        h("div", { class: "marks" }, live ? null : h("span", { class: "pill" }, "Draft"), s.featured ? h("span", { class: "pill flag" }, "Featured") : null,
          s.mature ? h("span", { class: "pill flag" }, "18+") : null, s.premium ? h("span", { class: "pill flag" }, "Premium") : null)),
      h("div", { class: "body" }, h("a", { href: `#/stories/${s.id}` }, s.title), h("span", {}, s.roles.map((r) => r.aiName).join(", ")), h("span", {}, s.categoryName)),
      h("div", { class: "foot" }, some(s.plays, "play"), h("button", { class: "btn small", type: "button", "aria-label": `${live ? "Unpublish" : "Publish"} ${s.title}`, onclick: () => setStatus(s, live ? "draft" : "published") }, live ? "Unpublish" : "Publish")));
  }

  function draw() {
    fill(tabs, ...[["all", "All"], ["published", "Published"], ["draft", "Drafts"]].map(([id, label]) =>
      h("button", { type: "button", class: status === id ? "on" : null, "aria-pressed": String(status === id), onclick: () => { status = id; draw(); } },
        label, h("small", {}, id === "all" ? stories.length : stories.filter((s) => s.status === id).length))));
    fill(views, [["covers", "Covers"], ["list", "List"]].map(([id, label]) => h("button", { type: "button", class: view === id ? "on" : null, "aria-pressed": String(view === id), "aria-label": label, title: label, onclick: () => {
      view = id;
      try { localStorage.setItem("kindred.stories", id); } catch { /* fine, it's only a preference */ }
      draw();
    } }, icon(id))));
    order.hidden = view === "list"; // the list sorts by its own headings
    const term = q.value.trim().toLowerCase();
    const rows = stories.filter((s) => (status === "all" || s.status === status) && (!cat.value || s.categoryId === cat.value) &&
      (!term || s.title.toLowerCase().includes(term) || s.roles.some((r) => r.aiName.toLowerCase().includes(term))));
    const empty = stories.length ? "No stories match these filters." : "No stories yet. Create the first one.";
    if (view === "covers") {
      const by = order.value;
      rows.sort((a, b) => (by === "plays" ? b.plays - a.plays : by === "title" ? a.title.localeCompare(b.title) : b.updatedAt.localeCompare(a.updatedAt)));
      fill(holder, rows.length ? h("div", { class: "covers" }, rows.map(coverCard)) : h("div", { class: "card empty" }, icon("inbox"), empty));
      return;
    }
    fill(holder, dataTable({
      rows, empty,
      onRow: (s) => { location.hash = `#/stories/${s.id}`; },
      initialSort: { i: 5, dir: -1 },
      columns: [
        { label: "", cell: (s) => img(s.cover || s.roles[0]?.aiImage) },
        { label: "Story", sort: (s) => s.title.toLowerCase(), cell: (s) => h("div", { class: "cell-title" }, h("b", {}, s.title), h("span", {}, s.roles.map((r) => r.aiName).join(", "))) },
        { label: "Category", sort: (s) => s.categoryName, cell: (s) => s.categoryName },
        { label: "Status", sort: (s) => s.status, cell: (s) => [h("span", { class: `pill ${s.status}` }, s.status === "published" ? "Published" : "Draft"),
          s.mature ? h("span", { class: "pill flag" }, "18+") : null, s.premium ? h("span", { class: "pill flag" }, "Premium") : null, s.featured ? h("span", { class: "pill flag" }, "Featured") : null] },
        { label: "Plays", num: true, sort: (s) => s.plays, cell: (s) => n(s.plays) },
        { label: "Updated", sort: (s) => s.updatedAt, cell: (s) => h("span", { class: "small muted" }, when(s.updatedAt)) },
        { label: "", cell: (s) => h("button", { class: "btn small", type: "button", onclick: () => setStatus(s, s.status === "published" ? "draft" : "published") }, s.status === "published" ? "Unpublish" : "Publish") },
      ],
    }));
  }
  q.addEventListener("input", draw);
  cat.addEventListener("change", draw);
  order.addEventListener("change", draw);
  draw();
  return h("div", {},
    header("Stories", "Everything players can read. Drafts are only visible here.", h("a", { class: "btn primary", href: "#/stories/new" }, "New story")),
    h("div", { class: "toolbar" }, q, cat, order, h("div", { class: "grow" }), tabs, views),
    holder);
}

// ---------------------------------------------------------------- story editor
const BLANK_ROLE = () => ({ id: null, label: "", playerRole: "", aiName: "", aiPersonality: "", aiImage: "", openingScene: "", openingLine: "", openingSuggestions: ["", "", ""] });

function readFileAsBase64(file) {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve(String(r.result).split(",")[1] ?? "");
    r.onerror = () => reject(new Error("Couldn't read that file."));
    r.readAsDataURL(file);
  });
}

function imagePicker(value, onChange, { round = false, label = "Picture" } = {}) {
  const wrap = h("div", { class: `image-pick${round ? " round" : ""}` });
  const input = h("input", { type: "file", accept: "image/jpeg,image/png,image/webp", hidden: true });
  const status = h("span", { class: "small muted" });
  function draw(v) {
    fill(wrap, 
      v ? h("img", { src: v, alt: `${label} preview` }) : h("div", { class: "ph" }, "No picture"),
      h("div", { class: "field" },
        h("div", { class: "checks" },
          h("button", { class: "btn small", type: "button", onclick: () => input.click() }, v ? "Replace" : "Upload"),
          v ? h("button", { class: "btn small ghost", type: "button", onclick: () => { onChange(""); draw(""); } }, "Remove") : null),
        h("span", { class: "hint" }, "JPEG, PNG or WebP, up to 1.5 MB. Portrait (3:4) looks best."),
        status),
      input);
  }
  input.addEventListener("change", async () => {
    const file = input.files?.[0];
    input.value = "";
    if (!file) return;
    if (file.size > 1_500_000) { status.textContent = "That file is larger than 1.5 MB."; return; }
    status.textContent = "Uploading…";
    try {
      const { image } = await api("POST", "/admin/api/images", { dataBase64: await readFileAsBase64(file) });
      onChange(image); draw(image);
    } catch (e) { status.textContent = e.message; }
  });
  draw(value);
  return wrap;
}

function listEditor(items, { min, max, placeholder, onChange, addLabel }) {
  const box = h("div", { class: "list-edit" });
  function draw() {
    fill(box, 
      ...items.map((v, i) => h("div", { class: "row" },
        h("span", { class: "n" }, i + 1),
        h("input", { type: "text", value: v, placeholder, maxlength: 120, "aria-label": `${placeholder} ${i + 1}`, oninput: (e) => { items[i] = e.target.value; onChange(); } }),
        h("button", { class: "icon-btn", type: "button", title: "Move up", "aria-label": "Move up", disabled: i === 0, onclick: () => { [items[i - 1], items[i]] = [items[i], items[i - 1]]; onChange(); draw(); } }, "↑"),
        h("button", { class: "icon-btn", type: "button", title: "Remove", "aria-label": "Remove", disabled: items.length <= min, onclick: () => { items.splice(i, 1); onChange(); draw(); } }, "✕"))),
      items.length < max ? h("div", {}, h("button", { class: "linkish", type: "button", onclick: () => { items.push(""); onChange(); draw(); } }, `+ ${addLabel}`)) : null);
  }
  draw();
  return box;
}

function field(label, control, hint, full) {
  return h("div", { class: `field${full ? " full" : ""}` }, h("label", {}, label, control), hint ? h("span", { class: "hint" }, hint) : null);
}

async function viewStoryEditor(id) {
  const isNew = id === "new";
  const [{ categories }, loaded] = await Promise.all([
    api("GET", "/admin/api/categories"),
    isNew ? Promise.resolve(null) : api("GET", `/admin/api/stories/${id}`),
  ]);
  if (!categories.length) {
    return h("div", {}, header("New story"), h("div", { class: "notice" }, "Add a category first. ", h("a", { href: "#/categories" }, "Go to categories")));
  }
  const s = loaded?.story ?? {
    title: "", tagline: "", intro: "", categoryId: categories[0].id, cover: "", mature: false, premium: false, featured: false,
    status: "draft", background: "", rules: "", milestones: ["", "", ""], roles: [BLANK_ROLE()],
  };
  s.roles.forEach((r) => { while (r.openingSuggestions.length < 2) r.openingSuggestions.push(""); });

  const stateLine = h("span", { class: "state" }, isNew ? "New story — not saved yet" : `Saved ${when(s.updatedAt)}`);
  const errorBox = h("div", { class: "error-box", hidden: true });
  const markDirty = () => { state.dirty = true; stateLine.textContent = "Unsaved changes"; stateLine.className = "state dirty"; drawPreview(); };
  const bind = (key, el, prop = "value") => {
    el[prop] = s[key];
    el.addEventListener(prop === "checked" ? "change" : "input", () => { s[key] = el[prop]; markDirty(); });
    return el;
  };

  // preview
  const preview = h("div", { class: "preview" });
  function drawPreview() {
    const catName = categories.find((c) => c.id === s.categoryId)?.name ?? "";
    const pic = s.cover || s.roles[0]?.aiImage;
    fill(preview, h("div", { class: "cover" }, pic ? h("img", { src: pic, alt: "" }) : null,
      h("div", { class: "txt" }, h("div", { class: "cat" }, catName), h("h3", {}, s.title || "Untitled story"), h("p", {}, s.tagline || "Tagline appears here"))));
  }

  // roles
  const rolesBox = h("div", {});
  function drawRoles() {
    fill(rolesBox, ...s.roles.map((r, i) => {
      const rb = (key, el) => { el.value = r[key]; el.addEventListener("input", () => { r[key] = el.value; markDirty(); }); return el; };
      return h("section", { class: "role-card", "aria-label": `Role ${i + 1}` },
        h("header", {},
          h("h3", {}, r.aiImage ? img(r.aiImage, "thumb round") : null, r.label || `Role ${i + 1}`),
          h("button", {
            class: "btn small danger", type: "button", disabled: s.roles.length <= 1,
            title: s.roles.length <= 1 ? "A story needs at least one role" : null,
            onclick: async () => {
              if (!(await confirmBox({ title: "Remove this role?", body: "It's removed when you save. Roles that players are already using can't be removed.", ok: "Remove", danger: true }))) return;
              s.roles.splice(i, 1); markDirty(); drawRoles();
            },
          }, "Remove role")),
        h("div", { class: "form-grid" },
          field("Role name shown to players", rb("label", h("input", { type: "text", maxlength: 80, placeholder: "Play as the flower girl" }))),
          field("Character the AI plays", rb("aiName", h("input", { type: "text", maxlength: 60, placeholder: "Prince Adrian" }))),
          field("Who the player is", rb("playerRole", h("textarea", { maxlength: 300, rows: 2, placeholder: "A cheerful flower seller from the town below the palace" })), "Shown on the role card and given to the AI.", true),
          field("Character personality", rb("aiPersonality", h("textarea", { maxlength: 1000, rows: 3 })), "How the character talks and behaves. The AI follows this closely.", true),
          h("div", { class: "field full" }, h("span", { class: "label" }, "Character picture"), imagePicker(r.aiImage, (v) => { r.aiImage = v; markDirty(); drawRoles(); }, { round: true, label: "Character" })),
          field("Opening scene", rb("openingScene", h("textarea", { maxlength: 400, rows: 2 })), "Narration shown before the first line, in italics.", true),
          field("Opening line", rb("openingLine", h("textarea", { maxlength: 400, rows: 2 })), "The character's first words. Starting a story is free.", true),
          h("div", { class: "field full" }, h("span", { class: "label" }, "Opening reply suggestions"),
            h("span", { class: "hint" }, "2 or 3 short things the player can tap to answer, written as the player."),
            listEditor(r.openingSuggestions, { min: 2, max: 3, placeholder: "Suggestion", addLabel: "Add suggestion", onChange: markDirty }))));
    }), s.roles.length < 6 ? h("button", { class: "btn", type: "button", onclick: () => { s.roles.push(BLANK_ROLE()); markDirty(); drawRoles(); } }, "+ Add another role") : null);
  }

  async function save() {
    errorBox.hidden = true;
    const body = { ...s, milestones: s.milestones.map((m) => m.trim()).filter(Boolean), roles: s.roles.map((r) => ({ ...r, openingSuggestions: r.openingSuggestions.map((x) => x.trim()).filter(Boolean) })) };
    saveBtn.disabled = true;
    try {
      const r = isNew ? await api("POST", "/admin/api/stories", body) : await api("PUT", `/admin/api/stories/${s.id}`, body);
      state.dirty = false;
      toast(`Saved “${r.story.title}”.`);
      if (isNew) { lastHash = `#/stories/${r.story.id}`; location.hash = lastHash; } else route();
    } catch (e) {
      errorBox.textContent = e.message; errorBox.hidden = false;
      errorBox.scrollIntoView({ behavior: "smooth", block: "center" });
    } finally { saveBtn.disabled = false; }
  }

  async function remove() {
    if (!(await confirmBox({ title: `Delete “${s.title}”?`, body: "This removes the story for good. Stories that players have started can't be deleted — unpublish them instead.", ok: "Delete story", danger: true }))) return;
    try {
      await api("DELETE", `/admin/api/stories/${s.id}`);
      state.dirty = false; toast("Story deleted."); location.hash = "#/stories";
    } catch (e) { toast(e.message, "err"); }
  }

  const saveBtn = h("button", { class: "btn primary", type: "button", onclick: save }, isNew ? "Create story" : "Save changes");
  const statusSel = h("select", {}, h("option", { value: "draft" }, "Draft — only visible here"), h("option", { value: "published" }, "Published — visible in the app"));
  const catSel = h("select", {}, categories.map((c) => h("option", { value: c.id }, c.name)));
  const milestones = listEditor(s.milestones, { min: 1, max: 10, placeholder: "Milestone", addLabel: "Add milestone", onChange: markDirty });

  drawPreview(); drawRoles();
  const form = h("div", {},
    h("div", { class: "card" }, h("h2", {}, "Basics"), h("p", { class: "sub" }, "What players see on Home, Explore and the story page."),
      h("div", { class: "form-grid" },
        field("Title", bind("title", h("input", { type: "text", maxlength: 80 }))),
        field("Category", bind("categoryId", catSel)),
        field("Tagline", bind("tagline", h("input", { type: "text", maxlength: 140 })), "One line, shown on the cover.", true),
        field("Introduction", bind("intro", h("textarea", { maxlength: 600, rows: 3 })), "Shown on the story page before players pick a role.", true),
        h("div", { class: "field full" }, h("span", { class: "label" }, "Cover picture"), imagePicker(s.cover, (v) => { s.cover = v; markDirty(); }, { label: "Cover" }),
          h("span", { class: "hint" }, "If empty, the first role's character picture is used.")),
        field("Visibility", bind("status", statusSel)),
        h("div", { class: "field" }, h("span", { class: "label" }, "Flags"),
          h("div", { class: "checks" },
            h("label", { class: "check" }, bind("mature", h("input", { type: "checkbox" }), "checked"), "18+ only"),
            h("label", { class: "check" }, bind("premium", h("input", { type: "checkbox" }), "checked"), "Premium"),
            h("label", { class: "check" }, bind("featured", h("input", { type: "checkbox" }), "checked"), "Featured on Home")),
          h("span", { class: "hint" }, "18+ stories are hidden from younger players and blocked on the server.")))),
    h("div", { class: "card" }, h("h2", {}, "Story for the AI"), h("p", { class: "sub" }, "Players never see this text. It steers every reply."),
      h("div", { class: "form-grid" },
        field("Background", bind("background", h("textarea", { maxlength: 3000, rows: 5 })), "Setting, situation and anything the AI must know.", true),
        field("Rules", bind("rules", h("textarea", { maxlength: 2000, rows: 3 })), "Extra limits for this story, e.g. tone or things that must not happen.", true),
        h("div", { class: "field full" }, h("span", { class: "label" }, "Chapters (milestones)"),
          h("span", { class: "hint" }, "In order. The story moves to the next one after a few replies, and ends at the last."), milestones))),
    h("div", { class: "card" }, h("h2", {}, "Roles"), h("p", { class: "sub" }, "One role = a fixed story. Two or more = the player chooses. Up to 6."), rolesBox),
    errorBox);
  const savebar = h("div", { class: "savebar" }, stateLine, h("div", { class: "actions" },
    !isNew ? h("button", { class: "btn danger", type: "button", onclick: remove }, "Delete story") : null,
    h("a", { class: "btn", href: "#/stories" }, "Back to stories"), saveBtn));

  const stats = !isNew ? h("div", { class: "card" }, h("h3", {}, "Players"),
    h("p", { class: "small muted" }, `${n(s.plays)} started · ${n(s.completions)} finished`),
    h("div", { class: "bar", "aria-label": `${pct(s.completions, s.plays)}% finished` }, (() => { const i = h("i"); i.style.width = `${pct(s.completions, s.plays)}%`; return i; })())) : null;

  state.dirty = false;
  return h("div", {},
    header(isNew ? "New story" : s.title, isNew ? "Fill in the basics, the AI brief and at least one role." : `Story id: ${s.id}`),
    h("div", { class: "editor" }, form, h("aside", {}, preview, stats)),
    savebar);
}

// ---------------------------------------------------------------- categories
async function viewCategories() {
  const { categories } = await api("GET", "/admin/api/categories");
  const name = h("input", { type: "text", maxlength: 40, placeholder: "New category name", "aria-label": "New category name" });
  const add = h("form", {
    class: "toolbar",
    onsubmit: async (e) => {
      e.preventDefault();
      if (!name.value.trim()) return;
      try { await api("POST", "/admin/api/categories", { name: name.value }); toast("Category added."); route(); }
      catch (ex) { toast(ex.message, "err"); }
    },
  }, name, h("button", { class: "btn primary", type: "submit" }, "Add category"));
  return h("div", {},
    header("Categories", "Shown as filters in Explore. Only categories with published stories appear in the app."),
    add,
    dataTable({
      rows: categories, empty: "No categories yet.",
      columns: [
        { label: "Name", cell: (c) => {
          const inp = h("input", { type: "text", value: c.name, maxlength: 40, "aria-label": `Name of ${c.name}` });
          const save = h("button", { class: "btn small", type: "button", onclick: async () => {
            try { await api("PUT", `/admin/api/categories/${c.id}`, { name: inp.value }); toast("Renamed."); c.name = inp.value; }
            catch (ex) { toast(ex.message, "err"); }
          } }, "Rename");
          return h("div", { class: "inline" }, inp, save);
        } },
        { label: "Id", cell: (c) => h("code", { class: "small muted" }, c.id) },
        { label: "Stories", num: true, cell: (c) => n(c.stories) },
        { label: "", cell: (c) => h("button", {
          class: "btn small danger", type: "button", disabled: c.stories > 0,
          title: c.stories > 0 ? "Move its stories to another category first" : null,
          onclick: async () => {
            if (!(await confirmBox({ title: `Delete “${c.name}”?`, body: "It has no stories, so nothing else changes.", ok: "Delete", danger: true }))) return;
            try { await api("DELETE", `/admin/api/categories/${c.id}`); toast("Category deleted."); route(); }
            catch (ex) { toast(ex.message, "err"); }
          },
        }, "Delete") },
      ],
    }));
}

// ---------------------------------------------------------------- users
async function viewUsers() {
  const params = new URLSearchParams(location.hash.split("?")[1] ?? "");
  let q = params.get("q") ?? "", page = Number(params.get("page")) || 1;
  const holder = h("div", {});
  const search = h("input", { type: "search", class: "search", placeholder: "Search name or id", value: q, "aria-label": "Search players" });

  async function adjust(u) {
    const delta = h("input", { type: "number", step: 1, min: -10000, max: 10000, required: true });
    const note = h("input", { type: "text", maxlength: 200, required: true, placeholder: "e.g. refund for failed replies" });
    const err = h("div", { class: "error-box", hidden: true });
    const d = h("dialog", {}, h("form", { method: "dialog", onsubmit: async (e) => {
      e.preventDefault();
      try {
        await api("POST", `/admin/api/users/${u.id}/credits`, { delta: Number(delta.value), note: note.value });
        d.close(); toast(`Credits updated for ${u.name}.`); load();
      } catch (ex) { err.textContent = ex.message; err.hidden = false; }
    } },
    h("h2", {}, `Adjust credits — ${u.name}`),
    h("p", {}, `Changes saved credits (now ${n(u.paidCredits)}). Use a minus number to remove. The change and note are logged.`),
    err,
    field("Change", delta), field("Reason", note),
    h("div", { class: "buttons" }, h("button", { class: "btn", type: "button", onclick: () => d.close() }, "Cancel"), h("button", { class: "btn primary", type: "submit" }, "Save"))));
    d.addEventListener("close", () => d.remove());
    document.body.append(d); d.showModal(); delta.focus();
  }

  async function load() {
    fill(holder, loading());
    try {
      const r = await api("GET", `/admin/api/users?q=${encodeURIComponent(q)}&page=${page}`);
      const pages = Math.max(1, Math.ceil(r.total / r.pageSize));
      fill(holder, 
        dataTable({
          rows: r.users, empty: q ? "No players match that search." : "No players yet.",
          columns: [
            { label: "Player", cell: (u) => h("div", { class: "cell-title" }, h("b", {}, u.name || "—"), h("span", {}, u.id)) },
            { label: "Age", num: true, cell: (u) => ageFrom(u.birthDate) },
            { label: "Stories", num: true, cell: (u) => n(u.stories) },
            { label: "Replies", num: true, cell: (u) => n(u.turns) },
            { label: "Credits", num: true, cell: (u) => h("span", { title: "free today · saved" }, `${n(u.freeCredits)} · ${n(u.paidCredits)}`) },
            { label: "Buddy", cell: (u) => (u.buddy ? h("span", { class: "small" }, u.buddy) : h("span", { class: "muted" }, "—")) },
            { label: "Premium", cell: (u) => (u.premiumUntil && u.premiumUntil > new Date().toISOString() ? h("span", { class: "pill flag" }, `until ${day(u.premiumUntil)}`) : h("span", { class: "muted" }, "—")) },
            { label: "Last seen", cell: (u) => h("span", { class: "small muted" }, when(u.lastSeenAt)) },
            { label: "", cell: (u) => h("button", { class: "btn small", type: "button", onclick: () => adjust(u) }, "Adjust credits") },
          ],
        }),
        h("div", { class: "pager" }, h("span", {}, `${n(r.total)} player${r.total === 1 ? "" : "s"} · page ${page} of ${pages}`),
          h("div", { class: "btns" },
            h("button", { class: "btn small", type: "button", disabled: page <= 1, onclick: () => { page--; load(); } }, "← Previous"),
            h("button", { class: "btn small", type: "button", disabled: page >= pages, onclick: () => { page++; load(); } }, "Next →"))));
    } catch (e) { fill(holder, failed(e, load)); }
  }
  let t;
  search.addEventListener("input", () => { clearTimeout(t); t = setTimeout(() => { q = search.value.trim(); page = 1; load(); }, 300); });
  load();
  return h("div", {}, header("Players", "Everyone who finished onboarding. Dates of birth are never shown — only age."), h("div", { class: "toolbar" }, search), holder);
}

// ---------------------------------------------------------------- reports
const REASONS = { inappropriate: "Inappropriate", harmful: "Harmful", hateful: "Hateful", "self-harm": "Self-harm", confusing: "Confusing", other: "Other" };

async function viewReports() {
  let filter = "open";
  const selected = new Set();
  const holder = h("div", {});
  const tabs = h("div", { class: "tabs", role: "group", "aria-label": "Report status" });
  const bulk = h("div", { class: "toolbar" });
  let reports = [];

  async function setStatus(status) {
    const ids = [...selected];
    const verb = { resolved: "Resolve", dismissed: "Dismiss", open: "Reopen" }[status];
    if (!(await confirmBox({ title: `${verb} ${ids.length} report${ids.length === 1 ? "" : "s"}?`, body: status === "open" ? "They go back to the open list." : "You can reopen them later from the Resolved or Dismissed tab.", ok: verb }))) return;
    try {
      const r = await api("POST", "/admin/api/reports/status", { ids, status });
      toast(`${r.changed} report${r.changed === 1 ? "" : "s"} updated.`);
      selected.clear(); load(); refreshReportCount();
    } catch (e) { toast(e.message, "err"); }
  }

  function drawBulk() {
    const count = selected.size;
    fill(bulk, 
      h("span", { class: "muted small" }, count ? `${count} selected` : "Select reports to act on them"),
      h("div", { class: "grow" }),
      filter !== "resolved" ? h("button", { class: "btn small", type: "button", disabled: !count, onclick: () => setStatus("resolved") }, "Mark resolved") : null,
      filter !== "dismissed" ? h("button", { class: "btn small", type: "button", disabled: !count, onclick: () => setStatus("dismissed") }, "Dismiss") : null,
      filter !== "open" ? h("button", { class: "btn small", type: "button", disabled: !count, onclick: () => setStatus("open") }, "Reopen") : null);
  }

  function draw() {
    fill(tabs, ...[["open", "Open"], ["resolved", "Resolved"], ["dismissed", "Dismissed"], ["all", "All"]].map(([id, label]) =>
      h("button", { type: "button", class: filter === id ? "on" : null, "aria-pressed": String(filter === id), onclick: () => { filter = id; selected.clear(); load(); } }, label)));
    const all = h("input", { type: "checkbox", "aria-label": "Select all", checked: reports.length > 0 && selected.size === reports.length,
      onchange: (e) => { reports.forEach((r) => (e.target.checked ? selected.add(r.id) : selected.delete(r.id))); draw(); } });
    fill(holder, dataTable({
      rows: reports, empty: filter === "open" ? "No open reports. Nice." : "Nothing here.",
      columns: [
        { label: all, cell: (r) => h("input", { type: "checkbox", "aria-label": "Select report", checked: selected.has(r.id), onchange: (e) => { e.target.checked ? selected.add(r.id) : selected.delete(r.id); draw(); } }) },
        { label: "Reason", cell: (r) => h("span", { class: "pill open" }, REASONS[r.reason] ?? r.reason) },
        { label: "Reported reply", cell: (r) => h("div", {}, h("div", { class: "quote" }, r.content || "—"), r.note ? h("div", { class: "small muted" }, `Player's note: ${r.note}`) : null) },
        { label: "Story", cell: (r) => r.storyTitle ?? h("span", { class: "muted" }, "deleted") },
        { label: "Status", cell: (r) => h("span", { class: `pill ${r.status}` }, r.status) },
        { label: "Reported", cell: (r) => h("span", { class: "small muted" }, when(r.createdAt)) },
      ],
    }));
    drawBulk();
  }
  async function load() {
    fill(holder, loading());
    try {
      reports = (await api("GET", `/admin/api/reports${filter === "all" ? "" : `?status=${filter}`}`)).reports;
      draw();
    } catch (e) { fill(holder, failed(e, load)); }
  }
  load();
  return h("div", {}, header("Reports", "AI replies players flagged from the story screen."), h("div", { class: "toolbar" }, tabs), bulk, holder);
}

// ---------------------------------------------------------------- analytics
async function viewAnalytics() {
  const { stories } = await api("GET", "/admin/api/story-analytics");
  return h("div", {},
    header("Story analytics", "All time. Use this to see which stories hold players and where they drop off."),
    dataTable({
      rows: stories, empty: "No stories yet.", initialSort: { i: 2, dir: -1 },
      onRow: (s) => { location.hash = `#/stories/${s.id}`; },
      columns: [
        { label: "Story", sort: (s) => s.title.toLowerCase(), cell: (s) => h("b", { class: "title" }, s.title) },
        { label: "Status", cell: (s) => h("span", { class: `pill ${s.status}` }, s.status) },
        { label: "Started", num: true, sort: (s) => s.starts, cell: (s) => n(s.starts) },
        { label: "Finished", num: true, sort: (s) => s.completions, cell: (s) => n(s.completions) },
        { label: "Finish rate", num: true, sort: (s) => pct(s.completions, s.starts), cell: (s) => {
          const i = h("i"); i.style.width = `${pct(s.completions, s.starts)}%`;
          return h("div", { class: "inline" }, h("div", { class: "bar" }, i), `${pct(s.completions, s.starts)}%`);
        } },
        { label: "Avg replies", num: true, sort: (s) => s.avgTurns, cell: (s) => s.avgTurns },
        { label: "Left at opening", num: true, sort: (s) => s.leftAtOpening, cell: (s) => h("span", { title: "Started but never replied" }, `${n(s.leftAtOpening)} (${pct(s.leftAtOpening, s.starts)}%)`) },
      ],
    }));
}

async function viewAi() {
  const [u, { settings, fallbackKeyConfigured }] = await Promise.all([api("GET", "/admin/api/ai-usage"), api("GET", "/admin/api/settings")]);
  return h("div", {},
    header("AI usage", "Last 14 days. Failed calls are never charged to players."),
    h("div", { class: "notice" }, h("span", {}, "Primary model: ", h("b", {}, settings.primary_model), ". Fallback: ",
      h("b", {}, settings.fallback_enabled && fallbackKeyConfigured ? settings.fallback_model : "off"),
      fallbackKeyConfigured ? "" : " (no OPENAI_API_KEY on the server)", ". ", h("a", { href: "#/settings" }, "Change in Settings"))),
    h("div", { class: "card" }, h("h2", {}, "By day"), h("p", { class: "sub" }, "Every model call: story replies, summaries, Foli chat and buddies."),
      dataTable({
        rows: u.days, empty: "No AI calls in the last 14 days.",
        columns: [
          { label: "Day", cell: (d) => day(d.day) },
          { label: "Calls", num: true, cell: (d) => n(d.calls) },
          { label: "Success", cell: (d) => { const i = h("i"); i.style.width = `${pct(d.ok, d.calls)}%`; return h("div", { class: "inline" }, h("div", { class: "bar" }, i), `${pct(d.ok, d.calls)}%`); } },
          { label: "Fallback used", num: true, cell: (d) => n(d.fallbacks) },
          { label: "Avg time", num: true, cell: (d) => `${(d.avgMs / 1000).toFixed(1)} s` },
        ],
      })),
    h("div", { class: "card" }, h("h2", {}, "By model"),
      dataTable({
        rows: u.models, empty: "No calls yet.",
        columns: [
          { label: "Model", cell: (m) => h("code", {}, m.model) },
          { label: "Purpose", cell: (m) => (m.purpose === "turn" ? "Story replies" : m.purpose === "summary" ? "Memory summaries" : m.purpose === "companion" ? "Foli chat" : { buddy: "Buddy chat", buddy_daily: "Buddy's daily stories", buddy_summary: "Buddy memory summaries" }[m.purpose] ?? m.purpose) },
          { label: "Calls", num: true, cell: (m) => n(m.calls) },
          { label: "Success", num: true, cell: (m) => `${pct(m.ok, m.calls)}%` },
          { label: "Avg time", num: true, cell: (m) => `${(m.avgMs / 1000).toFixed(1)} s` },
        ],
      })),
    h("div", { class: "card" }, h("h2", {}, "Recent errors"), h("p", { class: "sub" }, "The last 20 failed calls. A failed first try is often answered by a retry."),
      dataTable({
        rows: u.recentErrors, empty: "No errors.",
        columns: [
          { label: "When", cell: (e) => h("span", { class: "small muted" }, when(e.createdAt)) },
          { label: "Model", cell: (e) => h("code", {}, e.model) },
          { label: "Error", cell: (e) => h("span", { class: "small" }, e.error) },
        ],
      })));
}

// ---------------------------------------------------------------- settings
async function viewSettings() {
  const { settings, defaults, fallbackKeyConfigured } = await api("GET", "/admin/api/settings");
  const s = { ...settings };
  const errorBox = h("div", { class: "error-box", hidden: true });
  const num = (key, label, hint, min, max) => {
    const el = h("input", { type: "number", step: 1, min, max, value: s[key] });
    el.addEventListener("input", () => { s[key] = el.value === "" ? "" : Number(el.value); });
    return field(label, el, `${hint} Default ${defaults[key]}.`);
  };
  const text = (key, label, hint, area) => {
    const el = h(area ? "textarea" : "input", { type: area ? null : "text", rows: area ? 6 : null, value: s[key] });
    el.addEventListener("input", () => { s[key] = el.value; });
    return field(label, el, hint, area);
  };
  const fb = h("input", { type: "checkbox", checked: s.fallback_enabled, onchange: (e) => { s.fallback_enabled = e.target.checked; } });
  const save = h("button", { class: "btn primary", type: "button", onclick: async () => {
    errorBox.hidden = true; save.disabled = true;
    try { await api("PUT", "/admin/api/settings", s); toast("Settings saved. They apply to the next request."); }
    catch (e) { errorBox.textContent = e.message; errorBox.hidden = false; }
    finally { save.disabled = false; }
  } }, "Save settings");
  return h("div", {},
    header("Settings", "Checked and applied on the server. The app can't change any of these."),
    h("div", { class: "card" }, h("h2", {}, "Credits"), h("p", { class: "sub" }, "Starting a story is always free. Each reply or regenerate costs 1 credit; failed replies cost nothing."),
      h("div", { class: "form-grid" },
        num("signup_credits", "Credits for new players", "Saved credits given once, at sign-up.", 0, 1000),
        num("free_credits_daily", "Free credits per day", "Topped back up every day at midnight UTC.", 0, 1000),
        num("premium_credits_daily", "Free credits per day for Premium", "Premium needs Play Billing, which isn't live yet.", 0, 10000))),
    h("div", { class: "card" }, h("h2", {}, "Rewarded ads"),
      h("div", { class: "notice warn" }, h("span", {}, h("b", {}, "Not live. "), "Rewarded ads need an AdMob account and server-side reward checks. These values are stored for when they are.")),
      h("div", { class: "form-grid" },
        num("ad_reward_credits", "Credits per ad", "", 0, 100),
        num("ad_rewards_per_day", "Ads per player per day", "", 0, 50))),
    h("div", { class: "card" }, h("h2", {}, "AI"), h("p", { class: "sub" }, "The local model answers first. The fallback is used only when the local model fails — never to get around safety checks."),
      h("div", { class: "form-grid" },
        text("primary_model", "Primary model (Ollama)", "Must be pulled on the server, e.g. llama3.2:3b."),
        text("fallback_model", "Fallback model (OpenAI)", fallbackKeyConfigured ? "Server has an OpenAI key." : "No OPENAI_API_KEY on the server, so the fallback can't run."),
        h("div", { class: "field full" }, h("label", { class: "check" }, fb, "Use the fallback when the local model fails")),
        num("recent_turns", "Recent turns sent to the AI", "More = better memory, slower replies.", 2, 30),
        num("summary_every", "Refresh story summary every … replies", "Long-term memory for each story.", 2, 50),
        num("min_turns_per_chapter", "Minimum replies per chapter", "Stops stories rushing to the end.", 1, 30),
        num("companion_daily_messages", "Foli chat messages per day", "Free messages each player can send the guide. Quick questions don't count. 0 turns free chat off.", 0, 1000),
        num("buddy_daily_messages", "Buddy chat messages per day", "Free messages each player can send their hatched buddy.", 1, 1000),
        num("buddy_daily_growth", "Growth per day from small things", "Chatting, small games and short replies stop adding growth at this number. Chapters and endings always count.", 0, 10000),
        text("style_prompt", "Writing style for every story", "Added to every story's AI brief.", true))),
    errorBox,
    h("div", { class: "savebar" }, h("span", { class: "state" }, "Changes apply as soon as you save."), save));
}

const VIEWS = {
  overview: viewOverview, stories: (arg) => (arg ? viewStoryEditor(arg) : viewStories()), categories: viewCategories,
  users: viewUsers, companions: (arg) => viewCompanions(arg), reports: viewReports, analytics: viewAnalytics, ai: viewAi, settings: viewSettings,
};

boot();
