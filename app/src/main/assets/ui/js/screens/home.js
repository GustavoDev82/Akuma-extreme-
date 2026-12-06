// js/screens/home.js — Tela Início: medidor semicircular de memória, atalhos 2x2 (.card) e cartão Shizuku.
import { h, esc, toast } from "../dom.js";
import { t, normalizeSource } from "../i18n.js";
import { call } from "../bridge.js";
import { icon } from "../icons.js";
import { memoryGauge } from "../components/gauge.js";
import { getState, setState } from "../store.js";

const SHIZUKU_KEYS = {
  not_installed: ["home.shizuku.not_installed.title", "home.shizuku.not_installed.desc", false],
  not_started: ["home.shizuku.not_started.title", "home.shizuku.not_started.desc", false],
  permission_pending: ["home.shizuku.permission_pending.title", "home.shizuku.permission_pending.desc", true],
  incompatible_version: ["home.shizuku.incompatible.title", "home.shizuku.incompatible.desc", false],
  granted: ["home.shizuku.granted.title", "home.shizuku.granted.desc", false],
};

export function renderHome(root, { onNavigate, onOpenSettings, onJumpCategory }) {
  const st = getState();
  const snap = st.telemetry;
  const appState = st.appState || {};
  const shizStatus = appState.shizukuStatus || "not_started";
  const [titleKey, descKey, canRequest] = SHIZUKU_KEYS[shizStatus] || SHIZUKU_KEYS.not_started;
  const maxHz = st.deviceInfo?.maxRefreshHz || 60;

  root.innerHTML = "";
  const screen = h(`<section class="screen"></section>`);

  const header = h(`
    <header class="header">
      <div class="brand">
        <img class="brand__avatar" src="img/logo.png" alt="Akuma">
        <div>
          <div class="brand__sub">MÉTODO DA</div>
          <div class="brand__main">AKUMA</div>
        </div>
      </div>
      <button type="button" class="icon-btn" id="btn-settings" aria-label="Configurações">${icon("settings")}</button>
    </header>
  `);
  header.querySelector("#btn-settings").addEventListener("click", onOpenSettings);
  screen.appendChild(header);

  // Memory hero card (single provenance tag in header)
  const memCard = h(`<div class="card card--hero card--stack"></div>`);
  const memSource = normalizeSource(snap?.ramSource || "Sistema");
  memCard.appendChild(h(`<div class="row"><span class="title">${esc(t("home.memory"))}</span><span class="tag">${esc(memSource)}</span></div>`));
  if (snap) {
    memCard.appendChild(memoryGauge({
      usedMb: snap.ramUsedMb,
      totalMb: snap.ramTotalMb,
      percent: snap.ramPercent,
    }));
  } else {
    memCard.appendChild(h(`<div class="muted">${esc(t("home.memory_reading"))}</div>`));
  }
  const optBtn = h(`<button type="button" class="btn" id="btn-opt-mem">${esc(t("home.optimize_mem"))}</button>`);
  optBtn.addEventListener("click", async () => {
    optBtn.disabled = true;
    try {
      const res = await call("memory.optimize");
      const fresh = await call("metrics.snapshot");
      setState({ telemetry: fresh.data });
      toast(`Sinalizados ${res.data.processesSignaled ?? 0} apps em cache. ${res.data.honestNote}`);
      renderHome(root, { onNavigate, onOpenSettings, onJumpCategory });
    } catch (e) {
      toast(e?.error?.message || "Não foi possível otimizar memória.");
    } finally {
      optBtn.disabled = false;
    }
  });
  memCard.appendChild(optBtn);
  memCard.appendChild(h(`<div class="muted">${esc(t("home.optimize_warn"))}</div>`));
  screen.appendChild(memCard);

  // 2x2 Shortcuts (each item uses .card, .icon-tile, title and 1-line subtitle)
  screen.appendChild(h(`<div class="section">${esc(t("home.shortcuts"))}</div>`));
  const grid = h(`<div class="grid-2x2"></div>`);
  const shortcuts = [
    { id: "FPS_AUMENTAR", icon: "fps", title: t("home.shortcut.refresh"), sub: `${maxHz} ${t("home.shortcut.refresh_sub")}` },
    { id: "CPU", icon: "cpu", title: t("home.shortcut.art"), sub: t("home.shortcut.art_sub") },
    { id: "GPU", icon: "gpu", title: t("home.shortcut.gamemode"), sub: t("home.shortcut.gamemode_sub") },
    { id: "FPS_ESTABILIZAR", icon: "wifi", title: t("home.shortcut.network"), sub: t("home.shortcut.network_sub") },
  ];
  for (const s of shortcuts) {
    const btn = h(`
      <button type="button" class="card shortcut">
        <div class="icon-tile">${icon(s.icon)}</div>
        <div class="shortcut__text">
          <div class="title">${esc(s.title)}</div>
          <div class="muted shortcut__sub">${esc(s.sub)}</div>
        </div>
      </button>
    `);
    btn.addEventListener("click", () => {
      onJumpCategory(s.id);
      onNavigate("games");
    });
    grid.appendChild(btn);
  }
  screen.appendChild(grid);

  // Shizuku status card (.card + "Não conectado" tag--warn when not granted)
  const isOk = shizStatus === "granted";
  const shizCard = h(`
    <div class="card card--stack home-shizuku">
      <div class="row">
        <div class="title">${esc(t(titleKey))}</div>
        <span class="tag ${isOk ? "tag--ok" : "tag--warn"}">${esc(isOk ? t("home.shizuku_tag_ok") : t("home.shizuku_tag_off"))}</span>
      </div>
      <div class="muted">${esc(t(descKey))}</div>
    </div>
  `);
  if (!isOk) {
    const actionBtn = h(
      `<button type="button" class="btn btn--ghost">${esc(canRequest ? t("home.shizuku_btn") : t("home.shizuku_retry"))}</button>`
    );
    actionBtn.addEventListener("click", async () => {
      try {
        if (canRequest) await call("shizuku.requestPermission");
        const stRes = await call("app.getState");
        setState({ appState: stRes.data });
        renderHome(root, { onNavigate, onOpenSettings, onJumpCategory });
      } catch {
        toast("Não foi possível consultar o Shizuku.");
      }
    });
    shizCard.appendChild(actionBtn);
  }
  screen.appendChild(shizCard);

  root.appendChild(screen);
}
