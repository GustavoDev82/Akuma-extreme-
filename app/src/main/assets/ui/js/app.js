// js/app.js — Roteador, ciclo de vida, eventos da bridge, confirmação de display (15s) e configurações.
import { h, esc, toast } from "./dom.js";
import { call, on } from "./bridge.js";
import { loadLocale, t, getLang } from "./i18n.js";
import { icon } from "./icons.js";
import { getState, setState } from "./store.js";
import { openSheet } from "./components/sheet.js";
import { renderSplash } from "./screens/splash.js";
import { renderHome } from "./screens/home.js";
import { renderGames, loadGamesData } from "./screens/games.js";
import { renderMonitor } from "./screens/monitor.js";
import { renderLab } from "./screens/lab.js";

const view = document.getElementById("view");
const navEl = document.querySelector(".nav");

const NAV_ITEMS = [
  { id: "home", key: "nav.home", icon: "home" },
  { id: "games", key: "nav.games", icon: "games" },
  { id: "monitor", key: "nav.monitor", icon: "monitor" },
  { id: "lab", key: "nav.lab", icon: "lab" },
];

function renderNav() {
  const route = getState().route;
  if (route === "splash") {
    navEl.hidden = true;
    return;
  }
  navEl.hidden = false;
  navEl.innerHTML = "";
  for (const item of NAV_ITEMS) {
    const btn = h(
      `<button type="button" aria-current="${route === item.id ? "page" : "false"}">${icon(item.icon)}<span>${esc(t(item.key))}</span></button>`
    );
    btn.addEventListener("click", () => navigate(item.id));
    navEl.appendChild(btn);
  }
}

async function navigate(route) {
  setState({ route });
  renderNav();
  await call("metrics.setScreen", { screen: route }).catch(() => {});

  const callbacks = {
    onNavigate: navigate,
    onOpenSettings: openSettingsSheet,
    onJumpCategory: (catId) => setState({ activeCategory: catId }),
    onDisplayConfirm: openDisplayConfirmModal,
    onReloadCatalog: () => loadGamesData(getState().activeCategory),
  };

  if (route === "home") {
    renderHome(view, callbacks);
  } else if (route === "games") {
    await loadGamesData(getState().activeCategory);
    renderGames(view, callbacks);
  } else if (route === "monitor") {
    const snap = await call("metrics.snapshot").catch(() => null);
    if (snap?.data) setState({ telemetry: snap.data });
    renderMonitor(view, callbacks);
  } else if (route === "lab") {
    renderLab(view, callbacks);
  }
}

function openDisplayConfirmModal(tweakId, pkg) {
  let seconds = 15;
  const body = h(`
    <div class="card--stack">
      <div class="muted">Confirme se a imagem da tela está legível. Reversão automática em <strong id="disp-sec">15</strong>s.</div>
      <button type="button" class="btn" id="btn-confirm-disp">Manter alteração</button>
    </div>
  `);
  const close = openSheet({ title: "Confirmar ajuste de tela", bodyEl: body });
  const timer = setInterval(() => {
    seconds -= 1;
    const lbl = body.querySelector("#disp-sec");
    if (lbl) lbl.textContent = String(Math.max(0, seconds));
    if (seconds <= 0) {
      clearInterval(timer);
      close();
    }
  }, 1000);
  body.querySelector("#btn-confirm-disp").addEventListener("click", async () => {
    clearInterval(timer);
    await call("tweak.confirmDisplay", { id: tweakId, pkg });
    close();
    toast("Alteração de tela confirmada.");
  });
}

