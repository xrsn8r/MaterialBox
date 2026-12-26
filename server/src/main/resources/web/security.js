// How you sign in: the sign-in page's choices, passkeys and recovery codes.
import { Unauthorized, ago, api, confirmDialog, el, icon, toast } from "./lib.js";
import * as passkeys from "./passkeys.js";

const post = (path, body) => api("POST", path, body);
const BROWSER = "Web browser";

/** A dialog of its own; resolves with whatever [build]'s close was called with. */
function sheet(title, build) {
  return new Promise((resolve) => {
    let result;
    const d = el("dialog", { "aria-label": title });
    const close = (v) => { result = v; d.close(); };
    d.append(el("h2", { text: title }), ...[build(close)].flat());
    d.addEventListener("close", () => { d.remove(); resolve(result); });
    document.body.append(d);
    d.showModal();
  });
}

/** A form whose problems show inside it. */
function form(fields, label, submit) {
  const err = el("p", { class: "error", role: "alert" });
  const btn = el("button", { class: "filled", type: "submit", text: label });
  return el("form", {
    class: "stack",
    onsubmit: async (e) => {
      e.preventDefault();
      err.textContent = ""; btn.disabled = true;
      try { await submit(); } catch (x) { err.textContent = x.message; fields.querySelector?.("input")?.select(); }
      btn.disabled = false;
    },
  }, fields, err, el("div", { class: "row" }, btn));
}

/** For a recovery code, or one made on the server. */
const codeField = (id) => el("input", { id, autocomplete: "off", autocapitalize: "characters", spellcheck: "false", required: true, placeholder: "ABCD-EFGH-JKMN-PQRS" });
const SCRIPT = "~/materialbox/server/sign-in-code.sh";
const serverCode = (why) => el("p", { class: "small muted" }, why, " Run this on your server for a code: ", el("code", { text: SCRIPT }));

// ---------- signing in ----------

/** Fills [into] with the ways to sign in, passkeys first. [done] gets the login. */
export async function signInForms(into, error, done) {
  let ways;
  try { ways = await api("GET", "/auth"); }
  catch (e) { into.replaceChildren(el("p", { class: "error", text: e.message }), el("button", { class: "tonal", text: "Try again", onclick: () => signInForms(into, "", done) })); return; }
  const err = el("p", { class: "error", role: "alert", text: error });

  const show = (way) => {
    err.textContent = way === first ? error : "";
    const others = [];
    if (way !== "passkey" && ways.passkeys) others.push(["passkey", "Use a passkey"]);
    if (way !== "code") others.push(["code", "Use a recovery code"]);
    into.replaceChildren(...(VIEWS[way]()), ...others.map(([w, label]) => el("button", { class: "text", text: label, onclick: () => show(w) })));
    into.querySelector("input")?.focus();
  };
  const VIEWS = {
    passkey: () => {
      const btn = el("button", { class: "filled big", onclick: async () => {
        btn.disabled = true; err.textContent = "";
        try { await done(await passkeys.signIn(post, BROWSER)); } catch (e) { err.textContent = e.message; }
        btn.disabled = false;
      } }, icon("key"), "Sign in with a passkey");
      return [btn, err];
    },
    code: () => {
      const code = codeField("code");
      return [form(el("label", { class: "field", for: "code" }, ways.passkeys ? "Recovery code" : "Code from your server", code), "Sign in", async () => done(await post("/recovery", { code: code.value, deviceName: BROWSER }))),
        ways.passkeys ? el("p", { class: "small muted", text: "Each code works once. Add a new passkey after signing in." }) : null,
        serverCode(ways.passkeys ? "No codes left?" : "This server has no passkey yet."), err].filter(Boolean);
    },
  };
  const first = ways.passkeys && passkeys.supported() ? "passkey" : "code";
  show(first);
}

// ---------- confirming ----------

/** Runs [action]; when the server wants to know it's really the owner, asks and runs it again. Undefined if they cancelled. */
export async function owner(action) {
  try { return await action(); }
  catch (e) { if (e.status !== 428) throw e; }
  return await confirmOwner() ? action() : undefined;
}

async function confirmOwner() {
  const ways = await api("GET", "/auth");
  return sheet("Confirm it's you", (close) => {
    const err = el("p", { class: "error", role: "alert" });
    const usePasskey = ways.passkeys && passkeys.supported() && el("button", { class: "filled", onclick: async () => {
      err.textContent = "";
      try { await passkeys.confirm(post); close(true); } catch (e) { if (e instanceof Unauthorized) close(false); err.textContent = e.message; }
    } }, "Use a passkey");
    const code = codeField("confirm-code");
    return el("div", { class: "stack" },
      el("p", { text: "This changes who can get into your account, or what leaves it." }),
      usePasskey ? [el("div", { class: "row" }, usePasskey), err]
        : [form(el("label", { class: "field", for: "confirm-code" }, "Recovery code", code), "Confirm", async () => { await post("/confirm", { code: code.value }); close(true); }), serverCode("No codes?")],
      el("div", { class: "row end" }, el("button", { class: "text", onclick: () => close(false), text: "Cancel" })));
  });
}

// ---------- the account page ----------

/** At the top of the page until there's a passkey that works and a way back in without it. */
export function setUpNotice(security) {
  if (!security || ready(security)) return null;
  const started = security.passkeys.length > 0;
  return el("section", { class: "card notice" },
    el("div", {},
      el("h3", { text: started ? "Finish setting up sign-in" : "Add a passkey" }),
      el("p", { text: started ? "A few steps are left, so that you can always get back in." : "Sign in with your fingerprint, face or device PIN. Without one, the next time needs a new code from your server." })),
    el("button", { class: "filled", text: started ? "See the steps" : "Set it up", onclick: () => document.getElementById("security").scrollIntoView({ behavior: "smooth" }) }));
}

