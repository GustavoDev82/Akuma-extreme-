// js/screens/splash.js — Tela de abertura: sonda Shizuku, Android e fabricante antes de abrir o Início.
import { h, esc } from "../dom.js";
import { t } from "../i18n.js";

export function renderSplash(root, { progress = 35, message }) {
  root.innerHTML = "";
  const el = h(`
    <section class="splash">
      <img class="splash__logo" src="img/logo.png" alt="Logo Método da Akuma">
      <div>
        <div class="brand__sub">${esc(t("splash.sub"))}</div>
        <div class="splash__title">${esc(t("splash.title"))}</div>
      </div>
      <div class="bar splash__bar"><i id="splash-fill"></i></div>
      <div class="muted">${esc(message || t("splash.checking"))}</div>
    </section>
  `);
  el.querySelector("#splash-fill").style.width = `${progress}%`;
  root.appendChild(el);
}
