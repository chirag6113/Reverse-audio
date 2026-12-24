// "Companions" in the admin panel. The server describes every form (GET /admin/api/buddy/:section), so
// this file only knows how to draw the field types, not what the fields are.
/* global h, fill, icon, n, pct, img, api, toast, confirmBox, header, dataTable, field, route, state */

const swatch = (color) => { const el = h("i", { class: "swatch", title: color }); el.style.background = color; return el; };
const at = (item, id) => id.split(".").reduce((o, k) => o?.[k], item);
function setAt(item, id, v) {
  const keys = id.split("."), last = keys.pop();
  let o = item;
  for (const k of keys) o = o[k] ??= {};
  o[last] = v;
}
const visibleFields = (section, item) => section.fields.filter((f) => !f.when || f.when === item.kind);

function companionTabs(current, sections) {
  return h("nav", { class: "tabs links", "aria-label": "Companion pages" }, [{ id: "", title: "Numbers" }, ...sections].map((s) =>
    h("a", { href: `#/companions${s.id ? `/${s.id}` : ""}`, class: s.id === current ? "on" : null, "aria-current": s.id === current ? "page" : null }, s.title)));
}

async function viewCompanions(arg) {
  return arg ? viewCompanionSection(arg) : viewCompanionStats();
}

// ---------------------------------------------------------------- numbers
async function viewCompanionStats() {
  const [s, { sections }] = await Promise.all([api("GET", "/admin/api/buddy/stats"), api("GET", "/admin/api/buddy/eggs")]);
  const bar = (part, whole, label) => { const i = h("i"); i.style.width = `${pct(part, whole)}%`; return h("div", { class: "inline" }, h("div", { class: "bar" }, i), label); };
  const stat = (label, value, hint) => h("div", { class: "stat" }, h("div", { class: "label" }, label), h("div", { class: "value" }, value), hint ? h("div", { class: "hint" }, hint) : null);
  const top = s.funnel[0].people || s.funnel[1].people;
  const share = (r) => (r.eligible ? `${pct(r.returned, r.eligible)}%` : "—");
  const DAILY = { question: "Questions", story: "Tiny stories", game: "Games", memory: "Memories" };
  return h("div", {},
    header("Companions", "Eggs, buddies and how they grow. Counted from the first day the feature was on."),
    companionTabs("", sections),
    h("div", { class: "stats" },
      stat("Buddies", n(s.buddies.active), `${n(s.buddies.eggs)} still in the egg`),
      stat("Hatched after choosing", `${pct(s.buddies.hatched, s.buddies.hatched + s.buddies.eggs)}%`, `${n(s.buddies.hatched)} hatched so far`),
      stat("Messages per buddy", n(s.messagesPerBuddy), "Average, all time"),
      stat("Came back after 3+ days", n(s.returnedAfterBreak), "Players welcomed back"),
      stat("Goodbyes", n(s.buddies.goodbyes), `${n(s.buddies.eggsReturned)} eggs put back`)),
    h("div", { class: "card" }, h("h2", {}, "From egg to grown-up"), h("p", { class: "sub" }, "Players who got at least this far. Deleted accounts aren't counted."),
      dataTable({ rows: s.funnel, empty: "Nobody has looked at the eggs yet.", columns: [
        { label: "Step", cell: (r) => h("b", {}, r.label) }, { label: "Players", num: true, cell: (r) => n(r.people) },
        { label: "Of those who looked", cell: (r) => bar(r.people, top, `${pct(r.people, top)}%`) } ] })),
    h("div", { class: "card" }, h("h2", {}, "Do they come back?"), h("p", { class: "sub" }, "Buddies visited again this many days or more after the first visit. Only buddies old enough to know are counted."),
      h("div", { class: "stats flat" }, s.retention.map((r) => stat(`${r.days} day${r.days === 1 ? "" : "s"} later`, share(r), r.eligible ? `${n(r.returned)} of ${n(r.eligible)} buddies` : "No buddy is old enough yet")))),
    h("div", { class: "card" }, h("h2", {}, "By egg"),
      dataTable({ rows: s.byEgg, empty: "No eggs.", columns: [
        { label: "", cell: (e) => img(`/media/characters/egg-${e.id}.webp`, "thumb egg") },
        { label: "Egg", sort: (e) => e.name, cell: (e) => h("div", { class: "cell-title" }, h("b", {}, e.name), h("span", {}, e.species)) },
        { label: "Chosen", num: true, sort: (e) => e.chosen, cell: (e) => n(e.chosen) }, { label: "Hatched", num: true, sort: (e) => e.hatched, cell: (e) => n(e.hatched) },
        { label: "Average age now", num: true, sort: (e) => e.stage, cell: (e) => (e.stage ? `${e.stage} of 5` : "—") } ] })),
    h("div", { class: "card" }, h("h2", {}, "Side by side"),
      dataTable({ rows: [{ label: "Players with a buddy", ...s.stories.withBuddy }, { label: "Players without one", ...s.stories.withoutBuddy }], empty: "", columns: [
        { label: "Stories played by", cell: (r) => r.label }, { label: "Played", num: true, cell: (r) => n(r.starts) }, { label: "Finished", num: true, cell: (r) => n(r.finished) },
        { label: "Finish rate", cell: (r) => bar(r.finished, r.starts, `${pct(r.finished, r.starts)}%`) } ] }),
      s.dailies.length ? h("p", { class: "small muted" }, "Small moments finished: ", s.dailies.map((d) => `${DAILY[d.kind] ?? d.kind} ${n(d.n)}`).join(" · ")) : null));
}

