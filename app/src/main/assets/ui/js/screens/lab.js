// js/screens/lab.js — Tela Lab: controles avançados, diagnóstico nativo/fallback, compatibilidade e auditoria.
import { h, esc, toast } from "../dom.js";
import { t } from "../i18n.js";
import { call } from "../bridge.js";
import { icon } from "../icons.js";
import { switchControl } from "../components/switch.js";
import { getState, setState } from "../store.js";

export function renderLab(root, { onOpenSettings, onReloadCatalog }) {
  const st = getState();
  const appState = st.appState || {};
  const isExperimental = appState.mode === "experimental";
  const isAdvanced = appState.mode === "advanced" || isExperimental;

  root.innerHTML = "";
  const screen = h(`<section class="screen"></section>`);

  const header = h(`
    <header class="header">
      <div class="brand">
        <img class="brand__avatar" src="img/logo.png" alt="Akuma">
        <div>
          <div class="brand__sub">${esc(t("lab.sub"))}</div>
          <div class="brand__main">${esc(t("lab.title"))}</div>
        </div>
      </div>
      <button type="button" class="icon-btn" id="btn-settings-l" aria-label="Configurações">${icon("settings")}</button>
    </header>
  `);
  header.querySelector("#btn-settings-l").addEventListener("click", onOpenSettings);
  screen.appendChild(header);

  const stack = h(`<div class="list"></div>`);

  // Mode & ADPF switches card
  const modeCard = h(`<div class="card card--stack"></div>`);
  const advRow = h(`<div class="row"><div class="flex-1"><div class="title">${esc(t("lab.adv_title"))}</div><div class="muted">${esc(t("lab.adv_desc"))}</div></div></div>`);
  advRow.appendChild(switchControl({
    checked: isAdvanced,
    label: t("lab.adv_title"),
    onChange: async (next) => {
      const nextMode = next ? "advanced" : "standard";
      await call("app.setSettings", { mode: nextMode });
      setState({ appState: { ...appState, mode: nextMode } });
      renderLab(root, { onOpenSettings, onReloadCatalog });
    },
  }));
  modeCard.appendChild(advRow);

  const expRow = h(`<div class="row"><div class="flex-1"><div class="title">${esc(t("lab.exp_title"))}</div><div class="muted">${esc(t("lab.exp_desc"))}</div></div></div>`);
  expRow.appendChild(switchControl({
    checked: isExperimental,
    label: t("lab.exp_title"),
    onChange: async (next) => {
      const nextMode = next ? "experimental" : "advanced";
      await call("app.setSettings", { mode: nextMode });
      setState({ appState: { ...appState, mode: nextMode } });
      await onReloadCatalog?.();
      renderLab(root, { onOpenSettings, onReloadCatalog });
    },
  }));
  modeCard.appendChild(expRow);

  const adpfRow = h(`<div class="row"><div class="flex-1"><div class="title">${esc(t("lab.adpf_title"))}</div><div class="muted">${esc(t("lab.adpf_desc"))}</div></div></div>`);
  adpfRow.appendChild(switchControl({
    checked: appState.adpfHintsEnabled !== false,
    label: t("lab.adpf_title"),
    onChange: async (next) => {
      await call("app.setSettings", { adpfHintsEnabled: next });
      setState({ appState: { ...appState, adpfHintsEnabled: next } });
      renderLab(root, { onOpenSettings, onReloadCatalog });
    },
  }));
  modeCard.appendChild(adpfRow);
  stack.appendChild(modeCard);

  // Collapsible blocks (all using .card)
  stack.appendChild(collapsible("Rede (Network Guard)", `
    <div class="muted">O modo de baixa latência Wi-Fi (cmd wifi force-low-latency-mode) está disponível na aba Jogos → FPS estável. Melhora jitter de rede, não FPS local.</div>
  `));
  stack.appendChild(collapsible("Bateria & Térmico", `
    <div class="muted">Estado térmico: ${esc(st.telemetry?.thermal?.value || "Indisponível")}. Desligar economia e bateria adaptativa está em Jogos → CPU / FPS estável.</div>
  `));
  stack.appendChild(collapsible("Espaço de Jogo (BETA)", `
    <div class="muted">Detecção de jogo em primeiro plano usa UsageStats (permissão opcional). Status atual: ${appState.usageStatsGranted ? "Concedida" : "Não concedida"}.</div>
    <button type="button" class="btn btn--ghost" id="btn-usage-perm">Configurar Acesso de Uso</button>
  `, (el) => {
    el.querySelector("#btn-usage-perm").addEventListener("click", () => call("permissions.requestUsageStats"));
  }));

  stack.appendChild(collapsible("Diagnóstico do Motor", `
    <div class="muted" id="diag-out">Executa benchmark real e verifica leitura de /proc/meminfo e /proc/stat.</div>
    <button type="button" class="btn btn--ghost" id="btn-run-diag">Executar diagnóstico</button>
  `, (el) => {
    el.querySelector("#btn-run-diag").addEventListener("click", async () => {
      const res = await call("diagnostics.run");
      const d = res.data;
      el.querySelector("#diag-out").textContent =
        `Backend: ${d.activeBackend} | Kotlin: ${(d.kotlinDurationNs / 1e6).toFixed(2)} ms` +
        (d.nativeDurationNs > 0 ? ` | JNI: ${(d.nativeDurationNs / 1e6).toFixed(2)} ms` : "") +
        (d.reason ? ` — ${d.reason}` : "");
    });
  }));

  const compatDetails = collapsible(t("lab.compat"), `
    <div class="muted" id="compat-summary">Executa o probe de todos os ajustes no aparelho atual.</div>
    <button type="button" class="btn btn--ghost" id="btn-compat">Gerar relatório</button>
    <div id="compat-list" class="list"></div>
  `, (el) => {
    el.querySelector("#btn-compat").addEventListener("click", async () => {
      const res = await call("report.compat", {}, 20000);
      const r = res.data;
      el.querySelector("#compat-summary").textContent = `${r.device} · Android ${r.androidRelease} (SDK ${r.sdkInt}) — ${r.supportedCount}/${r.total} suportados`;
      const list = el.querySelector("#compat-list");
      list.innerHTML = "";
      for (const it of r.items) {
        list.appendChild(h(`<div class="audit-row"><div class="row"><strong>${esc(it.id)}</strong><span class="tag ${it.supported ? "tag--ok" : ""}">${it.supported ? "Suportado" : "Não suportado"}</span></div><div class="muted">${esc(it.reason || "OK")}</div></div>`));
      }
    });
  });
  stack.appendChild(compatDetails);

  const auditDetails = collapsible(t("lab.audit"), `
    <button type="button" class="btn btn--ghost" id="btn-load-audit">Atualizar registro</button>
    <div id="audit-list" class="list"></div>
  `, (el) => {
    el.querySelector("#btn-load-audit").addEventListener("click", async () => {
      const res = await call("audit.list");
      const list = el.querySelector("#audit-list");
      list.innerHTML = "";
      const entries = res.data.entries || [];
      if (entries.length === 0) {
        list.appendChild(h(`<div class="muted">Nenhuma alteração registrada ainda.</div>`));
      } else {
        for (const e of entries) {
          list.appendChild(h(`<div class="audit-row"><div class="row"><strong>${esc(e.tweakId)}</strong><span class="tag">${esc(e.outcome)}</span></div><div class="muted">${esc(e.action)}: "${esc(e.before)}" → "${esc(e.after)}"</div><div class="text-lo">${esc(e.detail)}</div></div>`));
        }
      }
    });
  });
  stack.appendChild(auditDetails);

  const restoreBtn = h(`<button type="button" class="btn btn--danger">${esc(t("lab.restore"))}</button>`);
  restoreBtn.addEventListener("click", async () => {
    const res = await call("profile.revert");
    toast(`Revertidos ${res.data.revertedCount ?? 0} ajustes salvos.`);
    await onReloadCatalog?.();
  });
  stack.appendChild(restoreBtn);

  screen.appendChild(stack);
  root.appendChild(screen);
}

function collapsible(title, innerHtml, onMount) {
  const el = h(`
    <details class="card lab-card">
      <summary><span>${esc(title)}</span><span class="muted">▾</span></summary>
      <div class="lab-body">${innerHtml}</div>
    </details>
  `);
  onMount?.(el);
  return el;
}
