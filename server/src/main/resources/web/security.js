// How you sign in: the sign-in page's choices, passkeys, recovery codes and turning the password off.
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

const passwordField = (id = "pw") => el("input", { type: "password", autocomplete: "current-password", required: true, id });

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
    if (way !== "password" && ways.password) others.push(["password", "Use the password"]);
    if (way !== "recovery" && ways.passkeys) others.push(["recovery", "Use a recovery code"]);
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
    password: () => {
      const pw = passwordField();
      return [form(el("label", { class: "field", for: "pw" }, "Account password", pw), "Sign in", async () => {
        try { await done(await post("/login", { password: pw.value, deviceName: BROWSER, web: true })); }
        catch (e) { throw e.message === "Wrong password" ? new Error("That password isn't right.") : e; }
      }), err, ways.passkeys ? null : el("p", { class: "small muted", text: "The password is going away. After signing in, set up a passkey instead." })].filter(Boolean);
    },
    recovery: () => {
      const code = el("input", { id: "recovery", autocomplete: "off", autocapitalize: "characters", spellcheck: "false", required: true, placeholder: "ABCD-EFGH-JKMN-PQRS" });
      return [form(el("label", { class: "field", for: "recovery" }, "Recovery code", code), "Sign in", async () => done(await post("/recovery", { code: code.value, deviceName: BROWSER }))),
        el("p", { class: "small muted", text: "Each code works once. Add a new passkey after signing in." })];
    },
  };
  const first = ways.passkeys && passkeys.supported() ? "passkey" : ways.password ? "password" : "recovery";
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
    const pw = passwordField("confirm-pw");
    const usePassword = ways.password && form(el("label", { class: "field", for: "confirm-pw" }, "Account password", pw), "Confirm", async () => { await post("/confirm", { password: pw.value }); close(true); });
    return el("div", { class: "stack" },
      usePasskey || usePassword ? el("p", { text: "This changes who can get into your account, or what leaves it." })
        : el("p", { text: "This browser can't use passkeys. Do this in another browser, or sign in here with a recovery code." }),
      usePasskey && el("div", { class: "row" }, usePasskey), err, usePassword,
      el("div", { class: "row end" }, el("button", { class: "text", onclick: () => close(false), text: "Cancel" })));
  });
}

// ---------- the account page ----------

/** At the top of the page until there's a passkey and the password is off. */
export function switchNotice(security) {
  if (!security?.password) return null;
  const started = security.passkeys.length > 0;
  return el("section", { class: "card notice" },
    el("div", {},
      el("h3", { text: started ? "Finish switching to passkeys" : "Switch to a passkey" }),
      el("p", { text: started ? "The password still works. Turn it off once you've followed the steps below." : "Sign in with your fingerprint, face or device PIN. The password will be removed in a future update." })),
    el("button", { class: "filled", text: started ? "See the steps" : "Set it up", onclick: () => document.getElementById("security").scrollIntoView({ behavior: "smooth" }) }));
}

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
  const turnOff = run(async () => {
    if (!await confirmDialog("Turn off the password?", "You'll sign in with a passkey or a recovery code. TVs, phones and PCs sign in with a code you approve. Devices that are signed in now stay signed in.", "Turn off")) return;
    if (await owner(() => post("/password/off", {}).then(() => true))) { await reload(); toast("The password is off"); }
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

    security.password ? el("div", { style: "margin-top:28px" },
      el("h3", { text: "Switch from the password" }),
      el("p", { class: "small muted", style: "margin-top:4px", text: "The password will be removed in a future update. These steps make sure you can always get back in." }),
      el("ol", { class: "steps" },
        step(1, has, "Add a passkey", "Add", add, canAdd),
        step(2, used, "Try it once", "Try it", tryIt, has && canAdd),
        step(3, codes, "Save recovery codes", "Get codes", makeCodes, has),
        step(4, false, "Turn off the password", "Turn off", turnOff, has && used && codes)),
      changePassword(reload)) : null,

    codes || (has && !security.password) ? el("div", { style: "margin-top:28px" },
      el("h3", { text: "Recovery codes" }),
      el("p", { class: "small muted", style: "margin:4px 0 16px", text: codes
        ? `${security.recoveryCodes} left. Each one signs you in once if you lose your passkeys.`
        : "For signing in if you lose your passkeys. You don't have any yet." }),
      el("button", { class: "tonal", onclick: makeCodes, text: codes ? "Make new codes" : "Get codes" })) : null,

    security.password ? null : el("p", { class: "small muted", style: "margin-top:28px", text: "The password is off. If you ever lose every passkey and code, server/password-on.sh on your server turns it back on." }));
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

function changePassword(reload) {
  const cur = passwordField("pw-cur");
  const nw = el("input", { type: "password", autocomplete: "new-password", id: "pw-new", minlength: "12", required: true });
  const again = el("input", { type: "password", autocomplete: "new-password", id: "pw-again", required: true });
  const others = el("input", { type: "checkbox", id: "pw-others", checked: true });
  const fields = el("div", { class: "stack" },
    el("label", { class: "field", for: "pw-cur" }, "Current password", cur),
    el("label", { class: "field", for: "pw-new" }, "New password (12+ characters)", nw),
    el("label", { class: "field", for: "pw-again" }, "New password again", again),
    el("label", { class: "check", for: "pw-others" }, others, "Sign out every other device"));
  return el("details", {}, el("summary", { text: "Change the password instead" }), form(fields, "Change password", async () => {
    if (nw.value !== again.value) throw new Error("The new passwords don't match.");
    await post("/password", { current: cur.value, new: nw.value, signOutOthers: others.checked });
    toast(others.checked ? "Password changed. Other devices were signed out." : "Password changed");
    await reload();
  }));
}