// ---------------------------------------------------------------- one table of settings
async function viewCompanionSection(id) {
  const s = await api("GET", `/admin/api/buddy/${encodeURIComponent(id)}`);
  const byId = (f) => s.fields.find((x) => x.id === f);
  const cell = (f, item) => {
    const v = at(item, f.id);
    if (f.type === "bool") return h("span", { class: `pill ${v ? "published" : "draft"}` }, v ? "yes" : "no");
    if (f.type === "select") return f.options.find((o) => o.value === v)?.label ?? v;
    if (f.type === "color") return swatch(v);
    if (f.type === "int") return n(v);
    return f.id === s.name ? h("b", {}, v) : h("span", { class: "small" }, v);
  };
  const add = s.add ? h("button", { class: "btn primary", type: "button", onclick: () => editCompanionEntry(s, null) }, "Add") : null;
  return h("div", {},
    header("Companions", s.intro, add),
    companionTabs(id, s.sections),
    dataTable({
      rows: s.items, empty: "Nothing here yet.", onRow: (item) => editCompanionEntry(s, item),
      columns: [
        ...(id === "eggs" ? [{ label: "", cell: (e) => img(`/media/characters/egg-${e.key}.webp`, "thumb egg") }] : []),
        ...(["stages", "bond"].includes(id) ? [{ label: "No.", num: true, cell: (e) => e.key }] : []),
        ...s.columns.map(byId).map((f) => ({ label: f.id === "enabled" ? "In use" : f.label, num: f.type === "int", sort: ["text", "int", "select"].includes(f.type) ? (i) => (f.type === "int" ? at(i, f.id) : String(at(i, f.id)).toLowerCase()) : null, cell: (i) => cell(f, i) })),
        { label: "", cell: (item) => h("button", { class: "btn small", type: "button", onclick: () => editCompanionEntry(s, item) }, "Edit") },
      ],
    }));
}