async function openSettingsSheet() {
  const st = getState();
  const licRes = await call("licenses.list").catch(() => ({ data: { licenses: [] } }));
  const crashRes = await call("crash.getLast").catch(() => ({ data: { report: "" } }));
  const body = h(`
    <div class="card--stack">
      <div class="row">
        <span class="title">Idioma</span>
        <button type="button" class="chip" id="btn-toggle-lang">${getLang() === "en" ? "English" : "Português (BR)"}</button>
      </div>
      <div class="muted">Privacidade (LGPD): todos os registros, logs e métricas ficam armazenados apenas localmente no dispositivo.</div>
      <div class="muted">Catálogo SHA-256: ${esc((st.appState?.catalogSha256 || "").slice(0, 16))}… (${st.appState?.catalogVerified ? "Verificado" : "—"})</div>
      ${crashRes.data.report ? `<details class="card lab-card"><summary>Último relatório de falha</summary><div class="lab-body"><div class="code-box">${esc(crashRes.data.report)}</div></div></details>` : ""}
      <details class="card lab-card">
        <summary>Licenças de código aberto</summary>
        <div class="lab-body">
          ${(licRes.data.licenses || []).map((l) => `<div class="muted"><strong>${esc(l.name)}</strong> — ${esc(l.license)}</div>`).join("")}
        </div>
      </details>
    </div>
  `);
  body.querySelector("#btn-toggle-lang").addEventListener("click", async () => {
    const next = getLang() === "en" ? "pt-BR" : "en";
    await call("app.setSettings", { language: next });
    await loadLocale(next);
    document.getElementById("sheet-root").innerHTML = "";
    navigate(getState().route);
  });
  openSheet({ title: "Configurações e Privacidade", bodyEl: body });
}

async function bootstrap() {
  const params = new URLSearchParams(window.location.search);
  if (params.get("mock") === "1") {
    const { installMockBridge } = await import("./mock.js");
    installMockBridge();
  }

  await loadLocale("pt-BR");
  renderSplash(view, { progress: 25 });

  on("telemetry.tick", (d) => {
    const st = getState();
    const cpuHist = d.cpuNum != null ? [...st.cpuHistory, d.cpuNum].slice(-24) : st.cpuHistory;
    const ramHist = d.ramPercent != null ? [...st.ramHistory, d.ramPercent].slice(-24) : st.ramHistory;
    const fpsHist = d.fpsNum != null ? [...st.fpsHistory, d.fpsNum].slice(-24) : st.fpsHistory;
    setState({
      cpuHistory: cpuHist,
      ramHistory: ramHist,
      fpsHistory: fpsHist,
      telemetry: {
        ramUsedMb: d.ramUsedMb,
        ramTotalMb: d.ramTotalMb,
        ramPercent: d.ramPercent,
        ramSource: d.ramSource,
        cpu: { value: d.cpuValue, numeric: d.cpuNum, source: d.cpuSource },
        temp: { value: d.tempValue, numeric: d.tempNum, source: d.tempSource },
        fps: { value: d.fpsValue, numeric: d.fpsNum, source: d.fpsSource },
        batteryPercent: d.batteryPercent,
        batteryRemaining: { value: d.batteryRemaining, source: d.batterySource },
        appRamMb: d.appRamMb,
        appCpuMs: d.appCpuMs,
        thermal: st.telemetry?.thermal,
      },
    });
    if (st.route === "home") renderHome(view, { onNavigate: navigate, onOpenSettings: openSettingsSheet, onJumpCategory: (c) => setState({ activeCategory: c }) });
    if (st.route === "monitor") renderMonitor(view, { onOpenSettings: openSettingsSheet });
  });

  on("shizuku.changed", (d) => {
    const cur = getState().appState || {};
    setState({ appState: { ...cur, shizukuStatus: d.status, shizukuBound: d.bound } });
    if (getState().route === "home") {
      renderHome(view, { onNavigate: navigate, onOpenSettings: openSettingsSheet, onJumpCategory: (c) => setState({ activeCategory: c }) });
    }
  });

  on("session.state", (d) => {
    setState({ sessionActive: Boolean(d.active) });
  });

  try {
    renderSplash(view, { progress: 60 });
    const appRes = await call("app.getState");
    await loadLocale(appRes.data.language || "pt-BR");
    const [snapRes, devRes] = await Promise.all([
      call("metrics.snapshot"),
      call("device.getInfo").catch(() => ({ data: { maxRefreshHz: 60 } })),
    ]);
    setState({
      appState: appRes.data,
      deviceInfo: devRes?.data || { maxRefreshHz: 60 },
      activeGamePkg: appRes.data.activeGamePkg || "",
      activeProfileId: appRes.data.activeProfileId || "equilibrado",
      sessionActive: Boolean(appRes.data.sessionActive),
      telemetry: snapRes.data,
    });
    renderSplash(view, { progress: 100 });
    setTimeout(() => navigate("home"), 180);
  } catch (e) {
    renderSplash(view, { progress: 100, message: t("splash.limited") });
  }
}

bootstrap();
