// js/screens/games.js — Jogo ativo, seletor de perfil, 7 categorias, cartões de ajuste e fluxo de Shaders.
import { h, esc, toast } from "../dom.js";
import { t, normalizeSource } from "../i18n.js";
import { call } from "../bridge.js";
import { icon } from "../icons.js";
import { chipsBar } from "../components/chips.js";
import { tweakCard } from "../components/tweak-card.js";
import { openSheet } from "../components/sheet.js";
import { getState, setState } from "../store.js";

const DEFAULT_CATEGORIES = [
  { id: "GPU", label: "GPU", note: "Ajustes de modo de jogo, escala e interface. Efeito varia conforme fabricante." },
  { id: "CPU", label: "CPU", note: "Sem root não altera clocks/governor. Gerencia compilação ART, standby e energia." },
  { id: "TOQUE", label: "Toque", note: "Taxa de toque é do hardware; estes ajustes reduzem atraso percebido." },
  { id: "MOTOR", label: "Motor", note: "O jogo escolhe seu motor; ajustes afetam sistema/UI e drivers opcionais." },
  { id: "FPS_AUMENTAR", label: "FPS+", note: "Usa apenas modos/Hz suportados pelo display." },
  { id: "FPS_ESTABILIZAR", label: "FPS estável", note: "Mantém taxa constante, limita picos, DND e Wi-Fi baixa latência." },
  { id: "SHADERS", label: "Shaders", note: "Sem root não compila shaders do jogo; fluxo guiado prepara, aquece e mede." },
];

export async function loadGamesData(category) {
  const st = getState();
  const [gRes, pRes, cRes] = await Promise.all([
    call("games.list"),
    call("profile.list"),
    call("catalog.list", { category: category || st.activeCategory, pkg: st.activeGamePkg }),
  ]);
  setState({
    games: gRes.data.games || [],
    activeGamePkg: gRes.data.activePkg || st.activeGamePkg || (gRes.data.games?.[0]?.pkg ?? ""),
    profiles: pRes.data.profiles || [],
    activeProfileId: pRes.data.activeProfileId || st.activeProfileId,
    categories: cRes.data.categories && cRes.data.categories.length ? cRes.data.categories : DEFAULT_CATEGORIES,
    tweaks: cRes.data.tweaks || [],
  });
}

export function renderGames(root, { onOpenSettings, onDisplayConfirm }) {
  const st = getState();
  const categories = st.categories && st.categories.length ? st.categories : DEFAULT_CATEGORIES;
  root.innerHTML = "";
  const screen = h(`<section class="screen"></section>`);

  const header = h(`
    <header class="header">
      <div class="brand">
        <img class="brand__avatar" src="img/logo.png" alt="Akuma">
        <div>
          <div class="brand__sub">${esc(t("games.sub"))}</div>
          <div class="brand__main">${esc(t("games.title"))}</div>
        </div>
      </div>
      <button type="button" class="icon-btn" id="btn-settings-g" aria-label="Configurações">${icon("settings")}</button>
    </header>
  `);
  header.querySelector("#btn-settings-g").addEventListener("click", onOpenSettings);
  screen.appendChild(header);

  // Active game card
  const activeObj = (st.games || []).find((g) => g.pkg === st.activeGamePkg);
  const gameCard = h(`
    <div class="card card--hero row">
      <div class="icon-tile">${icon("games")}</div>
      <div class="flex-1">
        <div class="muted">${esc(t("games.active_game"))}</div>
        <div class="title">${esc(activeObj ? activeObj.label : (st.activeGamePkg || t("games.none")))}</div>
        <div class="text-lo">${esc(st.activeGamePkg || t("games.pick_hint"))}</div>
      </div>
      <button type="button" class="chip" id="btn-switch-game">${esc(t("games.change"))}</button>
    </div>
  `);
  gameCard.querySelector("#btn-switch-game").addEventListener("click", () => openGamePicker(root, { onOpenSettings, onDisplayConfirm }));
  screen.appendChild(gameCard);

  // Profiles bar
  screen.appendChild(h(`<div class="section">${esc(t("games.profiles"))}</div>`));
  const profItems = (st.profiles || []).map((p) => ({ id: p.id, label: p.title }));
  screen.appendChild(chipsBar(profItems, st.activeProfileId, async (profileId) => {
    setState({ activeProfileId: profileId });
    await call("app.setSettings", { mode: st.appState?.mode || "standard" }).catch(() => {});
    renderGames(root, { onOpenSettings, onDisplayConfirm });
  }));

  // Category bar
  screen.appendChild(h(`<div class="section">${esc(t("games.categories"))}</div>`));
  screen.appendChild(chipsBar(categories, st.activeCategory, async (catId) => {
    setState({ activeCategory: catId });
    const cRes = await call("catalog.list", { category: catId, pkg: getState().activeGamePkg });
    setState({ tweaks: cRes.data.tweaks || [] });
    if (catId === "SHADERS") {
      const sRes = await call("shaders.status", { pkg: getState().activeGamePkg });
      setState({ shaderState: sRes.data });
    }
    renderGames(root, { onOpenSettings, onDisplayConfirm });
  }));

  const catInfo = categories.find((c) => c.id === st.activeCategory) || categories[0];
  screen.appendChild(h(`<div class="cat-note">${esc(catInfo.note)}</div>`));

  // Special 5-step guided flow when SHADERS is active
  if (st.activeCategory === "SHADERS") {
    screen.appendChild(renderShaderStepper(root, { onOpenSettings, onDisplayConfirm }));
  }

  // Tweaks list
  const listEl = h(`<div class="list" style="margin-top:12px"></div>`);
  const tweaks = st.tweaks || [];
  if (tweaks.length === 0) {
    listEl.appendChild(h(`<div class="card empty-box"><div class="title">${esc(t("games.empty_title"))}</div><div class="muted">${esc(t("games.empty_desc"))}</div></div>`));
  } else {
    for (const tw of tweaks) {
      listEl.appendChild(tweakCard(tw, {
        onToggle: (item) => handleToggleTweak(item, root, { onOpenSettings, onDisplayConfirm }),
        onDetails: (item) => openTweakDetails(item, root, { onOpenSettings, onDisplayConfirm }),
      }));
    }
  }
  screen.appendChild(listEl);

  // Sticky apply profile button
  const sticky = h(`<div class="games-sticky-apply"></div>`);
  const applyBtn = h(`<button type="button" class="btn">${esc(t("games.apply_all"))}</button>`);
  applyBtn.addEventListener("click", async () => {
    const cur = getState();
    if (!cur.activeGamePkg) {
      toast("Selecione um jogo primeiro.");
      return;
    }
    applyBtn.disabled = true;
    try {
      const res = await call("profile.apply", { profileId: cur.activeProfileId, pkg: cur.activeGamePkg }, 25000);
      const countOk = (res.data.results || []).filter((r) => r.outcome === "applied").length;
      toast(`Perfil aplicado: ${countOk}/${(res.data.results || []).length} confirmados via read-back.`);
      await loadGamesData(cur.activeCategory);
      renderGames(root, { onOpenSettings, onDisplayConfirm });
    } catch (e) {
      toast(e?.error?.message || "Erro ao aplicar perfil.");
    } finally {
      applyBtn.disabled = false;
    }
  });
  sticky.appendChild(applyBtn);
  screen.appendChild(sticky);

  root.appendChild(screen);
}

