// MaterialBox web: manage profiles, each profile's addons, and signed-in devices.
// Everything goes through this server's /api; addon manifests are fetched straight from the addon.
// Text from the server or addons is only ever set with textContent (never as HTML).
"use strict";

import { CHARACTERS, character } from "./characters.js";

const COLORS = [0xFF6B45E0, 0xFF0B8A6B, 0xFFC2410C, 0xFF2563EB, 0xFFBE185D, 0xFF7C6F00];
const TOKEN_KEY = "mb_token";
const app = document.getElementById("app");

const state = { profiles: [], selected: null, overview: null, devices: [], manifests: new Map(), tab: "profile", lib: null };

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
  lock: "M6 22q-.8 0-1.4-.6T4 20V10q0-.8.6-1.4T6 8h1V6q0-2.1 1.5-3.5T12 1q2.1 0 3.5 1.5T17 6v2h1q.8 0 1.4.6T20 10v10q0 .8-.6 1.4T18 22zm6-5q.8 0 1.4-.6T14 15q0-.8-.6-1.4T12 13q-.8 0-1.4.6T10 15q0 .8.6 1.4T12 17M9 8h6V6q0-1.3-.9-2.1T12 3q-1.3 0-2.1.9T9 6z",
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
    el("p", { class: "muted", text: "Manage your profiles, their addons, library and settings." }),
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
  state.lib = null;
  await guarded(async () => { await loadOverview(); renderMain(); });
}

function renderMain() {
  const profile = state.profiles.find((p) => p.id === state.selected);
  app.replaceChildren(
    el("header", { class: "top" },
      el("img", { src: "icon.svg", alt: "" }),
      el("h1", { text: "MaterialBox" }),
      el("a", { class: "filled button", href: "watch/", text: "Watch" }),
      el("button", { class: "outlined", onclick: signOut, text: "Sign out" })),
    el("h2", { class: "section-title", text: "Profiles" }),
    profilesGrid(),
    profile ? profileHeader(profile) : null,
    ...(profile ? tabContent(profile) : []),
    el("h2", { class: "section-title", text: "Account" }),
    accountCard(),
    el("h2", { class: "section-title", text: "Signed-in devices" }),
    devicesCard(),
  );
}

/** A profile's picture: its character, or the first letter of its name, on its colour. */
const avatar = (p, size = "") => el("span", { class: `avatar ${size}`, style: `background:${hex(p.color)}` },
  character(p.avatar, p.color) || (p.name || "?").slice(0, 1).toUpperCase());

function profilesGrid() {
  const tiles = state.profiles.map((p) => el("button", {
    class: "profile-tile", "aria-pressed": String(p.id === state.selected), onclick: () => selectProfile(p.id),
  }, el("span", { class: "avatar-wrap" },
    avatar(p),
    p.locked ? el("span", { class: "lock-badge", title: "Locked with a PIN" }, icon("lock")) : null), p.name));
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
    const free = CHARACTERS.find((c) => !state.profiles.some((p) => p.avatar === c.id));
    const p = await api("POST", "/profiles", { name: "Profile " + (state.profiles.length + 1), color, avatar: free?.id });
    state.profiles.push(p);
    state.selected = p.id;
    await loadOverview();
    renderMain();
    document.getElementById("profile-name")?.select();
    toast("Profile added. Give it a name.");
  });
}