/** The form for one entry, in a dialog. `item` null = a new one. */
function editCompanionEntry(s, item) {
  const draft = structuredClone(item ?? {});
  if (!item) for (const f of s.fields) if (!f.when) setAt(draft, f.id, f.type === "bool" ? true : f.type === "int" ? f.min : f.type === "select" ? (Array.isArray(s.add) && f.id === "kind" ? s.add[0] : f.options[0].value) : f.type === "lines" || f.type === "rows" ? [] : "");
  const form = h("div", { class: "form-grid" }), errorBox = h("div", { class: "error-box", hidden: true, role: "alert" });
  const touch = () => { state.dirty = true; };

  const control = (f, obj, id = f.id) => {
    const v = at(obj, id), change = (x) => { setAt(obj, id, x); touch(); };
    if (f.type === "bool") return h("input", { type: "checkbox", checked: v, onchange: (e) => change(e.target.checked) });
    if (f.type === "select") {
      const options = !item && f.id === "kind" && Array.isArray(s.add) ? f.options.filter((o) => s.add.includes(o.value)) : f.options;
      return h("select", { value: v, disabled: Boolean(item && f.fixed), "aria-label": f.label, onchange: (e) => { change(e.target.value); if (f.id === "kind" && !item) draw(); } }, options.map((o) => h("option", { value: o.value, selected: o.value === v }, o.label)));
    }
    if (f.type === "int") return h("input", { type: "number", step: 1, min: f.min, max: f.max, value: v, oninput: (e) => change(e.target.value === "" ? "" : Number(e.target.value)) });
    if (f.type === "color") return h("input", { type: "color", value: v || "#000000", oninput: (e) => change(e.target.value) });
    if (f.type === "area") return h("textarea", { rows: f.max > 400 ? 6 : 3, maxlength: f.max, value: v ?? "", oninput: (e) => change(e.target.value) });
    return h("input", { type: "text", maxlength: f.max, value: v ?? "", "aria-label": f.label, placeholder: obj === draft ? null : f.label, oninput: (e) => change(e.target.value) });
  };

  /** A list of small rows: lines of text, or answers with a trait and an ending. */
  const rows = (f) => {
    if (!Array.isArray(at(draft, f.id))) setAt(draft, f.id, []);
    const list = at(draft, f.id), blank = () => (f.type === "lines" ? "" : Object.fromEntries(f.columns.map((c) => [c.id, c.type === "select" ? c.options[0].value : ""])));
    while (list.length < f.minItems) list.push(blank());
    const box = h("div", { class: "list-edit" });
    const paint = () => fill(box, list.map((r, i) => h("div", { class: "row" }, h("span", { class: "n" }, i + 1),
      f.type === "lines" ? h("input", { type: "text", maxlength: f.max, value: r, "aria-label": `${f.label} ${i + 1}`, oninput: (e) => { list[i] = e.target.value; touch(); } }) : f.columns.map((c) => control(c, r)),
      h("button", { class: "icon-btn", type: "button", "aria-label": `Remove ${i + 1}`, disabled: list.length <= f.minItems, onclick: () => { list.splice(i, 1); touch(); paint(); } }, "✕"))),
      list.length < f.maxItems ? h("div", {}, h("button", { class: "linkish", type: "button", onclick: () => { list.push(blank()); touch(); paint(); } }, "+ Add")) : null);
    paint();
    return box;
  };

  const draw = () => {
    let group = "";
    fill(form, visibleFields(s, draft).flatMap((f) => {
      const title = f.group && f.group !== group ? h("h3", { class: "full" }, (group = f.group)) : null;
      if (f.type === "bool") return [title, h("div", { class: "field full" }, h("label", { class: "check" }, control(f, draft), f.label))];
      if (f.type === "rows" || f.type === "lines") return [title, h("div", { class: "field full" }, h("span", { class: "label" }, f.label), rows(f), f.hint ? h("span", { class: "hint" }, f.hint) : null)];
      return [title, field(f.label, control(f, draft), f.hint, f.type === "area")];
    }));
  };
  draw();

  const close = () => { state.dirty = false; d.close(); };
  const leave = async () => { if (!state.dirty || (await confirmBox({ title: "Close without saving?", body: "Your changes will be lost.", ok: "Close", danger: true }))) close(); };
  const save = h("button", { class: "btn primary", type: "button", onclick: async () => {
    errorBox.hidden = true; save.disabled = true;
    try { await api(item ? "PUT" : "POST", `/admin/api/buddy/${s.id}`, draft); toast("Saved. Players see it the next time their app asks."); close(); route(); }
    catch (e) { errorBox.textContent = e.message; errorBox.hidden = false; errorBox.scrollIntoView({ block: "nearest" }); }
    finally { save.disabled = false; }
  } }, item ? "Save" : "Add");
  const remove = item && s.removable ? h("button", { class: "btn danger", type: "button", onclick: async () => {
    if (!(await confirmBox({ title: "Remove this entry?", body: "It's gone for good. To hide it for a while, untick “In use” instead. What players already have in their journals stays.", ok: "Remove", danger: true }))) return;
    try { await api("POST", `/admin/api/buddy-remove/${s.id}`, { key: item.key }); toast("Removed."); close(); route(); }
    catch (e) { errorBox.textContent = e.message; errorBox.hidden = false; }
  } }, "Remove") : null;
  const title = item ? String(at(item, s.name)) : `Add to ${s.title.toLowerCase()}`;
  const d = h("dialog", { class: "wide", "aria-label": title }, h("h2", {}, title.length > 60 ? `${title.slice(0, 57)}…` : title), form, errorBox,
    h("div", { class: "buttons" }, remove, h("span", { class: "grow" }), h("button", { class: "btn", type: "button", onclick: leave }, "Cancel"), save));
  d.addEventListener("cancel", (e) => { e.preventDefault(); leave(); });
  d.addEventListener("close", () => d.remove());
  document.body.append(d);
  d.showModal();
}