function renderShaderStepper(root, callbacks) {
  const s = getState().shaderState || { step: 0, statusText: "Pronto para iniciar o aquecimento guiado." };
  const steps = [
    "1. Checar armazenamento livre (≥ 3 GB) e baseline de cache",
    "2. Checar bateria (≥ 30% ou carregando) e estado térmico",
    "3. Preparar código ART (speed-profile)",
    "4. Abrir jogo (~10 min em cenas variadas)",
    "5. Medir estabilidade p95 e crescimento do cache",
  ];
  const box = h(`<div class="card card--stack" style="margin-top:12px"></div>`);
  box.appendChild(h(`<div class="row"><div class="title">Aquecimento Guiado de Shaders</div><span class="tag">${esc(normalizeSource(s.source || "Sistema"))}</span></div>`));
  box.appendChild(h(`<div class="muted">${esc(s.statusText)}</div>`));
  const stepper = h(`<div class="stepper"></div>`);
  steps.forEach((label, idx) => {
    const num = idx + 1;
    const cls = s.step > num ? "step-item--done" : (s.step === num ? "step-item--active" : "");
    stepper.appendChild(h(`<div class="step-item ${cls}"><span class="step-badge">${num}</span><div class="muted">${esc(label)}</div></div>`));
  });
  box.appendChild(stepper);

  const btnRow = h(`<div class="row"></div>`);
  const startBtn = h(`<button type="button" class="btn">${s.step === 4 ? "Medir resultado" : "Iniciar aquecimento"}</button>`);
  startBtn.addEventListener("click", async () => {
    const pkg = getState().activeGamePkg;
    if (!pkg) { toast("Selecione um jogo primeiro."); return; }
    startBtn.disabled = true;
    try {
      const res = s.step === 4
        ? await call("shaders.measure", { pkg }, 15000)
        : await call("shaders.start", { pkg }, 25000);
      setState({ shaderState: res.data });
      renderGames(root, callbacks);
    } catch (e) {
      toast(e?.error?.message || "Falha no fluxo de shaders.");
    } finally {
      startBtn.disabled = false;
    }
  });
  btnRow.appendChild(startBtn);
  box.appendChild(btnRow);
  return box;
}

