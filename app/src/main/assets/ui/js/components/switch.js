// js/components/switch.js — Switch acessível com alvo mínimo de 48dp.
import { h, esc } from "../dom.js";

export function switchControl({ checked, disabled = false, label, onChange }) {
  const btn = h(
    `<button type="button" class="switch" role="switch" aria-checked="${Boolean(checked)}" ${disabled ? "disabled" : ""} aria-label="${esc(label)}"></button>`
  );
  btn.addEventListener("click", () => onChange(!checked));
  return btn;
}
