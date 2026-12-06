// js/i18n.js — Importação estática de módulos pt-BR e en, formatação de memória e rótulos de origem.
import ptBR from "../i18n/pt-BR.js";
import en from "../i18n/en.js";

const DICTS = {
  "pt-BR": ptBR,
  en,
};

let currentLang = "pt-BR";

const gbFormatter = new Intl.NumberFormat("pt-BR", {
  minimumFractionDigits: 1,
  maximumFractionDigits: 1,
});

export async function loadLocale(lang = "pt-BR") {
  currentLang = lang === "en" ? "en" : "pt-BR";
  document.documentElement.lang = currentLang;
}

export function t(key, fallback) {
  const val = DICTS[currentLang]?.[key] ?? ptBR[key] ?? en[key];
  if (typeof val === "string" && val.length > 0) return val;
  if (typeof fallback === "string" && fallback.length > 0 && fallback !== key) return fallback;
  return String(key).split(".").pop().replace(/_/g, " ");
}

export function getLang() {
  return currentLang;
}

export function formatMemoryGb(usedMb, totalMb) {
  const usedGb = (Number(usedMb) || 0) / 1024;
  const totalGb = (Number(totalMb) || 0) / 1024;
  return `${gbFormatter.format(usedGb)} de ${gbFormatter.format(totalGb)} GB`;
}

export function normalizeSource(raw) {
  const s = String(raw || "").trim();
  if (!s) return "Indisponível";
  if (s.includes("Medido")) return "Medido";
  if (s.includes("Sistema")) return "Sistema";
  if (s.includes("Estimado")) return "Estimado";
  if (s.includes("Indisponível")) return "Indisponível";
  return "Sistema";
}
