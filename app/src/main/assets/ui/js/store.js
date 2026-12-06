// js/store.js — Estado reativo mínimo para sincronizar telas sem frameworks externos.
const state = {
  route: "splash",
  appState: null,
  deviceInfo: null,
  telemetry: null,
  fpsHistory: [],
  cpuHistory: [],
  ramHistory: [],
  games: [],
  activeGamePkg: "",
  profiles: [],
  categories: [],
  activeProfileId: "equilibrado",
  activeCategory: "GPU",
  tweaks: [],
  shaderState: null,
  sessionActive: false,
  compatReport: null,
  auditEntries: [],
};

const listeners = new Set();

export function getState() {
  return state;
}

export function setState(patch) {
  Object.assign(state, patch);
  for (const fn of listeners) fn(state);
}

export function subscribe(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}