function profileCard(p) {
  const name = el("input", { id: "profile-name", value: p.name, maxlength: "40", "aria-label": "Profile name" });
  let color = Number(p.color);
  let look = CHARACTERS.some((c) => c.id === p.avatar) ? p.avatar : "";
  const looks = el("div", { class: "looks", role: "radiogroup", "aria-label": "Picture" });
  const drawLooks = () => looks.replaceChildren(...[{ id: "", name: "First letter" }, ...CHARACTERS].map((c) => el("button", {
    class: "look", role: "radio", "aria-checked": String(c.id === look), "aria-label": c.name, title: c.name,
    onclick: () => { look = c.id; drawLooks(); looks.querySelector('[aria-checked="true"]').focus(); },
  }, avatar({ name: name.value || p.name, color, avatar: c.id }))));
  drawLooks();
  const swatches = el("div", { class: "swatches", role: "radiogroup", "aria-label": "Colour" },
    COLORS.map((c) => el("button", {
      class: "swatch", role: "radio", "aria-checked": String(c === color), "aria-label": hex(c), style: `background:${hex(c)}`,
      onclick: (e) => {
        color = c;
        for (const s of swatches.children) s.setAttribute("aria-checked", String(s === e.currentTarget));
        drawLooks();
      },
    })));
  const save = async () => guarded(async () => {
    const updated = await api("PATCH", `/profiles/${encodeURIComponent(p.id)}`, { name: name.value.trim() || p.name, color, avatar: look });
    Object.assign(p, { avatar: null }, updated);
    renderMain();
    toast("Saved");
  });
  name.addEventListener("keydown", (e) => { if (e.key === "Enter") save(); });
  return el("section", { class: "card" },
    el("h2", { text: "Profile" }),
    el("div", { class: "stack", style: "margin-top:16px" },
      el("label", { class: "field", for: "profile-name" }, "Name", name),
      el("div", { class: "field" }, el("span", { class: "small muted", text: "Picture" }), looks),
      el("div", { class: "field" }, el("span", { class: "small muted", text: "Colour" }), swatches),
      el("div", { class: "row" },
        el("button", { class: "filled", onclick: save, text: "Save" }),
        el("span", { class: "grow" }),
        state.profiles.length > 1 ? el("button", { class: "text danger", onclick: () => deleteProfile(p), text: "Delete profile" }) : null)),
    pinSection(p));
}

function pinSection(p) {
  const pin = el("input", { type: "password", inputmode: "numeric", pattern: "[0-9]{4}", maxlength: "4", autocomplete: "off", id: "pin", placeholder: "4 digits" });
  const pw = el("input", { type: "password", autocomplete: "current-password", id: "pin-pw" });
  const err = el("p", { class: "error" });
  pin.addEventListener("input", () => { pin.value = pin.value.replace(/\D/g, "").slice(0, 4); });
  const send = async (value) => {
    err.textContent = "";
    if (value !== null && !/^[0-9]{4}$/.test(value)) { err.textContent = "A PIN is 4 digits."; return; }
    if (!pw.value) { err.textContent = "Enter the account password."; return; }
    try {
      const updated = await api("POST", `/profiles/${encodeURIComponent(p.id)}/pin`, { password: pw.value, pin: value });
      Object.assign(p, updated, { locked: !!updated.locked });
      renderMain();
      toast(value === null ? "PIN removed" : `${p.name} is locked with a PIN`);
    } catch (e) {
      if (e instanceof Unauthorized) return guarded(() => { throw e; });
      err.textContent = e.message;
    }
  };
  return el("div", { class: "stack", style: "margin-top:28px" },
    el("div", {},
      el("h3", { class: "row", style: "gap:8px" }, icon("lock"), p.locked ? "Locked with a PIN" : "PIN lock"),
      el("p", { class: "small muted", style: "margin-top:4px", text: p.locked
        ? "Devices ask for this PIN before opening the profile. Changing or removing it needs the account password."
        : "Ask for a 4-digit PIN before this profile can be opened on a device. Setting it needs the account password." })),
    el("div", { class: "pin-row" },
      el("label", { class: "field", for: "pin" }, p.locked ? "New PIN" : "PIN", pin),
      el("label", { class: "field", for: "pin-pw" }, "Account password", pw)),
    err,
    el("div", { class: "row" },
      el("button", { class: "tonal", onclick: () => send(pin.value), text: p.locked ? "Change PIN" : "Set PIN" }),
      p.locked ? el("button", { class: "text danger", onclick: () => send(null), text: "Remove PIN" }) : null));
}

function profileHeader(p) {
  const counts = state.overview?.counts || {};
  const stat = (n, label) => el("span", { class: "chip" }, el("b", { text: String(n || 0) }), " " + label);
  const tabs = [["profile", "Profile & addons"], ["library", "Library"], ["settings", "Settings"]];
  return el("section", { class: "card", style: "margin-top:16px" },
    el("div", { class: "row" },
      avatar(p, "small"),
      el("h2", { class: "grow", text: p.name })),
    el("div", { class: "stats" },
      stat(counts.progress, "in progress"), stat(counts.watched, "episodes watched"), stat(counts.watchlist, "on watchlist")),
    el("div", { class: "tabs", role: "tablist" }, tabs.map(([id, label]) => el("button", {
      role: "tab", "aria-selected": String(state.tab === id), class: "tab",
      onclick: () => { state.tab = id; renderMain(); },
    }, label))));
}

