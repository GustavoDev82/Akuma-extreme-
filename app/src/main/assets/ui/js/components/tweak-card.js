// js/components/tweak-card.js — Cartão de ajuste verificável com risco, estado, parâmetro e detalhes técnicos.
import { h, esc } from "../dom.js";
import { icon } from "../icons.js";

const RISK = { low: "Baixo", med: "Médio", high: "Alto" };
const STATE = {
  applied: ["Aplicado", "tag--ok"],
  unsupported: ["Não suportado", ""],
  needs_shizuku: ["Requer Shizuku", "tag--warn"],
  idle: ["Desligado", ""],
};

export function tweakCard(t, { onToggle, onDetails }) {
  const [label, cls] = STATE[t.state] ?? STATE.idle;
  const confTag = t.validated ? "Validado" : `Confiança ${t.confidence}`;
  const el = h(`
    <div class="card row" role="group" aria-label="${esc(t.title)}">
      <div class="icon-tile">${icon(t.icon)}</div>
      <div class="flex-1">
        <div class="title">${esc(t.title)}</div>
        <div class="muted">${esc(t.summary)}</div>
        <div class="tweak-tags">
          <span class="tag ${cls}">${esc(label)}</span>
          <span class="tag">Risco ${esc(RISK[t.risk] || t.risk)}</span>
          <span class="tag">${esc(confTag)}</span>
        </div>
      </div>
      <div class="tweak-actions">
        <button type="button" class="icon-btn" aria-label="Detalhes de ${esc(t.title)}">${icon("info")}</button>
        <button type="button" class="switch" role="switch" aria-checked="${t.state === "applied"}" ${t.supported ? "" : "disabled"} aria-label="${esc(t.title)}"></button>
      </div>
    </div>
  `);
  el.querySelector(".switch").addEventListener("click", () => onToggle(t));
  el.querySelector(".icon-btn").addEventListener("click", () => onDetails(t));
  el.addEventListener("contextmenu", (e) => {
    e.preventDefault();
    onDetails(t);
  });
  return el;
}
