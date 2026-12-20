// MaterialBox web: manage profiles, each profile's addons, and signed-in devices.
// Everything goes through this server's /api; addon manifests are fetched straight from the addon.
// Text from the server or addons is only ever set with textContent (never as HTML).
"use strict";

const COLORS = [0xFF6B45E0, 0xFF0B8A6B, 0xFFC2410C, 0xFF2563EB, 0xFFBE185D, 0xFF7C6F00];
const TOKEN_KEY = "mb_token";
const app = document.getElementById("app");

const state = { profiles: [], selected: null, overview: null, devices: [], manifests: new Map() };

// ---------- helpers ----------

function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === undefined || v === null || v === false) continue;
    if (k === "class") node.className = v;
    else if (k.startsWith("on")) node.addEventListener(k.slice(2), v);
    else if (k === "text") node.textContent = v;
    else if (k === "style") node.style.cssText = v;
    else node.setAttribute(k, v === true ? "" : v);
  }
  for (const c of children.flat()) if (c != null && c !== false) node.append(c instanceof Node ? c : document.createTextNode(String(c)));
  return node;
}

const ICONS = {
  delete: "M7 21q-.8 0-1.4-.6T5 19V6H4V4h5V3h6v1h5v2h-1v13q0 .8-.6 1.4T17 21zm2-4h2V8H9zm4 0h2V8h-2z",
  logout: "M5 21q-.8 0-1.4-.6T3 19V5q0-.8.6-1.4T5 3h7v2H5v14h7v2zm11-4-1.4-1.4 2.6-2.6H9v-2h8.2l-2.6-2.6L16 7l5 5z",
};
function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("aria-hidden", "true");
  const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  path.setAttribute("d", ICONS[name]);
  svg.append(path);
  return svg;
}

const hex = (argb) => "#" + (Number(argb) & 0xffffff).toString(16).padStart(6, "0");

function toast(text) {
  const t = document.getElementById("toast");
  t.textContent = text;
  t.classList.add("show");
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => t.classList.remove("show"), 3000);
}

function confirmDialog(title, text, ok = "Delete") {
  const d = document.getElementById("confirm");
  document.getElementById("confirm-title").textContent = title;
  document.getElementById("confirm-text").textContent = text;
  document.getElementById("confirm-ok").textContent = ok;
  d.returnValue = "";
  d.showModal();
  return new Promise((resolve) => d.addEventListener("close", () => resolve(d.returnValue === "ok"), { once: true }));
}

function ago(ms) {
  const s = (Date.now() - ms) / 1000;
  if (s < 60) return "just now";
  const rtf = new Intl.RelativeTimeFormat(undefined, { numeric: "auto" });
  for (const [unit, secs] of [["day", 86400], ["hour", 3600], ["minute", 60]]) {
    if (s >= secs) return rtf.format(-Math.floor(s / secs), unit);
  }
}

// ---------- API ----------

class Unauthorized extends Error {}

