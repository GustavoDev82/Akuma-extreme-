// js/components/gauge.js — Medidor semicircular de memória RAM com formato em GB.
import { h, esc } from "../dom.js";
import { formatMemoryGb } from "../i18n.js";

export function memoryGauge({ usedMb, totalMb, percent }) {
  const pct = Math.max(0, Math.min(100, Number(percent) || 0));
  const arcLen = 251.2; // semi-circle radius 80
  const offset = arcLen - (arcLen * pct) / 100;
  const memLabel = formatMemoryGb(usedMb, totalMb);

  return h(`
    <div class="gauge-wrap">
      <svg class="gauge-svg" viewBox="0 0 200 115" role="img" aria-label="Uso de memória ${pct}%">
        <path d="M20 100 A80 80 0 0 1 180 100" fill="none" stroke="var(--outline)" stroke-width="14" stroke-linecap="round"/>
        <path d="M20 100 A80 80 0 0 1 180 100" fill="none" stroke="var(--accent-line)" stroke-width="14" stroke-linecap="round"
          stroke-dasharray="${arcLen}" stroke-dashoffset="${offset}"/>
        <text x="100" y="74" text-anchor="middle" fill="var(--text-hi)" font-size="28" font-weight="700">${pct}%</text>
        <text x="100" y="98" text-anchor="middle" fill="var(--text-md)" font-size="12">${esc(memLabel)}</text>
      </svg>
    </div>
  `);
}
