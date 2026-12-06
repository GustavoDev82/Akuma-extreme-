// js/screens/monitor.js — Tela Monitor: FPS, CPU/RAM (em GB)/Temp com rótulo único de origem e sessão de jogo.
import { h, esc, toast } from "../dom.js";
import { t, formatMemoryGb, normalizeSource } from "../i18n.js";
import { call } from "../bridge.js";
import { icon } from "../icons.js";
import { sparklineChart } from "../components/chart.js";
import { getState, setState } from "../store.js";

export function renderMonitor(root, { onOpenSettings }) {
  const st = getState();
  const snap = st.telemetry || {};
  const fpsVal = snap.fps?.value || "Indisponível";
  const fpsNum = snap.fps?.numeric ?? null;
  const fpsSource = normalizeSource(snap.fps?.source || "Indisponível");
  const fpsPct = fpsNum ? Math.min(100, Math.round((fpsNum / 120) * 100)) : 0;
  const ringLen = 226.2;
  const ringOffset = ringLen - (ringLen * fpsPct) / 100;
  const ramGbText = formatMemoryGb(snap.ramUsedMb || 0, snap.ramTotalMb || 0);

  root.innerHTML = "";
  const screen = h(`<section class="screen"></section>`);

  const header = h(`
    <header class="header">
      <div class="brand">
        <img class="brand__avatar" src="img/logo.png" alt="Akuma">
        <div>
          <div class="brand__sub">${esc(t("monitor.sub"))}</div>
          <div class="brand__main">${esc(t("monitor.title"))}</div>
        </div>
      </div>
      <button type="button" class="icon-btn" id="btn-settings-m" aria-label="Configurações">${icon("settings")}</button>
    </header>
  `);
  header.querySelector("#btn-settings-m").addEventListener("click", onOpenSettings);
  screen.appendChild(header);

  // FPS Hero Card
  const fpsCard = h(`
    <div class="card card--hero card--stack">
      <div class="row">
        <div class="title">${esc(t("monitor.fps_title"))}</div>
        <span class="tag ${fpsNum ? "tag--ok" : ""}">${esc(fpsSource)}</span>
      </div>
      <div class="fps-hero">
        <svg class="fps-ring" viewBox="0 0 96 96" role="img" aria-label="FPS ${esc(fpsVal)}">
          <circle cx="48" cy="48" r="36" fill="none" stroke="var(--outline)" stroke-width="8"/>
          <circle cx="48" cy="48" r="36" fill="none" stroke="var(--accent-line)" stroke-width="8" stroke-linecap="round"
            stroke-dasharray="${ringLen}" stroke-dashoffset="${ringOffset}" transform="rotate(-90 48 48)"/>
          <text x="48" y="53" text-anchor="middle" fill="var(--text-hi)" font-size="16" font-weight="700">${esc(fpsNum ? Math.round(fpsNum) : "—")}</text>
        </svg>
        <div class="flex-1">
          <div class="num">${esc(fpsVal)}</div>
          <div class="muted">${esc(snap.fps?.reason || t("monitor.fps_desc"))}</div>
        </div>
      </div>
    </div>
  `);
  fpsCard.appendChild(sparklineChart(st.fpsHistory, 120, "Histórico de FPS"));
  screen.appendChild(fpsCard);

  // Mini telemetry cards (1 provenance tag each, RAM formatted in GB with comma)
  const grid = h(`<div class="mini-grid" style="margin-top:14px"></div>`);
  const cpuCard = h(`
    <div class="card">
      <div class="row"><span class="muted">${esc(t("monitor.cpu"))}</span><span class="tag">${esc(normalizeSource(snap.cpu?.source || "Indisponível"))}</span></div>
      <div class="num">${esc(snap.cpu?.value || "—")}</div>
      <div class="text-lo">${esc(snap.cpu?.reason || "")}</div>
    </div>
  `);
  cpuCard.appendChild(sparklineChart(st.cpuHistory, 100, "CPU"));

  const ramCard = h(`
    <div class="card">
      <div class="row"><span class="muted">${esc(t("monitor.ram"))}</span><span class="tag">${esc(normalizeSource(snap.ramSource || "Sistema"))}</span></div>
      <div class="num">${esc(snap.ramPercent != null ? `${snap.ramPercent}%` : "—")}</div>
      <div class="text-lo">${esc(ramGbText)}</div>
    </div>
  `);
  ramCard.appendChild(sparklineChart(st.ramHistory, 100, "RAM"));

  const tempCard = h(`
    <div class="card">
      <div class="row"><span class="muted">${esc(t("monitor.temp"))}</span><span class="tag">${esc(normalizeSource(snap.temp?.source || "Medido"))}</span></div>
      <div class="num">${esc(snap.temp?.value || "—")}</div>
      <div class="text-lo">${esc(t("monitor.thermal_prefix"))} ${esc(snap.thermal?.value || "—")}</div>
    </div>
  `);

  const batCard = h(`
    <div class="card">
      <div class="row"><span class="muted">${esc(t("monitor.battery"))}</span><span class="tag">${esc(normalizeSource(snap.batteryRemaining?.source || "Estimado"))}</span></div>
      <div class="num">${esc(snap.batteryPercent != null ? `${snap.batteryPercent}%` : "—")}</div>
      <div class="text-lo">${esc(t("monitor.remaining_prefix"))} ${esc(snap.batteryRemaining?.value || "—")}</div>
    </div>
  `);

  grid.appendChild(cpuCard);
  grid.appendChild(ramCard);
  grid.appendChild(tempCard);
  grid.appendChild(batCard);
  screen.appendChild(grid);

  // Own app budget card
  screen.appendChild(h(`
    <div class="card row" style="margin-top:14px">
      <div>
        <div class="title">${esc(t("monitor.budget"))}</div>
        <div class="muted">RAM do Akuma: ${esc(snap.appRamMb || "—")} MB · CPU acumulada: ${esc(snap.appCpuMs ?? "—")} ms</div>
      </div>
      <span class="tag tag--ok">Medido</span>
    </div>
  `));

  // Game session button
  const sessionActive = Boolean(st.sessionActive);
  const sessBtn = h(
    `<button type="button" class="btn ${sessionActive ? "btn--danger" : ""}" style="margin-top:16px">${esc(sessionActive ? t("monitor.stop_session") : t("monitor.start_session"))}</button>`
  );
  sessBtn.addEventListener("click", async () => {
    sessBtn.disabled = true;
    try {
      if (sessionActive) {
        const res = await call("session.stop");
        setState({ sessionActive: false });
        toast(res.data.verdict);
      } else {
        const pkg = getState().activeGamePkg;
        if (!pkg) { toast("Selecione um jogo na aba Jogos primeiro."); return; }
        await call("session.start", { pkg });
        setState({ sessionActive: true });
        toast(`Sessão iniciada para ${pkg}.`);
      }
      renderMonitor(root, { onOpenSettings });
    } catch (e) {
      toast(e?.error?.message || "Erro na sessão.");
    } finally {
      sessBtn.disabled = false;
    }
  });
  screen.appendChild(sessBtn);

  root.appendChild(screen);
}