async function api(method, path, body) {
  const token = localStorage.getItem(TOKEN_KEY);
  const res = await fetch("/api" + path, {
    method,
    headers: {
      ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: "Bearer " + token } : {}),
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (res.status === 401 && path !== "/login") throw new Unauthorized();
  if (!res.ok) {
    let msg = "Something went wrong (" + res.status + ")";
    try { msg = (await res.json()).error || msg; } catch {}
    throw new Error(msg);
  }
  return res.status === 204 ? null : res.json();
}

async function guarded(fn) {
  try {
    return await fn();
  } catch (e) {
    if (e instanceof Unauthorized) { localStorage.removeItem(TOKEN_KEY); renderSignIn("You were signed out. Sign in again."); return; }
    toast(e.message || "Couldn't reach the server");
  }
}

// ---------- addon manifests (fetched from the addon itself) ----------

function normalizeManifestUrl(input) {
  let url = input.trim();
  if (/^stremio:\/\//i.test(url)) url = "https://" + url.slice(10);
  if (!/^https?:\/\//i.test(url)) url = "https://" + url;
  url = url.replace(/\/+$/, "");
  if (!url.endsWith("/manifest.json")) url += "/manifest.json";
  return url;
}

async function manifest(url) {
  if (state.manifests.has(url)) return state.manifests.get(url);
  const p = fetch(url, { referrerPolicy: "no-referrer", credentials: "omit" })
    .then((r) => { if (!r.ok) throw new Error("HTTP " + r.status); return r.json(); })
    .catch(() => null);
  state.manifests.set(url, p);
  return p;
}

function provides(m) {
  const names = (m.resources || []).map((r) => (typeof r === "string" ? r : r && r.name));
  return ["catalog", "meta", "stream", "subtitles"].filter((n) => names.includes(n));
}

// ---------- screens ----------

function renderSignIn(error = "") {
  const pw = el("input", { type: "password", autocomplete: "current-password", required: true, id: "pw" });
  const err = el("p", { class: "error", text: error });
  const btn = el("button", { class: "filled", type: "submit", text: "Sign in" });
  const form = el("form", {
    class: "stack",
    onsubmit: async (e) => {
      e.preventDefault();
      btn.disabled = true; err.textContent = "";
      try {
        const r = await api("POST", "/login", { password: pw.value, deviceName: "Web browser" });
        localStorage.setItem(TOKEN_KEY, r.token);
        await loadAll();
      } catch (e2) {
        err.textContent = e2.message === "Wrong password" ? "That password isn't right." : e2.message;
        btn.disabled = false; pw.select();
      }
    },
  }, el("label", { class: "field", for: "pw" }, "Account password", pw), err, btn);
  app.replaceChildren(el("section", { class: "signin" },
    el("img", { class: "logo", src: "icon.svg", alt: "" }),
    el("h1", { text: "MaterialBox" }),
    el("p", { class: "muted", text: "Manage your profiles, their addons and your signed-in devices." }),
    form));
  pw.focus();
}

async function loadAll() {
  await guarded(async () => {
    const [profiles, devices] = await Promise.all([api("GET", "/profiles"), api("GET", "/devices")]);
    state.profiles = profiles;
    state.devices = devices;
    if (!profiles.some((p) => p.id === state.selected)) state.selected = profiles[0]?.id ?? null;
    await loadOverview();
    renderMain();
  });
}

async function loadOverview() {
  state.overview = state.selected ? await api("GET", `/profiles/${encodeURIComponent(state.selected)}/overview`) : null;
}

async function selectProfile(id) {
  state.selected = id;
  await guarded(async () => { await loadOverview(); renderMain(); });
}

function renderMain() {
  const profile = state.profiles.find((p) => p.id === state.selected);
  app.replaceChildren(
    el("header", { class: "top" },
      el("img", { src: "icon.svg", alt: "" }),
      el("h1", { text: "MaterialBox" }),
      el("button", { class: "outlined", onclick: signOut, text: "Sign out" })),
    el("h2", { class: "section-title", text: "Profiles" }),
    profilesGrid(),
    profile ? profileCard(profile) : null,
    profile ? addonsCard(profile) : null,
    el("h2", { class: "section-title", text: "Signed-in devices" }),
    devicesCard(),
  );
}

function profilesGrid() {
  const tiles = state.profiles.map((p) => el("button", {
    class: "profile-tile", "aria-pressed": String(p.id === state.selected), onclick: () => selectProfile(p.id),
  }, el("span", { class: "avatar", style: `background:${hex(p.color)}`, text: (p.name || "?").slice(0, 1).toUpperCase() }), p.name));
  if (state.profiles.length < 8) {
    tiles.push(el("button", { class: "profile-tile add", onclick: addProfile },
      el("span", { class: "avatar", "aria-hidden": "true", text: "+" }), "Add profile"));
  }
  return el("div", { class: "profiles" }, tiles);
}

async function addProfile() {
  await guarded(async () => {
    const used = new Set(state.profiles.map((p) => Number(p.color)));
    const color = COLORS.find((c) => !used.has(c)) ?? COLORS[state.profiles.length % COLORS.length];
    const p = await api("POST", "/profiles", { name: "Profile " + (state.profiles.length + 1), color });
    state.profiles.push(p);
    state.selected = p.id;
    await loadOverview();
    renderMain();
    document.getElementById("profile-name")?.select();
    toast("Profile added. Give it a name.");
  });
}

function profileCard(p) {
  const counts = state.overview?.counts || {};
  const stat = (n, label) => el("span", { class: "chip" }, el("b", { text: String(n || 0) }), " " + label);
  const name = el("input", { id: "profile-name", value: p.name, maxlength: "40", "aria-label": "Profile name" });
  let color = Number(p.color);
  const swatches = el("div", { class: "swatches", role: "radiogroup", "aria-label": "Colour" },
    COLORS.map((c) => el("button", {
      class: "swatch", role: "radio", "aria-checked": String(c === color), "aria-label": hex(c), style: `background:${hex(c)}`,
      onclick: (e) => {
        color = c;
        for (const s of swatches.children) s.setAttribute("aria-checked", String(s === e.currentTarget));
      },
    })));
  const save = async () => guarded(async () => {
    const updated = await api("PATCH", `/profiles/${encodeURIComponent(p.id)}`, { name: name.value.trim() || p.name, color });
    Object.assign(p, updated);
    renderMain();
    toast("Saved");
  });
  name.addEventListener("keydown", (e) => { if (e.key === "Enter") save(); });
  return el("section", { class: "card", style: "margin-top:16px" },
    el("div", { class: "row" },
      el("span", { class: "avatar small", style: `background:${hex(p.color)}`, text: p.name.slice(0, 1).toUpperCase() }),
      el("h2", { class: "grow", text: p.name })),
    el("div", { class: "stats" },
      stat(counts.progress, "in progress"), stat(counts.watched, "episodes watched"), stat(counts.watchlist, "on watchlist")),
    el("div", { class: "stack", style: "margin-top:20px" },
      el("label", { class: "field", for: "profile-name" }, "Name", name),
      el("div", { class: "field" }, el("span", { class: "small muted", text: "Colour" }), swatches),
      el("div", { class: "row" },
        el("button", { class: "filled", onclick: save, text: "Save" }),
        el("span", { class: "grow" }),
        state.profiles.length > 1 ? el("button", { class: "text danger", onclick: () => deleteProfile(p), text: "Delete profile" }) : null)));
}

async function deleteProfile(p) {
  const ok = await confirmDialog(`Delete ${p.name}?`,
    "Its watch history, progress, watchlist and addons are deleted from the server. Devices using it switch to another profile.");
  if (!ok) return;
  await guarded(async () => {
    await api("DELETE", `/profiles/${encodeURIComponent(p.id)}`);
    state.selected = null;
    toast(`${p.name} deleted`);
    await loadAll();
  });
}

function addonsCard(p) {
  const urls = state.overview?.addons || [];
  const list = el("div", { class: "list" });
  for (const url of urls) list.append(addonRow(p, urls, url));

  const input = el("input", { type: "url", placeholder: "Paste an addon's manifest URL", "aria-label": "Addon manifest URL", autocomplete: "off", spellcheck: "false" });
  const addBtn = el("button", { class: "filled", text: "Add addon" });
  const add = async () => {
    if (!input.value.trim()) return;
    const url = normalizeManifestUrl(input.value);
    if (urls.includes(url)) { toast("That addon is already installed"); return; }
    addBtn.disabled = true;
    state.manifests.delete(url);
    const m = await manifest(url);
    if (!m) { toast("Couldn't load that addon. Check the URL."); addBtn.disabled = false; return; }
    if (!provides(m).some((r) => r !== "subtitles")) {
      toast(`${m.name || "That addon"} has no catalogs, details or streams`); addBtn.disabled = false; return;
    }
    await saveAddons(p, [...urls, url], `${m.name || "Addon"} added`);
  };
  addBtn.addEventListener("click", add);
  input.addEventListener("keydown", (e) => { if (e.key === "Enter") add(); });

  const others = state.profiles.filter((o) => o.id !== p.id);
  const copy = others.length ? el("div", { class: "row", style: "margin-top:12px" },
    el("span", { class: "small muted", text: "Copy addons from" }),
    ...others.map((o) => el("button", { class: "tonal", onclick: () => copyAddons(p, urls, o), text: o.name }))) : null;

  return el("section", { class: "card" },
    el("h2", { text: "Addons" }),
    el("p", { class: "small muted", style: "margin-top:4px", text: `Used by ${p.name} on every device. Devices pick up changes the next time the app opens.` }),
    urls.length ? list : el("p", { class: "empty", text: "No addons yet. Add one below, or copy them from another profile." }),
    el("div", { class: "add-row" }, input, addBtn),
    copy);
}

function addonRow(p, urls, url) {
  let host = url;
  try { host = new URL(url).host; } catch {}
  const logo = el("span", { class: "logo", "aria-hidden": "true", text: host.slice(0, 1).toUpperCase() });
  const title = el("div", { class: "title", text: host });
  const sub = el("div", { class: "sub", text: "Loading…" });
  manifest(url).then((m) => {
    if (!m) { sub.textContent = host + " · couldn't load details"; return; }
    title.textContent = m.name || host;
    if (m.version) title.append(el("span", { class: "tag", text: "v" + m.version }));
    const what = provides(m).map((r) => ({ catalog: "Catalogs", meta: "Details", stream: "Streams", subtitles: "Subtitles" })[r]);
    sub.textContent = [host, what.join(", ")].filter(Boolean).join(" · ");
    logo.textContent = (m.name || host).slice(0, 1).toUpperCase();
    if (typeof m.logo === "string" && /^https:\/\//.test(m.logo)) {
      const img = el("img", { class: "logo", alt: "", referrerpolicy: "no-referrer" });
      img.addEventListener("load", () => logo.replaceWith(img), { once: true });
      img.src = m.logo;
    }
  });
  return el("div", { class: "item" }, logo,
    el("div", { class: "grow" }, title, sub),
    el("button", {
      class: "icon-btn", title: "Remove", "aria-label": "Remove addon",
      onclick: async () => {
        const m = await manifest(url);
        const ok = await confirmDialog(`Remove ${m?.name || host}?`, `It's removed from ${p.name} on every device.`, "Remove");
        if (ok) await saveAddons(p, urls.filter((u) => u !== url), "Addon removed");
      },
    }, icon("delete")));
}

async function copyAddons(p, urls, from) {
  await guarded(async () => {
    const other = await api("GET", `/profiles/${encodeURIComponent(from.id)}/overview`);
    const added = other.addons.filter((u) => !urls.includes(u));
    if (!added.length) { toast(`${p.name} already has all of ${from.name}'s addons`); return; }
    await saveAddons(p, [...urls, ...added], `Copied ${added.length} addon${added.length === 1 ? "" : "s"} from ${from.name}`);
  });
}

async function saveAddons(p, urls, message) {
  await guarded(async () => {
    const r = await api("PUT", `/profiles/${encodeURIComponent(p.id)}/addons`, { urls });
    state.overview.addons = r.urls;
    renderMain();
    toast(message);
  });
}

function devicesCard() {
  const list = el("div", { class: "list", style: "margin-top:0" });
  for (const d of state.devices) {
    list.append(el("div", { class: "item" },
      el("div", { class: "grow" },
        el("div", { class: "title" }, d.name, d.current ? el("span", { class: "tag", text: "This browser" }) : null),
        el("div", { class: "sub", text: "Last seen " + ago(d.lastSeen) })),
      el("button", {
        class: "icon-btn", title: "Sign out", "aria-label": "Sign out " + d.name,
        onclick: async () => {
          if (d.current) return signOut();
          const ok = await confirmDialog(`Sign out ${d.name}?`, "It stops syncing until it signs in again with the password.", "Sign out");
          if (!ok) return;
          await guarded(async () => { await api("DELETE", `/devices/${encodeURIComponent(d.id)}`); await loadAll(); toast("Signed out"); });
        },
      }, icon("logout"))));
  }
  return el("section", { class: "card" }, list);
}

async function signOut() {
  try { await api("POST", "/logout"); } catch {}
  localStorage.removeItem(TOKEN_KEY);
  state.manifests.clear();
  renderSignIn();
}

// ---------- start ----------

if (localStorage.getItem(TOKEN_KEY)) loadAll(); else renderSignIn();
