// js/components/chips.js — Faixa rolável de chips acessíveis para categorias e perfis.
import { h, esc } from "../dom.js";

export function chipsBar(items, activeId, onSelect) {
  const row = h(`<div class="chips-row" role="tablist"></div>`);
  for (const item of items) {
    const btn = h(
      `<button type="button" class="chip" aria-pressed="${item.id === activeId}">${esc(item.label)}</button>`
    );
    btn.addEventListener("click", () => onSelect(item.id));
    row.appendChild(btn);
  }
  return row;
}