async function handleToggleTweak(item, root, callbacks) {
  const pkg = getState().activeGamePkg;
  if (item.scope === "game" && !pkg) {
    toast("Selecione um jogo antes de aplicar ajustes por pacote.");
    return;
  }
  const defaultParams = {};
  for (const [k, spec] of Object.entries(item.params || {})) {
    defaultParams[k] = spec.default || (spec.values ? spec.values[0] : "");
  }
  if (item.confirmMessage && item.state !== "applied") {
    openConfirmActionSheet(item, () => runApplyTweak(item, pkg, defaultParams, root, callbacks));
    return;
  }
  await runApplyTweak(item, pkg, defaultParams, root, callbacks);
}

function openConfirmActionSheet(item, onProceed) {
  const body = h(`
    <div class="card--stack">
      <div class="muted">${esc(item.confirmMessage)}</div>
      <button type="button" class="btn" id="btn-proceed-action">Continuar</button>
    </div>
  `);
  const close = openSheet({ title: item.title, bodyEl: body });
  body.querySelector("#btn-proceed-action").addEventListener("click", async () => {
    close();
    await onProceed();
  });
}

async function runApplyTweak(item, pkg, params, root, callbacks) {
  try {
    if (item.state === "applied") {
      const res = await call("tweak.revert", { id: item.id, pkg });
      toast(res.data.message);
    } else {
      const res = await call("tweak.apply", { id: item.id, pkg, params }, 25000);
      toast(res.data.message);
      if (res.data.pendingDisplayConfirm) {
        callbacks.onDisplayConfirm?.(item.id, pkg);
      }
    }
    await loadGamesData(getState().activeCategory);
    renderGames(root, callbacks);
  } catch (e) {
    toast(e?.error?.message || "Erro ao executar ajuste.");
  }
}

function openTweakDetails(item, root, callbacks) {
  const body = h(`<div class="card--stack"></div>`);
  body.appendChild(h(`<div class="muted">${esc(item.summary)}</div>`));
  if (item.detailNote) body.appendChild(h(`<div class="muted">${esc(item.detailNote)}</div>`));
  if (item.unsupportedReason) {
    body.appendChild(h(`<div class="tag tag--warn">Motivo: ${esc(item.unsupportedReason)}</div>`));
  }
  body.appendChild(h(`<div class="muted">Escopo: <strong>${esc(item.scope)}</strong> · Valor salvo: <strong>${esc(item.currentValue || "—")}</strong></div>`));

  const paramKeys = Object.keys(item.params || {});
  const selectedParams = {};
  for (const k of paramKeys) {
    const spec = item.params[k];
    selectedParams[k] = spec.default || (spec.values ? spec.values[0] : "");
    if (spec.values && spec.values.length) {
      const sel = h(`<select class="select-field" aria-label="${esc(k)}"></select>`);
      for (const v of spec.values) {
        sel.appendChild(h(`<option value="${esc(v)}" ${v === selectedParams[k] ? "selected" : ""}>${esc(k)}: ${esc(v)}</option>`));
      }
      sel.addEventListener("change", () => { selectedParams[k] = sel.value; });
      body.appendChild(sel);
    }
  }

  body.appendChild(h(`<div class="section">Reversão</div><div class="muted">${esc(item.revertInfo)}</div>`));
  body.appendChild(h(`<details class="card lab-card"><summary>Detalhes técnicos (somente leitura)</summary><div class="lab-body"><div class="code-box">${esc(item.argv)}</div></div></details>`));

  const applyWithParam = h(`<button type="button" class="btn">${item.state === "applied" ? "Reverter ajuste" : "Aplicar com parâmetro"}</button>`);
  applyWithParam.disabled = !item.supported;
  let closeSheet = () => {};
  applyWithParam.addEventListener("click", async () => {
    const pkg = getState().activeGamePkg;
    closeSheet();
    await runApplyTweak(item, pkg, selectedParams, root, callbacks);
  });
  body.appendChild(applyWithParam);
  closeSheet = openSheet({ title: item.title, bodyEl: body });
}

function openGamePicker(root, callbacks) {
  const st = getState();
  const body = h(`<div class="list"></div>`);
  if (!st.games || st.games.length === 0) {
    body.appendChild(h(`<div class="empty-box"><div class="title">Nenhum jogo detectado</div><div class="muted">Instale um jogo ou verifique os apps listados.</div></div>`));
  } else {
    for (const g of st.games) {
      const btn = h(`<button type="button" class="btn btn--ghost">${esc(g.label)} (${esc(g.pkg)})</button>`);
      btn.addEventListener("click", async () => {
        await call("games.setActive", { pkg: g.pkg });
        setState({ activeGamePkg: g.pkg });
        document.getElementById("sheet-root").innerHTML = "";
        await loadGamesData(getState().activeCategory);
        renderGames(root, callbacks);
      });
      body.appendChild(btn);
    }
  }
  openSheet({ title: "Selecionar jogo", bodyEl: body });
}
