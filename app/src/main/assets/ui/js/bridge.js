// js/bridge.js — Único ponto de contato com o Kotlin via WebMessageListener (`window.akumaNative`).
const pending = new Map();
const subs = new Map();
let seq = 0;
let attachedNative = null;

function ensureAttached() {
  const native = window.akumaNative;
  if (!native || native === attachedNative) return native;
  attachedNative = native;
  native.onmessage = (e) => {
    const m = JSON.parse(e.data);
    if (m.id && pending.has(m.id)) {
      const { res, rej } = pending.get(m.id);
      pending.delete(m.id);
      m.ok ? res(m) : rej(m);
    } else if (m.event) {
      (subs.get(m.event) || []).forEach((fn) => fn(m.data));
    }
  };
  return native;
}

export function call(type, payload = {}, timeoutMs = 8000) {
  return new Promise((res, rej) => {
    const native = ensureAttached();
    if (!native) return rej({ ok: false, error: { code: "NO_BRIDGE", message: "Bridge indisponível" } });
    const id = `${Date.now()}-${++seq}`;
    pending.set(id, { res, rej });
    native.postMessage(JSON.stringify({ v: 1, id, type, payload }));
    setTimeout(() => {
      if (pending.has(id)) {
        pending.delete(id);
        rej({ ok: false, error: { code: "TIMEOUT", message: "Tempo esgotado" } });
      }
    }, timeoutMs);
  });
}

export function on(event, fn) {
  ensureAttached();
  subs.set(event, [...(subs.get(event) || []), fn]);
  return () => subs.set(event, (subs.get(event) || []).filter((f) => f !== fn));
}