function tabContent(p) {
  if (state.tab === "library" || state.tab === "settings") {
    if (!state.lib) {
      loadLibrary(p);
      return [el("section", { class: "card" }, el("p", { class: "muted", text: "Loading…" }))];
    }
    return state.tab === "library" ? libraryCards(p) : [settingsCard(p)];
  }
  return [profileCard(p), addonsCard(p)];
}

async function loadLibrary(p) {
  await guarded(async () => {
    const get = (kind) => api("GET", `/profiles/${encodeURIComponent(p.id)}/records?kind=${kind}`);
    const [progress, log, watchlist, setting] = await Promise.all(["progress", "log", "watchlist", "setting"].map(get));
    if (state.selected !== p.id) return;
    state.lib = { progress, log, watchlist, settings: Object.fromEntries(setting.map((r) => [r.key, r.value])) };
    renderMain();
  });
}

async function removeRecord(p, kind, key, message) {
  await guarded(async () => {
    await api("DELETE", `/profiles/${encodeURIComponent(p.id)}/records?kind=${kind}&key=${encodeURIComponent(key)}`);
    state.lib[kind] = state.lib[kind].filter((r) => r.key !== key);
    if (state.overview?.counts?.[kind]) state.overview.counts[kind]--;
    renderMain();
    toast(message);
  });
}

function poster(item, cls = "poster") {
  const box = el("div", { class: cls, "aria-hidden": "true", text: (item?.title || "?").slice(0, 1) });
  const src = item?.poster || item?.background;
  if (typeof src === "string" && /^https:\/\//.test(src)) {
    const img = el("img", { alt: "", referrerpolicy: "no-referrer", loading: "lazy" });
    img.addEventListener("load", () => { box.textContent = ""; box.append(img); }, { once: true });
    img.src = src;
  }
  return box;
}

const removeBtn = (label, onclick) => el("button", { class: "icon-btn", title: label, "aria-label": label, onclick }, icon("delete"));

