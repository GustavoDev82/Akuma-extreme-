// js/components/chart.js — Sparkline SVG leve para histórico de FPS, CPU e RAM.
import { h, esc } from "../dom.js";

export function sparklineChart(values, maxVal = 100, label = "Histórico") {
  const pts = (values && values.length ? values : [0, 0]).slice(-24);
  const w = 240;
  const ht = 42;
  const max = Math.max(maxVal, ...pts, 1);
  const step = pts.length > 1 ? w / (pts.length - 1) : w;
  const coords = pts.map((v, i) => {
    const x = (i * step).toFixed(1);
    const y = (ht - 4 - ((Math.max(0, v) / max) * (ht - 8))).toFixed(1);
    return `${x},${y}`;
  }).join(" ");

  return h(`
    <svg class="sparkline" viewBox="0 0 ${w} ${ht}" preserveAspectRatio="none" role="img" aria-label="${esc(label)}">
      <polyline fill="none" stroke="var(--accent-line)" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" points="${coords}"/>
    </svg>
  `);
}
