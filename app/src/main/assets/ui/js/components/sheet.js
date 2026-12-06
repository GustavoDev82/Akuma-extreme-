// js/components/sheet.js — Bottom sheet reutilizável para detalhes de ajustes, troca de jogo e configurações.
import { h, esc } from "../dom.js";

export function openSheet({ title, bodyEl, onClose }) {
  const root = document.getElementById("sheet-root");
  if (!root) return () => {};
  root.innerHTML = "";
  const backdrop = h(`
    <div class="sheet-backdrop" role="dialog" aria-modal="true" aria-label="${esc(title)}">
      <div class="sheet">
        <div class="sheet__handle"></div>
        <div class="row">
          <div class="title">${esc(title)}</div>
          <button type="button" class="icon-btn" aria-label="Fechar">✕</button>
        </div>
      </div>
    </div>
  `);
  const sheet = backdrop.querySelector(".sheet");
  sheet.appendChild(bodyEl);
  const close = () => {
    backdrop.remove();
    onClose?.();
  };
  backdrop.querySelector(".icon-btn").addEventListener("click", close);
  backdrop.addEventListener("click", (e) => {
    if (e.target === backdrop) close();
  });
  root.appendChild(backdrop);
  return close;
}