function libraryCards(p) {
  const { progress, log, watchlist } = state.lib;
  const pct = (e) => (e.durationMs > 0 ? Math.min(100, Math.round((e.positionMs / e.durationMs) * 100)) : 0);

  const cont = el("section", { class: "card" }, el("h2", { text: "Continue watching" }));
  if (!progress.length) cont.append(el("p", { class: "empty", text: "Nothing in progress." }));
  else cont.append(el("div", { class: "list" }, progress.map((r) => {
    const e = r.value || {};
    return el("div", { class: "item" }, poster(e.item, "thumb"),
      el("div", { class: "grow" },
        el("div", { class: "title", text: e.item?.title || r.key }),
        el("div", { class: "sub", text: [e.episodeLabel, pct(e) + "%", ago(r.updatedAt)].filter(Boolean).join(" · ") }),
        el("div", { class: "bar" }, el("span", { style: `width:${pct(e)}%` }))),
      removeBtn("Remove from Continue watching", () => removeRecord(p, "progress", r.key, "Removed from Continue watching")));
  })));

  const wl = el("section", { class: "card" }, el("h2", { text: "Watchlist" }));
  if (!watchlist.length) wl.append(el("p", { class: "empty", text: "The watchlist is empty." }));
  else wl.append(el("div", { class: "posters" }, watchlist.map((r) => {
    const item = r.value || {};
    return el("div", { class: "poster-card" }, poster(item),
      el("div", { class: "row", style: "gap:4px;flex-wrap:nowrap" },
        el("div", { class: "grow" },
          el("div", { class: "title", text: item.title || r.key }),
          el("div", { class: "sub", text: item.year || "" })),
        removeBtn("Remove " + (item.title || "") + " from watchlist", () => removeRecord(p, "watchlist", r.key, "Removed from watchlist"))));
  })));

  const hist = el("section", { class: "card" }, el("h2", { text: "History" }));
  if (!log.length) hist.append(el("p", { class: "empty", text: "Nothing watched yet." }));
  else {
    const shown = state.histAll ? log : log.slice(0, 30);
    const days = new Map();
    for (const r of shown) {
      const d = new Date(r.updatedAt).toLocaleDateString(undefined, { weekday: "long", month: "long", day: "numeric" });
      if (!days.has(d)) days.set(d, []);
      days.get(d).push(r);
    }
    for (const [day, rows] of days) {
      hist.append(el("h3", { class: "day", text: day }), el("div", { class: "list", style: "margin-top:8px" }, rows.map((r) => {
        const e = r.value || {};
        return el("div", { class: "item" }, poster(e.item, "thumb"),
          el("div", { class: "grow" },
            el("div", { class: "title", text: e.item?.title || r.key }),
            el("div", { class: "sub", text: [e.episodeLabel, new Date(r.updatedAt).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" })].filter(Boolean).join(" · ") })),
          removeBtn("Remove from history", () => removeRecord(p, "log", r.key, "Removed from history")));
      })));
    }
    if (log.length > shown.length) hist.append(el("div", { class: "row", style: "justify-content:center;margin-top:12px" },
      el("button", { class: "tonal", onclick: () => { state.histAll = true; renderMain(); }, text: `Show all ${log.length}` })));
  }
  return [cont, wl, hist];
}

const SETTINGS = [
  { title: "Appearance", items: [
    { key: "theme_mode", label: "Theme", type: "choice", def: "SYSTEM", options: [["SYSTEM", "System"], ["LIGHT", "Light"], ["DARK", "Dark"]] },
    { key: "pure_black", label: "Pure black in dark mode", type: "bool", def: false },
    { key: "hero_trailers", label: "Trailer previews on Home", type: "bool", def: false },
  ] },
  { title: "Playback", items: [
    { key: "autoplay_next", label: "Autoplay next episode", type: "bool", def: true },
    { key: "skip_mode", label: "Skip openings and endings", type: "choice", def: "BUTTON", options: [["OFF", "Off"], ["BUTTON", "Button"], ["AUTO", "Automatic"]] },
    { key: "ambient_mode", label: "Ambient mode", type: "bool", def: true },
  ] },
  { title: "Player", items: [
    { key: "player_anime", label: "Anime", type: "choice", def: "MPV", options: [["MPV", "mpv"], ["EXOPLAYER", "ExoPlayer"]] },
    { key: "player_series", label: "Shows", type: "choice", def: "EXOPLAYER", options: [["MPV", "mpv"], ["EXOPLAYER", "ExoPlayer"]] },
    { key: "player_movie", label: "Movies", type: "choice", def: "EXOPLAYER", options: [["MPV", "mpv"], ["EXOPLAYER", "ExoPlayer"]] },
  ] },
];

function settingsCard(p) {
  const values = state.lib.settings;
  const set = async (key, value) => guarded(async () => {
    await api("PUT", `/profiles/${encodeURIComponent(p.id)}/settings`, { [key]: value });
    values[key] = value;
    renderMain();
    toast("Saved");
  });
  const card = el("section", { class: "card" },
    el("h2", { text: "Settings" }),
    el("p", { class: "small muted", style: "margin-top:4px", text: `${p.name}'s settings on every device. Devices pick up changes the next time the app opens.` }));
  for (const group of SETTINGS) {
    card.append(el("h3", { class: "day", text: group.title }));
    const list = el("div", { class: "list", style: "margin-top:8px" });
    for (const s of group.items) {
      const v = values[s.key] ?? s.def;
      const control = s.type === "bool"
        ? el("button", { class: "switch", role: "switch", "aria-checked": String(!!v), "aria-label": s.label, onclick: () => set(s.key, !v) }, el("span"))
        : el("div", { class: "segmented", role: "radiogroup", "aria-label": s.label }, s.options.map(([val, text]) =>
          el("button", { role: "radio", "aria-checked": String(v === val), onclick: () => v !== val && set(s.key, val) }, text)));
      list.append(el("div", { class: "item setting" }, el("div", { class: "grow title", text: s.label }), control));
    }
    card.append(list);
  }
  return card;
}

function accountCard() {
  const cur = el("input", { type: "password", autocomplete: "current-password", id: "pw-cur", required: true });
  const nw = el("input", { type: "password", autocomplete: "new-password", id: "pw-new", minlength: "12", required: true });
  const again = el("input", { type: "password", autocomplete: "new-password", id: "pw-again", required: true });
  const others = el("input", { type: "checkbox", id: "pw-others", checked: true });
  const err = el("p", { class: "error" });
  const btn = el("button", { class: "filled", type: "submit", text: "Change password" });
  const form = el("form", {
    class: "stack",
    onsubmit: async (e) => {
      e.preventDefault();
      err.textContent = "";
      if (nw.value.length < 12) { err.textContent = "Use at least 12 characters."; return; }
      if (nw.value !== again.value) { err.textContent = "The new passwords don't match."; return; }
      btn.disabled = true;
      try {
        await api("POST", "/password", { current: cur.value, new: nw.value, signOutOthers: others.checked });
        form.reset();
        toast(others.checked ? "Password changed. Other devices were signed out." : "Password changed");
        await loadAll();
      } catch (e2) {
        if (e2 instanceof Unauthorized) return guarded(() => { throw e2; });
        err.textContent = e2.message;
      }
      btn.disabled = false;
    },
  },
  el("label", { class: "field", for: "pw-cur" }, "Current password", cur),
  el("label", { class: "field", for: "pw-new" }, "New password (12+ characters)", nw),
  el("label", { class: "field", for: "pw-again" }, "New password again", again),
  el("label", { class: "check", for: "pw-others" }, others, "Sign out every other device"),
  err, el("div", { class: "row" }, btn));

  const backupBtn = el("button", { class: "tonal", text: "Download backup" });
  backupBtn.addEventListener("click", () => guarded(async () => {
    backupBtn.disabled = true;
    try {
      const res = await fetch("/api/backup", { headers: { Authorization: "Bearer " + localStorage.getItem(TOKEN_KEY) } });
      if (res.status === 401) throw new Unauthorized();
      if (!res.ok) throw new Error("Couldn't make a backup");
      const url = URL.createObjectURL(await res.blob());
      const a = el("a", { href: url, download: `materialbox-${new Date().toISOString().slice(0, 10)}.db` });
      document.body.append(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(url), 10_000);
    } finally { backupBtn.disabled = false; }
  }));

  // Code sign-in: a TV or computer shows a code; entering it here signs that device in.
  const code = el("input", { id: "pair-code", autocomplete: "off", autocapitalize: "characters", spellcheck: "false", maxlength: "12", placeholder: "ABCD-EFGH", required: true,
    oninput: () => { code.value = code.value.toUpperCase(); } });
  const pairErr = el("p", { class: "error" });
  const pairBtn = el("button", { class: "filled", type: "submit", text: "Find device" });
  let found = null;
  const pairForm = el("form", {
    class: "stack",
    onsubmit: async (e) => {
      e.preventDefault();
      pairErr.textContent = "";
      pairBtn.disabled = true;
      try {
        if (!found) {
          const info = await api("POST", "/pair/lookup", { code: code.value });
          found = code.value;
          code.disabled = true;
          pairBtn.textContent = `Sign in “${info.deviceName}”`;
        } else {
          await api("POST", "/pair/approve", { code: found });
          toast("Device signed in");
          pairForm.reset(); found = null; code.disabled = false; pairBtn.textContent = "Find device";
          await loadAll();
        }
      } catch (e2) {
        if (e2 instanceof Unauthorized) return guarded(() => { throw e2; });
        pairErr.textContent = e2.message;
        found = null; code.disabled = false; pairBtn.textContent = "Find device";
      }
      pairBtn.disabled = false;
    },
  },
  el("label", { class: "field", for: "pair-code" }, "Code shown on the device", code),
  pairErr, el("div", { class: "row" }, pairBtn));

  return el("section", { class: "card" },
    el("h3", { text: "Sign in a device" }),
    el("p", { class: "small muted", style: "margin:4px 0 16px", text: "On a TV or computer, choose “Sign in with a code”, then enter the code it shows. Only approve devices you own." }),
    pairForm,
    el("h3", { style: "margin-top:28px", text: "Password" }),
    el("p", { class: "small muted", style: "margin:4px 0 16px", text: "Once changed here, the password in the server's .env file no longer works (see the server guide to reset it)." }),
    form,
    el("h3", { style: "margin-top:28px", text: "Backup" }),
    el("p", { class: "small muted", style: "margin:4px 0 16px", text: "A copy of everything on the server: profiles, libraries and addons. The server also keeps a week of nightly backups." }),
    backupBtn);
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
