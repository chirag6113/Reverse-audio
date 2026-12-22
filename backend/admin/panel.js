// Kindred admin panel. Plain DOM, no framework. All data is written with
// textContent / value (never innerHTML), so character text can't inject markup.

const $ = (id) => document.getElementById(id);

async function api(path, { method = "GET", body } = {}) {
  const res = await fetch(`/admin/api${path}`, {
    method,
    headers: body ? { "Content-Type": "application/json" } : {},
    body: body ? JSON.stringify(body) : undefined,
    credentials: "same-origin",
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const err = new Error(data.error || `HTTP ${res.status}`);
    err.status = res.status;
    throw err;
  }
  return data;
}

function show(view) {
  $("login-view").hidden = view !== "login";
  $("manager-view").hidden = view !== "manager";
  $("logout").hidden = view !== "manager";
  $("who").hidden = view !== "manager";
}

function showError(el, message) {
  el.textContent = message;
  el.hidden = !message;
}

// ---------- sign in / out ----------

$("login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const button = e.submitter;
  button.disabled = true;
  showError($("login-error"), "");
  try {
    const { username } = await api("/login", {
      method: "POST",
      body: { username: $("login-username").value, password: $("login-password").value },
    });
    $("login-password").value = "";
    await enterManager(username);
  } catch (err) {
    showError($("login-error"), err.message);
  } finally {
    button.disabled = false;
  }
});

$("logout").addEventListener("click", async () => {
  await api("/logout", { method: "POST", body: {} }).catch(() => {});
  show("login");
});

// ---------- character list ----------

let characters = [];

async function enterManager(username) {
  $("who").textContent = `Signed in as ${username}`;
  show("manager");
  await loadCharacters();
}

async function loadCharacters() {
  try {
    ({ characters } = await api("/characters"));
    renderList();
  } catch (err) {
    if (err.status === 401) show("login");
    else alert(`Couldn't load characters: ${err.message}`);
  }
}

function renderList() {
  const list = $("character-list");
  list.replaceChildren();
  $("count").textContent = `(${characters.length})`;
  if (characters.length === 0) {
    const li = document.createElement("li");
    li.className = "empty";
    li.textContent = "No characters yet. The app will show its built-in ones until you add some.";
    list.append(li);
    return;
  }
  for (const c of characters) {
    const li = document.createElement("li");
    li.className = "item";

    const swatch = document.createElement("span");
    swatch.className = "swatch";
    swatch.style.background = c.accentColor;

    const text = document.createElement("div");
    text.className = "text";
    const name = document.createElement("div");
    name.className = "name";
    name.textContent = c.name;
    const sub = document.createElement("div");
    sub.className = "sub";
    sub.textContent = [c.tagline, c.tags?.join(" · ")].filter(Boolean).join("  —  ");
    text.append(name, sub);

    const actions = document.createElement("div");
    actions.className = "actions";
    const edit = document.createElement("button");
    edit.className = "ghost";
    edit.textContent = "Edit";
    edit.addEventListener("click", () => openEditor(c));
    const del = document.createElement("button");
    del.className = "danger";
    del.textContent = "Delete";
    del.addEventListener("click", () => deleteCharacter(c));
    actions.append(edit, del);

    li.append(swatch, text, actions);
    list.append(li);
  }
}

async function deleteCharacter(c) {
  if (!confirm(`Delete "${c.name}"? Existing chats on phones keep their history, but the character disappears from Discover.`)) return;
  try {
    await api(`/characters/${encodeURIComponent(c.id)}`, { method: "DELETE" });
    await loadCharacters();
  } catch (err) {
    if (err.status === 401) show("login");
    else alert(`Couldn't delete: ${err.message}`);
  }
}

// ---------- editor ----------

let editingId = null;
const form = $("editor-form");

function openEditor(c = null) {
  editingId = c?.id ?? null;
  $("editor-title").textContent = c ? `Edit ${c.name}` : "New character";
  form.elements.name.value = c?.name ?? "";
  form.elements.tagline.value = c?.tagline ?? "";
  form.elements.description.value = c?.description ?? "";
  form.elements.greeting.value = c?.greeting ?? "";
  form.elements.tags.value = (c?.tags ?? []).join(", ");
  form.elements.creator.value = c?.creator ?? "";
  form.elements.accentColor.value = (c?.accentColor ?? "#E23B5A").toLowerCase();
  showError($("editor-error"), "");
  $("editor").showModal();
  form.elements.name.focus();
}

$("new-character").addEventListener("click", () => openEditor());
$("editor-cancel").addEventListener("click", () => $("editor").close());

form.addEventListener("submit", async (e) => {
  e.preventDefault();
  const body = {
    name: form.elements.name.value,
    tagline: form.elements.tagline.value,
    description: form.elements.description.value,
    greeting: form.elements.greeting.value,
    tags: form.elements.tags.value.split(",").map((t) => t.trim()).filter(Boolean),
    creator: form.elements.creator.value,
    accentColor: form.elements.accentColor.value,
  };
  const save = $("editor-save");
  save.disabled = true;
  try {
    if (editingId) await api(`/characters/${encodeURIComponent(editingId)}`, { method: "PUT", body });
    else await api("/characters", { method: "POST", body });
    $("editor").close();
    await loadCharacters();
  } catch (err) {
    if (err.status === 401) {
      $("editor").close();
      show("login");
    } else {
      showError($("editor-error"), err.message);
    }
  } finally {
    save.disabled = false;
  }
});

// ---------- start ----------

api("/me")
  .then(({ username }) => enterManager(username))
  .catch(() => show("login"));
