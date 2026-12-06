// js/dom.js — Utilitários seguros de DOM: h() cria elementos a partir de HTML e esc() escapa texto dinâmico.
export function esc(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export function h(html) {
  const tpl = document.createElement("template");
  tpl.innerHTML = html.trim();
  return tpl.content.firstElementChild;
}

export function toast(message, durationMs = 3000) {
  const root = document.getElementById("toast-root");
  if (!root) return;
  const el = h(`<div class="toast" role="status">${esc(message)}</div>`);
  root.appendChild(el);
  setTimeout(() => el.remove(), durationMs);
}
