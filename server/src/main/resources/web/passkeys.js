// Passkeys in the browser, for the account page and /watch/. `post(path, body)` calls this server's
// API and returns its JSON. The checks that matter all happen on the server (Passkeys.kt).

const bytes = (text) => Uint8Array.from(atob(text.replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
const text = (buffer) => btoa(String.fromCharCode(...new Uint8Array(buffer))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const ids = (list = []) => list.map((c) => ({ ...c, id: bytes(c.id) }));

export const supported = () => !!(window.PublicKeyCredential && navigator.credentials);

/** The API sends and expects base64url where the browser works with bytes. */
function answer(credential) {
  const response = {};
  for (const name of ['clientDataJSON', 'attestationObject', 'authenticatorData', 'signature', 'userHandle']) {
    if (credential.response[name]) response[name] = text(credential.response[name]);
  }
  const transports = credential.response.getTransports?.();
  if (transports?.length) response.transports = transports;
  return { id: credential.id, rawId: text(credential.rawId), type: credential.type, response, clientExtensionResults: {} };
}

async function ask(start) {
  try {
    const o = start.publicKey;
    return answer(await navigator.credentials.get({ publicKey: { ...o, challenge: bytes(o.challenge), allowCredentials: ids(o.allowCredentials) } }));
  } catch (e) { throw explained(e); }
}

/** Signs in and returns the login (token and profiles). */
export async function signIn(post, deviceName) {
  const start = await post('/passkeys/login/start', {});
  return post('/passkeys/login/finish', { id: start.id, credential: await ask(start), deviceName });
}

/** Confirms it's the owner, for a browser that's already signed in. */
export async function confirm(post) {
  const start = await post('/passkeys/login/start', {});
  await post('/confirm/passkey', { id: start.id, credential: await ask(start) });
}

export async function add(post, name) {
  const start = await post('/passkeys/add/start', {});
  let credential;
  try {
    const o = start.publicKey;
    credential = answer(await navigator.credentials.create({
      publicKey: { ...o, challenge: bytes(o.challenge), user: { ...o.user, id: bytes(o.user.id) }, excludeCredentials: ids(o.excludeCredentials) },
    }));
  } catch (e) { throw explained(e); }
  await post('/passkeys/add/finish', { id: start.id, credential, name });
}

function explained(e) {
  const why = {
    NotAllowedError: 'Cancelled, or it took too long. Try again.',
    InvalidStateError: 'This device already has a passkey for MaterialBox.',
    SecurityError: "Passkeys only work on this server's own address.",
    NotSupportedError: "This device can't make a passkey.",
  }[e.name];
  return new Error(why || e.message || "The passkey didn't work");
}

/** A name for a new passkey; it can be changed later. */
export function thisDevice() {
  const ua = navigator.userAgent;
  if (/iPhone/.test(ua)) return 'iPhone';
  if (/iPad/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1)) return 'iPad';
  if (/Android/.test(ua)) return 'Android phone';
  if (/Windows/.test(ua)) return 'Windows PC';
  if (/Macintosh/.test(ua)) return 'Mac';
  return 'This computer';
}