const ready = (security) => security.passkeys.some((p) => p.lastUsed) && security.recoveryCodes > 0;

/** [reload] draws the page again; [guarded] shows problems and handles being signed out. */
export function securityCard(security, reload, guarded) {
  const run = (fn) => () => guarded(async () => { await fn(); });

  const add = run(async () => {
    const added = await owner(async () => { await passkeys.add(post, passkeys.thisDevice()); return true; });
    if (!added) return;
    await reload();
    toast("Passkey added");
  });
  const tryIt = run(async () => { await passkeys.confirm(post); await reload(); toast("It works"); });
  const makeCodes = run(async () => {
    if (security.recoveryCodes && !await confirmDialog("Make new codes?", "The codes you have now stop working.", "Make new codes")) return;
    const r = await owner(() => post("/recovery-codes", {}));
    if (!r) return;
    await showCodes(r.codes);
    await reload();
  });
  const list = el("div", { class: "list" }, security.passkeys.map((p) => el("div", { class: "item" },
    el("div", { class: "grow" },
      el("div", { class: "title", text: p.name }),
      el("div", { class: "sub", text: p.lastUsed ? "Last used " + ago(p.lastUsed) : "Not used yet" })),
    el("button", { class: "icon-btn", title: "Rename", "aria-label": "Rename " + p.name, onclick: run(() => rename(p, reload)) }, icon("edit")),
    el("button", { class: "icon-btn", title: "Remove", "aria-label": "Remove " + p.name, onclick: run(async () => {
      if (!await confirmDialog(`Remove ${p.name}?`, "It can't sign in here any more. Also delete it in the device's password manager, or the device keeps offering it.", "Remove")) return;
      if (await owner(() => api("DELETE", `/passkeys/${encodeURIComponent(p.id)}`).then(() => true))) { await reload(); toast("Passkey removed"); }
    }) }, icon("delete")))));

  const canAdd = passkeys.supported();
  const has = security.passkeys.length > 0, used = security.passkeys.some((p) => p.lastUsed), codes = security.recoveryCodes > 0;
  const step = (n, done, label, action, onclick, ready) => el("li", { class: done ? "done" : "" },
    el("span", { class: "mark", "aria-hidden": "true" }, done ? icon("check") : String(n)),
    el("span", { class: "grow" }, label, done ? el("span", { class: "tag", text: "Done" }) : null),
    done ? null : el("button", { class: ready ? "filled" : "tonal", disabled: !ready, onclick, text: action }));

  return el("section", { class: "card" },
    el("h3", { text: "Passkeys" }),
    el("p", { class: "small muted", style: "margin-top:4px", text: canAdd
      ? "Sign in with your fingerprint, face or device PIN. Add one on each phone and computer you use, so losing one doesn't matter."
      : "This browser doesn't support passkeys. Open this page in another one to add yours." }),
    has ? list : null,
    has && canAdd ? el("div", { class: "row", style: "margin-top:16px" }, el("button", { class: "tonal", onclick: add, text: "Add a passkey" })) : null,

    ready(security) ? null : el("div", { style: "margin-top:28px" },
      el("h3", { text: "Set up signing in" }),
      el("ol", { class: "steps" },
        step(1, has, "Add a passkey", "Add", add, canAdd),
        step(2, used, "Try it once", "Try it", tryIt, has && canAdd),
        step(3, codes, "Save recovery codes", "Get codes", makeCodes, has))),

    ready(security) ? el("div", { style: "margin-top:28px" },
      el("h3", { text: "Recovery codes" }),
      el("p", { class: "small muted", style: "margin:4px 0 16px", text: `${security.recoveryCodes} left. Each one signs you in once if you lose your passkeys.` }),
      el("button", { class: "tonal", onclick: makeCodes, text: "Make new codes" })) : null,

    el("p", { class: "small muted", style: "margin-top:28px" }, "If you ever lose every passkey and code, run ", el("code", { text: SCRIPT }), " on your server for a new one."));
}

function rename(p, reload) {
  const name = el("input", { value: p.name, maxlength: "40", required: true, id: "passkey-name" });
  return sheet("Rename passkey", (close) => [
    form(el("label", { class: "field", for: "passkey-name" }, "Name", name), "Save", async () => {
      await api("PATCH", `/passkeys/${encodeURIComponent(p.id)}`, { name: name.value }); close(); await reload();
    }), el("div", { class: "row end" }, el("button", { class: "text", text: "Cancel", onclick: () => close() }))]);
}

function showCodes(codes) {
  const all = codes.join("\n") + "\n";
  return sheet("Your recovery codes", (close) => el("div", {},
    el("p", { text: "Keep these somewhere other than this device, such as a password manager or on paper. They aren't shown again." }),
    el("ul", { class: "codes" }, codes.map((c) => el("li", { text: c }))),
    el("div", { class: "row" },
      el("button", { class: "tonal", text: "Copy", onclick: async () => { try { await navigator.clipboard.writeText(all); toast("Copied"); } catch { toast("Couldn't copy. Write them down instead."); } } }),
      el("button", { class: "tonal", text: "Download", onclick: () => {
        const url = URL.createObjectURL(new Blob([`MaterialBox recovery codes for ${location.host}\nEach one works once.\n\n${all}`], { type: "text/plain" }));
        const a = el("a", { href: url, download: "materialbox-recovery-codes.txt" });
        document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(url), 10_000);
      } }),
      el("span", { class: "grow" }),
      el("button", { class: "filled", text: "I've saved them", onclick: () => close() }))));
}
