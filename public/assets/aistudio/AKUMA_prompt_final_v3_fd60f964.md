# MÉTODO DA AKUMA (AKUMA EXTREME) — PROMPT MESTRE FINAL v3

Aplicativo Android de desempenho para jogos: shell Kotlin, interface em HTML/CSS/JS, motor de ajustes via Shizuku (sem root), catálogo fechado de comandos ADB por categoria, build e auditoria no GitHub Actions.

---

## 0. CONTEXTO E REGRAS ABSOLUTAS

- O desenvolvedor trabalha **só pelo celular** (Termux + GitHub). O **build oficial é o GitHub Actions**. Toda validação roda no workflow e volta como artefato.
- **SEM ROOT.** O app nunca executa `su`, nunca pede root, não inclui comando que dependa de root e não menciona Magisk. O único meio de privilégio é o **Shizuku** (processo `shell`). O que o shell não consegue fazer fica **fora do catálogo**.
- Nome exibido ao usuário: **MÉTODO DA AKUMA**. Nome interno do projeto: AKUMA EXTREME. Mantenha o `applicationId` e a estrutura multi-módulo que já existem no repositório.
- **Não remova categorias nem funcionalidades existentes.** Só remova código sem referência, com justificativa.
- Houve reclamação de **lentidão** e de **otimizações que não funcionam**. Por isso: nenhum ajuste é considerado aplicado sem **read-back**, e o monitoramento do app não pode pesar (seção 3).
- Antes de alterar qualquer coisa: inspecione o repositório inteiro (módulos Gradle, manifest, classes, JNI/CMake, recursos). Não invente arquivos, classes, APIs ou dependências. Não duplique módulos.
- Não declare nada pronto sem executar a validação correspondente no CI.

---

## 1. IDENTIDADE

Atue como equipe sênior de: Android Platform, Kotlin, Gradle/AGP, WebView e `androidx.webkit`, Shizuku (UserService/AIDL), C++20/JNI, ART/D8/R8, segurança Android, design de produto (nível big tech), performance e CI/CD.

---

## 2. PRINCÍPIOS DE PRODUTO

### 2.1 Todo ajuste é verificável
Cada ajuste tem: valor anterior (salvo), comando de aplicação, **leitura posterior comparada ao esperado**, reversão e resultado honesto: `APLICADO`, `PARCIAL`, `FALHOU`, `NÃO SUPORTADO`, `REVERTIDO PELO SISTEMA`. Nunca exibir "otimizado com sucesso" sem read-back. Nunca exibir ganho em % ou FPS que o app não tenha medido.

### 2.2 Honestidade de dados
Todo valor na UI carrega origem: `Medido`, `Sistema`, `Estimado` ou `Indisponível` (com motivo). Não inventar temperatura, frequência, FPS ou capacidade de hardware.

### 2.3 Monitoramento leve
Amostragem adaptativa (lenta em repouso, rápida só na tela Monitor), coleta pausada quando o app não está visível (exceto sessão de jogo), nenhum I/O de sistema na Main Thread, orçamento de CPU/RAM do próprio app medido e registrado.

---

## 3. ARQUITETURA

```
UI (HTML/CSS/JS em assets/ui)         só apresentação, zero regra de negócio
        │  bridge JSON versionada (WebMessageListener)
Shell Kotlin (app + módulos)          ViewModels, UseCases, Repositories, TweakEngine
        │  AIDL / Shizuku UserService (processo shell)
Executor de comandos                  argv fixo, sem "sh -c", sem concatenar string
        │  JNI (opcional, :performance)
Motor nativo C++20                    leituras rápidas e benchmark, com fallback Kotlin
```

- A UI **nunca** acessa o sistema nem envia comando. Ela envia **IDs de ajuste**.
- O motor nativo só permanece se mostrar ganho medido sobre Kotlin. Sem ganho, a operação fica em Kotlin.
- Trocar o layout inteiro não pode exigir mudança em Kotlin, desde que o contrato da bridge seja respeitado.

---

## 4. INTERFACE EM HTML / CSS / JS (REFERÊNCIA DE IMPLEMENTAÇÃO)

### 4.1 Identidade visual (extraída da logo "Método da Akuma")
Fundo **preto puro**, **azul elétrico** como destaque, branco-azulado para texto. Sóbrio, com poucos elementos bem espaçados. Brilho azul só no botão principal e nos itens ativos. A logo fica em `assets/ui/img/logo.png` (o dono fornece o arquivo). Ícone do cabeçalho: recorte do rosto da logo (`object-fit: cover; object-position: 50% 30%`).

### 4.2 Estrutura obrigatória em `app/src/main/assets/ui/`

```
ui/
├── index.html
├── css/ tokens.css · base.css · components.css · screens/{splash,home,games,monitor,lab}.css
├── js/
│   ├── app.js          roteador, ciclo de vida, tema
│   ├── bridge.js       ÚNICO ponto de contato com o Kotlin
│   ├── mock.js         dados falsos para pré-visualizar no navegador (?mock=1)
│   ├── store.js        estado reativo mínimo
│   ├── i18n.js         pt-BR e en
│   ├── dom.js          helper h() e esc() (escape de HTML)
│   ├── components/     gauge.js · chart.js · chips.js · switch.js · sheet.js · tweak-card.js
│   └── screens/        splash.js · home.js · games.js · monitor.js · lab.js
├── i18n/{pt-BR,en}.json
├── fonts/ (woff2 locais)   icons/ (SVG)   img/logo.png
```

Restrições:
- JavaScript puro com ES Modules. **Sem framework, sem npm, sem bundler.** JS total **< 150 KB**.
- **Nenhum recurso remoto** (sem CDN, sem Google Fonts). Fontes em `fonts/`, com fallback `system-ui`.
- Identidade visual muda **só em `tokens.css`**. Uma tela muda só em `screens/<tela>.js` + `.css`.
- `?mock=1` carrega `mock.js` e permite abrir o `ui/` no navegador do celular (GitHub Pages) para editar o layout sem compilar o APK. O CI publica essa pré-visualização.
- Cada arquivo começa com comentário do propósito e dos pontos de edição.

### 4.3 `tokens.css` (base a refinar)

```css
:root{
  --bg:#000; --surface-1:#07090F; --surface-2:#0E121C; --outline:#1B2438; --outline-accent:#22346B;
  --text-hi:#F2F6FF; --text-md:#9AA6BF; --text-lo:#7C88A3;
  --accent:#2F5FF0; --accent-line:#3B6CFF; --accent-hi:#7FA6FF; --accent-soft:rgba(47,95,240,.16);
  --ok:#2FD27A; --warn:#F5A524; --danger:#FF5C6A;
  --space-1:4px; --space-2:8px; --space-3:12px; --space-4:16px; --space-5:20px; --space-6:24px;
  --radius-sm:12px; --radius-md:20px; --radius-pill:32px;
  --font:"Inter",system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;
  --ease:cubic-bezier(.2,.8,.2,1); --dur-fast:120ms; --dur:220ms;
}
@media (prefers-reduced-motion:reduce){:root{--dur-fast:0ms;--dur:0ms}}
```
Contraste mínimo WCAG AA (texto branco sobre `--accent` já passa; `--text-lo` não pode ficar mais escuro). Alvos de toque ≥ 48 dp. Números com `font-variant-numeric: tabular-nums`.

### 4.4 `components.css` (classes de referência)

```css
.screen{box-sizing:border-box;min-height:100%;padding:56px var(--space-5) 104px;background:var(--bg);color:var(--text-hi);font-family:var(--font)}
.card{background:var(--surface-1);border:1px solid var(--outline);border-radius:var(--radius-md);padding:var(--space-4)}
.card--hero{border-color:var(--outline-accent);padding:18px}
.muted{font-size:12px;color:var(--text-md)}
.title{font-size:14px;font-weight:600}
.num{font-size:28px;font-weight:600;letter-spacing:-.02em;font-variant-numeric:tabular-nums}
.section{font-size:12px;font-weight:600;letter-spacing:.1em;color:var(--text-md);margin:20px 0 10px;text-transform:uppercase}
.row{display:flex;justify-content:space-between;align-items:center;gap:var(--space-3)}
.tag{font-size:11px;color:var(--text-md);border:1px solid var(--outline);border-radius:99px;padding:2px 8px;white-space:nowrap}
.tag--ok{color:var(--ok);border-color:var(--ok)} .tag--warn{color:var(--warn);border-color:var(--warn)}
.icon-tile{width:40px;height:40px;border-radius:var(--radius-sm);background:var(--accent-soft);color:var(--accent-hi);display:grid;place-items:center;flex:none}
.chip{padding:9px 14px;border-radius:var(--radius-sm);background:var(--surface-2);color:var(--text-md);font:500 13px var(--font);border:0;min-height:40px}
.chip[aria-pressed="true"]{background:var(--accent);color:#fff}
.btn{height:52px;border:0;border-radius:16px;background:var(--accent);color:#fff;font:600 16px var(--font);box-shadow:0 8px 28px rgba(47,95,240,.35)}
.switch{width:44px;height:26px;border-radius:13px;background:var(--outline);position:relative;flex:none;border:0}
.switch::after{content:"";position:absolute;top:3px;left:3px;width:20px;height:20px;border-radius:50%;background:var(--text-md);transition:transform var(--dur) var(--ease)}
.switch[aria-checked="true"]{background:var(--accent)} .switch[aria-checked="true"]::after{transform:translateX(18px);background:#fff}
.bar{height:6px;border-radius:3px;background:var(--outline);margin-top:8px} .bar>i{display:block;height:100%;border-radius:3px;background:var(--accent-line)}
.nav{position:fixed;left:16px;right:16px;bottom:calc(20px + env(safe-area-inset-bottom,0px));height:64px;display:flex;gap:4px;padding:6px;background:var(--surface-2);border:1px solid var(--outline);border-radius:var(--radius-pill)}
.nav button{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:3px;font:500 11px var(--font);color:var(--text-md);background:none;border:0;border-radius:26px}
.nav button[aria-current="page"]{background:rgba(47,95,240,.2);color:#9DBBFF}
```

### 4.5 Telas (todas com estados: carregando, vazio, erro, sem permissão, indisponível, conteúdo)

1. **Abertura (splash):** logo centralizada, barra fina de progresso e a frase "Verificando compatibilidade do aparelho…". Faz o probe de Shizuku, versão do Android e fabricante antes de abrir o Início. Usa também a SplashScreen API nativa.
2. **Início:** cabeçalho (ícone da logo + "MÉTODO DA" pequeno e "AKUMA" em itálico 800), **medidor semicircular de memória** (origem `Sistema`) com botão "Otimizar memória" e aviso "Encerra apps em cache; eles podem reabrir", grade 2×2 de atalhos (Taxa de atualização, Compilação ART, Modo Jogo, Rede), cartão "Shizuku conectado / não conectado" com guia de ativação.
3. **Jogos:** cartão do jogo ativo com botão "Trocar"; **seletor de perfil** (Economia, Equilibrado, Desempenho, Personalizado); **faixa rolável de categorias**: `GPU · CPU · Toque · Motor · FPS+ · FPS estável · Shaders`; lista de cartões de ajuste da categoria (seção 5.6); botão fixo "Aplicar ajustes".
4. **Monitor:** FPS (anel + gráfico, `Medido · Shizuku`), mini-cartões CPU/RAM/Temp. com sparkline e origem, bateria (restante = `Estimado`), botão "Iniciar sessão de jogo".
5. **Lab:** cartões recolhíveis: Rede (Network Guard), Bateria, Espaço de jogo (BETA), Modo avançado (switch), Dicas de desempenho/ADPF (switch), Compilação ART, "Restaurar padrões", **Relatório de compatibilidade** e **Registro de alterações**.

A navegação inferior é uma pílula flutuante com 4 itens: Início, Jogos, Monitor, Lab. Configurações abre pelo ícone de engrenagem no cabeçalho.

**Não exibir** módulos Gradle, classes, DEX, JNI, CMake, ABI nem status de build. O comando bruto aparece **somente** em "Detalhes técnicos" (somente leitura) dentro do cartão do ajuste.

### 4.6 `index.html` (esqueleto)

```html
<!doctype html>
<html lang="pt-BR" data-theme="dark">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
  <meta http-equiv="Content-Security-Policy" content="default-src 'self'; img-src 'self' data:; style-src 'self'; script-src 'self'; font-src 'self'; connect-src 'none'; object-src 'none'; base-uri 'none'">
  <title>Método da Akuma</title>
  <link rel="stylesheet" href="css/tokens.css"><link rel="stylesheet" href="css/base.css"><link rel="stylesheet" href="css/components.css">
</head>
<body>
  <main id="view" aria-live="polite"></main>
  <nav class="nav" aria-label="Navegação" hidden></nav>
  <script type="module" src="js/app.js"></script>
</body>
</html>
```
Sem `style` inline e sem `onclick` inline (a CSP não permite). Estilos dinâmicos via classes ou `element.style` no JS.

### 4.7 `bridge.js` (contrato de referência)

```js
// js/bridge.js — único ponto de contato com o Kotlin. Kotlin injeta `akumaNative` via
// WebViewCompat.addWebMessageListener("akumaNative", origensPermitidas, ...).
const native = window.akumaNative;
const pending = new Map(), subs = new Map();
let seq = 0;

if (native) native.onmessage = (e) => {
  const m = JSON.parse(e.data);
  if (m.id && pending.has(m.id)) {
    const { res, rej } = pending.get(m.id); pending.delete(m.id);
    m.ok ? res(m) : rej(m);
  } else if (m.event) (subs.get(m.event) || []).forEach((fn) => fn(m.data));
};

export function call(type, payload = {}, timeoutMs = 8000) {
  return new Promise((res, rej) => {
    if (!native) return rej({ ok: false, error: { code: "NO_BRIDGE" } });
    const id = `${Date.now()}-${++seq}`;
    pending.set(id, { res, rej });
    native.postMessage(JSON.stringify({ v: 1, id, type, payload }));
    setTimeout(() => pending.delete(id) && rej({ ok: false, error: { code: "TIMEOUT" } }), timeoutMs);
  });
}
export function on(event, fn) {
  subs.set(event, [...(subs.get(event) || []), fn]);
  return () => subs.set(event, subs.get(event).filter((f) => f !== fn));
}
```
Com `?mock=1`, `app.js` importa `mock.js`, que define `window.akumaNative` falso respondendo com dados de exemplo.

### 4.8 Contrato da bridge (documentar em `docs/BRIDGE.md`)

Resposta sempre `{v, id, ok, data, source, reason?}`; erro `{ok:false, error:{code,message}}`. Tipos mínimos:

| type | payload | retorno |
|---|---|---|
| `app.getState` | — | modo, Shizuku, Android, fabricante, idioma |
| `device.getInfo` / `metrics.snapshot` | — | valores com `source` |
| `games.list` / `games.setActive` | `{pkg}` | jogos detectados |
| `catalog.list` | `{category, pkg}` | ajustes com `state`, `supported`, `risk`, `scope`, `privilege`, `params`, `details` |
| `profile.list` / `profile.apply` / `profile.revert` | `{profileId, pkg, overrides}` | resultado por ajuste |
| `tweak.apply` / `tweak.revert` | `{id, pkg, params}` | `{result, before, after}` |
| `session.start` / `session.stop` | `{pkg}` | resumo antes/depois |
| `shaders.start` / `shaders.status` / `shaders.stop` | `{pkg}` | etapa, jank, cache |
| `shizuku.status` / `shizuku.requestPermission` | — | estado |
| `report.compat` / `audit.list` | — | relatório / trilha |

Eventos: `telemetry.tick` (com throttle), `tweak.progress`, `shizuku.changed`, `session.state`.

### 4.9 Exemplo de tela: cartão de ajuste (`components/tweak-card.js`)

```js
import { h, esc } from "../dom.js";
const RISK = { low: "Baixo", med: "Médio", high: "Alto" };
const STATE = { applied: ["Aplicado", "tag--ok"], unsupported: ["Não suportado", ""], needs_shizuku: ["Requer Shizuku", "tag--warn"], idle: ["Desligado", ""] };

export function tweakCard(t, { onToggle, onDetails }) {
  const [label, cls] = STATE[t.state] ?? STATE.idle;
  const el = h(`
    <div class="card row" role="group" aria-label="${esc(t.title)}">
      <div class="icon-tile">${t.icon}</div>
      <div style="flex:1">
        <div class="title">${esc(t.title)}</div>
        <div class="muted">${esc(t.summary)}</div>
        <div class="row" style="justify-content:flex-start;margin-top:8px">
          <span class="tag ${cls}">${label}</span><span class="tag">Risco ${RISK[t.risk]}</span>
        </div>
      </div>
      <button class="switch" role="switch" aria-checked="${t.state === "applied"}" ${t.supported ? "" : "disabled"} aria-label="${esc(t.title)}"></button>
    </div>`);
  el.querySelector(".switch").addEventListener("click", () => onToggle(t));
  el.addEventListener("contextmenu", (e) => { e.preventDefault(); onDetails(t); });
  return el;
}
```
O toque longo ou o botão "Detalhes" abre uma **bottom sheet** com: o que muda, valor atual, como reverter, origem do dado, escopo (jogo/sistema) e, em "Detalhes técnicos", o `argv` somente leitura.

---

## 5. MOTOR DE AJUSTES (SHIZUKU, SEM ROOT)

### 5.1 Regras
- Catálogo em `assets/catalog/catalog.json` + `catalog.schema.json` + `catalog.sha256`. Empacotado no APK, **imutável em runtime** e verificado por hash. A UI não consegue alterá-lo.
- Execução por **Shizuku UserService (AIDL)** rodando no processo `shell`. **Não usar `Shizuku.newProcess`** (API privada nas versões atuais). O serviço usa `ProcessBuilder` com **lista de argumentos**, nunca `sh -c`, nunca concatenação de string.
- **Sem pipes.** Quem filtra e interpreta a saída é o Kotlin.
- Timeout de 5 s por comando, saída limitada (64 KB), verificação de `exitCode`.
- **Validação de parâmetros:** `{pkg}` deve casar com `^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$` e existir no `PackageManager`; números e enums só aceitam os valores declarados; `{layer}` só vem da saída de `dumpsys SurfaceFlinger --list`; `{hz}`, `{w}`, `{h}` só dos modos que o display informa (`Display.getSupportedModes`).
- **Denylist rígida** (o executor recusa mesmo se estiver no catálogo): `su`, `rm`, `pm clear`, `pm trim-caches`, `pm uninstall`, `reboot`, `setprop ro.*`, `setprop persist.*`, `settings put secure enabled_accessibility_services`, qualquer escrita em `/sys`, `/proc`, `/data`, qualquer comando de brilho térmico ou que esconda temperatura.
- **Fluxo:** `probe` → `snapshot` (valor anterior salvo no Room) → `apply` → `read-back` → resultado → trilha de auditoria.
- **Reversão** sempre disponível: restaura o valor salvo (ou `delete`/`reset` quando o ajuste não existia). Botão global **"Restaurar padrões"**.
- **Ajustes que alteram a tela** (`wm size`, modo de display) têm **confirmação de 15 s** com reversão automática se o usuário não confirmar.
- **Watchdog de sessão:** se o app for encerrado ou o Shizuku cair durante uma sessão, os ajustes de sessão são revertidos na próxima abertura e registrados.
- Ajustes com o **mesmo comando** são **fundidos** numa única chamada (ex.: `cmd game set` com `--downscale` e `--fps` juntos). Um validador de perfil recusa ajustes em conflito (ex.: `fps.refresh.peak_aosp` e `stable.refresh.lock`: o de estabilidade prevalece).
- `confidence` (`alta`/`média`/`baixa`) e `validated` (booleano) em cada ajuste. Ajustes com `confidence: baixa` ou `validated: false` só aparecem com **Modo experimental** ligado, com aviso de risco. O dono do app marca `validated: true` depois de testar no aparelho. Nenhum ajuste vem marcado como confirmado.
- Cada ajuste declara `oem` (lista de fabricantes ou `any`), `minSdk` e o probe. Se o probe falhar, o estado é `NÃO SUPORTADO` e a UI explica o motivo.
- **Relatório de compatibilidade** (Lab): roda o probe de todos os ajustes e exporta um arquivo com Android, fabricante, modelo e resultado de cada probe. Serve para o dono validar o catálogo em cada aparelho.

### 5.2 Formato de cada ajuste

```yaml
- id: categoria.nome            # único
  category: GPU|CPU|TOQUE|MOTOR|FPS_AUMENTAR|FPS_ESTABILIZAR|SHADERS
  title: ...                    # i18n
  scope: game|system
  privilege: shizuku
  risk: low|med|high
  minSdk: 31
  oem: [any]
  confidence: alta|média|baixa
  validated: false
  probe:  [argv]
  apply:  [[argv], ...]
  read:   [argv]                # + regra de parse e valor esperado
  revert: restore_saved | [[argv], ...]
  params: { nome: {type: enum|range, values|min|max|step|from} }
```

### 5.3 Notas gerais de honestidade (aparecem nas descrições)
- Muitos ajustes dependem do **fabricante**; o fabricante pode ignorá-los ou desfazê-los. O read-back detecta isso e a UI diz "revertido pelo sistema".
- O app **não promete FPS**. Mostra o que mediu antes e depois, inclusive quando não houve ganho.
- Sem root não é possível alterar frequência de CPU/GPU, governor nem taxa de amostragem de toque. Isso fica documentado na UI da categoria.

### 5.4 Placeholders
`{pkg}` pacote do jogo · `{hz}` taxa de atualização · `{fps}` limite de quadros · `{scale}` downscale · `{w}`/`{h}` resolução · `{ms}` tempo · `{s}` escala de animação · `{r}` renderizador · `{layer}` camada do SurfaceFlinger · `{saved}` valor salvo.

### 5.5 Perfis (presets: listas de IDs com parâmetros; editáveis no JSON, sem mexer em código)

| Perfil | Ajustes |
|---|---|
| **Economia** | `gpu.game.mode` (battery), `fps.refresh.lock` 60 Hz, `touch.anim.*` 1.0, `cpu.power.saver_off` desligado |
| **Equilibrado** | `gpu.game.mode` (standard), `fps.refresh.lock` 90 Hz, `touch.anim.*` 0.5, `cpu.process.phantom_limit` |
| **Desempenho** | `gpu.game.mode` (performance), `fps.refresh.lock` no máximo suportado, `stable.game.fps_cap` (meta), `cpu.power.saver_off`, `cpu.process.phantom_limit`, `cpu.app.standby_active`, `stable.dnd.priority`, `touch.anim.*` 0.5, `stable.net.low_latency` |
| **Personalizado** | O usuário liga/desliga cada ajuste |

A sessão de jogo detecta o app em primeiro plano com `UsageStatsManager` (permissão `PACKAGE_USAGE_STATS`, pedida com explicação) e aplica o perfil do jogo. Ao sair, reverte os ajustes de sessão.

### 5.6 Interface das categorias
Faixa rolável de 7 chips. Cada categoria mostra uma frase de contexto (ex.: em TOQUE: "A taxa de amostragem do toque é do hardware e não pode ser alterada sem root; aqui reduzimos o atraso percebido") e a lista de cartões (`tweak-card`).

---

## 6. CATÁLOGO DE AJUSTES (COMANDOS REAIS, SEM ROOT)

Todos usam `argv` separado. `leitura` indica como confirmar. O dono valida no aparelho: por isso todos começam com `validated: false`. Onde a documentação pública é incerta, está marcado **média** ou **baixa**.

### 6.1 GPU

```yaml
- id: gpu.game.mode
  apply:  [cmd, game, mode, "{mode}", "{pkg}"]       # mode: standard | performance | battery
  read:   [dumpsys, game]                            # Kotlin extrai o modo do pacote
  revert: [cmd, game, reset, "{pkg}"]
  minSdk: 31   oem: [any]   confidence: média        # o fabricante pode ignorar

- id: gpu.game.downscale
  apply:  [cmd, game, set, --mode, performance, --downscale, "{scale}", "{pkg}"]   # scale: 0.5–0.9, passo 0.05
  read:   [cmd, game, list-configs, "{pkg}"]
  revert: [cmd, game, reset, "{pkg}"]
  minSdk: 33   confidence: média                     # funde com stable.game.fps_cap

- id: gpu.driver.updatable_optin
  apply:  [settings, put, global, updatable_driver_production_opt_in_apps, "{pkg}"]
  read:   [settings, get, global, updatable_driver_production_opt_in_apps]
  revert: restore_saved                               # ou: settings delete global <chave>
  minSdk: 30   confidence: baixa                      # só em aparelhos com driver de GPU atualizável

- id: gpu.display.resolution
  apply:  [wm, size, "{w}x{h}"]                      # valores derivados da resolução física (ex.: 80%/70%)
  read:   [wm, size]
  revert: [wm, size, reset]
  minSdk: 21   confidence: alta   risk: med           # confirmação de 15 s + auto-reversão; só durante a sessão

- id: gpu.ui.disable_blur
  apply:  [settings, put, global, disable_window_blurs, "1"]
  read:   [settings, get, global, disable_window_blurs]
  revert: restore_saved
  minSdk: 31   confidence: média
```

### 6.2 CPU

```yaml
- id: cpu.power.fixed_performance
  probe:  [cmd, power, get-fixed-performance-mode-supported]
  apply:  [cmd, power, set-fixed-performance-mode-enabled, "true"]
  read:   [dumpsys, power]                           # Kotlin procura o estado do modo
  revert: [cmd, power, set-fixed-performance-mode-enabled, "false"]
  minSdk: 33   confidence: baixa   risk: med          # depende do HAL de energia; esconder se o probe falhar; aquece mais

- id: cpu.art.compile
  apply:  [cmd, package, compile, -m, "{filter}", -f, "{pkg}"]    # filter: speed-profile | speed
  read:   [dumpsys, package, "{pkg}"]                # Kotlin extrai "status=" do dexopt
  revert: [cmd, package, compile, --reset, "{pkg}"]
  minSdk: 24   confidence: alta                       # demora e aquece; rodar com o aparelho carregando

- id: cpu.process.phantom_limit
  apply:  [[device_config, put, activity_manager, max_phantom_processes, "2147483647"],
           [settings, put, global, settings_enable_monitor_phantom_procs, "false"]]
  read:   [device_config, get, activity_manager, max_phantom_processes]
  revert: [[device_config, delete, activity_manager, max_phantom_processes],
           [settings, put, global, settings_enable_monitor_phantom_procs, "{saved}"]]
  minSdk: 31   confidence: alta                       # o Google pode restaurar via flag remota; o read-back avisa

- id: cpu.app.standby_active
  apply:  [am, set-standby-bucket, "{pkg}", active]
  read:   [am, get-standby-bucket, "{pkg}"]
  revert: [am, set-standby-bucket, "{pkg}", "{saved}"]
  minSdk: 28   confidence: alta                       # o sistema pode rebaixar o bucket com o tempo

- id: cpu.power.saver_off
  apply:  [[settings, put, global, low_power, "0"],
           [cmd, power, set-adaptive-power-saver-enabled, "false"]]
  read:   [settings, get, global, low_power]
  revert: restore_saved
  minSdk: 31   confidence: alta                       # se só um dos comandos funcionar: resultado PARCIAL
```

### 6.3 TOQUE
Sem root, taxa de amostragem e latência de hardware não mudam. A categoria reduz o **atraso percebido** e oferece **diagnóstico**.

```yaml
- id: touch.long_press_timeout
  apply:  [settings, put, secure, long_press_timeout, "{ms}"]      # 250 | 300 | 400
  read:   [settings, get, secure, long_press_timeout]
  revert: restore_saved
  minSdk: 21   confidence: alta

- id: touch.multi_press_timeout
  apply:  [settings, put, secure, multi_press_timeout, "{ms}"]     # 200 | 250 | 300
  read:   [settings, get, secure, multi_press_timeout]
  revert: restore_saved
  minSdk: 21   confidence: média                                    # chave oculta; alguns fabricantes ignoram

- id: touch.anim.window
  apply:  [settings, put, global, window_animation_scale, "{s}"]   # 0 | 0.5 | 1
  read:   [settings, get, global, window_animation_scale]
  revert: restore_saved
  minSdk: 21   confidence: alta

- id: touch.anim.transition
  apply:  [settings, put, global, transition_animation_scale, "{s}"]
  read:   [settings, get, global, transition_animation_scale]
  revert: restore_saved
  minSdk: 21   confidence: alta

- id: touch.anim.animator
  apply:  [settings, put, global, animator_duration_scale, "{s}"]
  read:   [settings, get, global, animator_duration_scale]
  revert: restore_saved
  minSdk: 21   confidence: alta

# Diagnóstico de toque (somente para calibração; não entram nos perfis)
- id: touch.diag.show_touches     apply: [settings, put, system, show_touches, "1"]      read: [settings, get, system, show_touches]
- id: touch.diag.pointer_location apply: [settings, put, system, pointer_location, "1"]  read: [settings, get, system, pointer_location]
```

### 6.4 MOTOR DE RENDERIZAÇÃO
Aviso fixo na UI: "O jogo escolhe o próprio motor gráfico (OpenGL/Vulkan). Estes ajustes afetam a interface do Android e os drivers usados pelo sistema."

```yaml
- id: engine.hwui.renderer
  apply:  [setprop, debug.hwui.renderer, "{r}"]                    # r: skiagl | skiavk
  read:   [getprop, debug.hwui.renderer]
  revert: [setprop, debug.hwui.renderer, ""]
  minSdk: 29   confidence: alta   # só vale para apps iniciados depois; usar engine.app.restart

- id: engine.angle.per_app
  apply:  [[settings, put, global, angle_gl_driver_selection_pkgs, "{pkg}"],
           [settings, put, global, angle_gl_driver_selection_values, "{angle_mode}"]]   # angle | native
  read:   [settings, get, global, angle_gl_driver_selection_values]
  revert: [[settings, delete, global, angle_gl_driver_selection_pkgs],
           [settings, delete, global, angle_gl_driver_selection_values]]
  minSdk: 29   confidence: média                                   # depende de o ANGLE existir no aparelho

- id: engine.angle.all_apps
  apply:  [settings, put, global, angle_gl_driver_all_angle, "1"]
  read:   [settings, get, global, angle_gl_driver_all_angle]
  revert: [settings, delete, global, angle_gl_driver_all_angle]
  minSdk: 30   confidence: baixa   risk: med                       # pode quebrar apps; só no modo experimental

- id: engine.hwui.dirty_regions
  apply:  [setprop, debug.hwui.render_dirty_regions, "false"]
  read:   [getprop, debug.hwui.render_dirty_regions]
  revert: [setprop, debug.hwui.render_dirty_regions, ""]
  minSdk: 29   confidence: baixa                                   # experimental; efeito pequeno; medir antes de manter

- id: engine.app.restart        # ação auxiliar, necessária para aplicar os ajustes acima
  apply:  [[am, force-stop, "{pkg}"],
           [monkey, -p, "{pkg}", -c, android.intent.category.LAUNCHER, "1"]]
  read:   [pidof, "{pkg}"]                                         # Kotlin confirma que o processo voltou
  revert: none
  minSdk: 21   confidence: alta
```

### 6.5 AUMENTAR FPS
Os valores de taxa de atualização vêm só dos modos que o display informa.

```yaml
- id: fps.refresh.peak_aosp
  apply:  [settings, put, system, peak_refresh_rate, "{hz}.0"]
  read:   [settings, get, system, peak_refresh_rate]
  revert: restore_saved
  minSdk: 29   oem: [any]   confidence: média                      # vários fabricantes usam outra chave

- id: fps.refresh.samsung_mode
  apply:  [settings, put, secure, refresh_rate_mode, "{mode}"]     # confirmar os valores no aparelho (1 = padrão, 2 = alta)
  read:   [settings, get, secure, refresh_rate_mode]
  revert: restore_saved
  oem: [samsung]   confidence: média

- id: fps.refresh.xiaomi_user_rate
  apply:  [settings, put, system, user_refresh_rate, "{hz}"]
  read:   [settings, get, system, user_refresh_rate]
  revert: restore_saved
  oem: [xiaomi, redmi, poco]   confidence: média

- id: fps.display.preferred_mode
  apply:  [cmd, display, set-user-preferred-display-mode, "{w}", "{h}", "{hz}"]
  read:   [cmd, display, get-user-preferred-display-mode]
  revert: [cmd, display, clear-user-preferred-display-mode]
  minSdk: 33   confidence: média

- id: fps.egl.swapinterval       # EXPERIMENTAL
  apply:  [setprop, debug.egl.swapinterval, "0"]
  read:   [getprop, debug.egl.swapinterval]
  revert: [setprop, debug.egl.swapinterval, "-1"]
  confidence: baixa   risk: high                                    # pode causar tearing e aquecimento; só no modo experimental
```

### 6.6 ESTABILIZAR FPS

```yaml
- id: stable.refresh.lock
  apply:  [[settings, put, system, min_refresh_rate, "{hz}.0"],
           [settings, put, system, peak_refresh_rate, "{hz}.0"]]
  read:   [settings, get, system, min_refresh_rate]
  revert: restore_saved
  minSdk: 29   confidence: média

- id: stable.game.fps_cap
  apply:  [cmd, game, set, --mode, performance, --fps, "{fps}", "{pkg}"]   # {fps} entre os valores suportados
  read:   [cmd, game, list-configs, "{pkg}"]
  revert: [cmd, game, reset, "{pkg}"]
  minSdk: 33   confidence: média                                    # funde com gpu.game.downscale

- id: stable.dnd.priority
  apply:  [cmd, notification, set_dnd, priority]
  read:   [settings, get, global, zen_mode]
  revert: restore_saved                                             # off ou o valor anterior
  minSdk: 28   confidence: alta

- id: stable.net.low_latency
  probe:  [cmd, wifi, status]
  apply:  [cmd, wifi, force-low-latency-mode, enabled]
  read:   [dumpsys, wifi]                                           # Kotlin procura o estado do modo
  revert: [cmd, wifi, force-low-latency-mode, disabled]
  minSdk: 30   confidence: média                                    # só Wi-Fi; melhora latência de rede, não FPS

- id: stable.battery.adaptive_off
  apply:  [settings, put, global, adaptive_battery_management_enabled, "0"]
  read:   [settings, get, global, adaptive_battery_management_enabled]
  revert: restore_saved
  minSdk: 28   confidence: alta
```

### 6.7 PREPARAR SHADERS (categoria especial)

**Verdade técnica obrigatória:** os shaders dos jogos são gerados pelo **jogo e pelo driver da GPU**, no armazenamento do próprio jogo, e **nenhum comando sem root compila ou injeta shaders**. Esta categoria **prepara o ambiente, conduz o aquecimento (warm-up) e mede o resultado**. A UI nunca diz "shaders compilados"; diz "aquecimento concluído; a variação de frames caiu de X para Y (`Estimado`)".

Fluxo guiado em 5 etapas (tela com stepper):

```yaml
- id: shaders.precheck.storage          # etapa 1 — somente leitura
  read: [[df, /data], [dumpsys, diskstats]]       # espaço livre e tamanho do cache do jogo
  rule: "recomendar ≥ 3 GB livres; guardar o tamanho do cache como baseline"
  confidence: alta

- id: shaders.precheck.conditions       # etapa 2 — somente leitura
  read: [[dumpsys, battery], [dumpsys, thermalservice]]
  rule: "bateria ≥ 30% (ou carregando) e estado térmico ≤ LIGHT; senão adiar e explicar"
  confidence: média

- id: shaders.warmup.prepare_code       # etapa 3 — reutiliza cpu.art.compile com filter=speed-profile
  ref: cpu.art.compile
  confidence: alta

- id: shaders.warmup.launch             # etapa 4 — abre o jogo e orienta o usuário
  apply: [[am, force-stop, "{pkg}"],
          [monkey, -p, "{pkg}", -c, android.intent.category.LAUNCHER, "1"]]
  guide: "jogue 1 partida completa ou 10 min em locais variados; mantenha o aparelho carregando e frio"
  confidence: alta

- id: shaders.warmup.measure            # etapa 5 — mede fluidez e crescimento do cache
  read: [[dumpsys, SurfaceFlinger, --list],
         [dumpsys, SurfaceFlinger, --latency, "{layer}"],   # Kotlin calcula p95 de frame time e jank
         [dumpsys, diskstats]]                                # compara o cache com o baseline
  confidence: média                                           # o formato do layer muda por versão; se falhar → "Indisponível"
```

Regras da categoria:
- **Nunca** executar `pm clear` nem `pm trim-caches` (apagariam o cache). Avisar o usuário para não usar limpadores de cache nos jogos.
- O resultado compara **antes e depois** (p95 de frame time, quantidade de quadros perdidos, crescimento do cache) e guarda no histórico.
- Repetir o aquecimento só se o último medir melhora real.

---

## 7. ANDROID: MANIFEST, PERMISSÕES, SHIZUKU

- Declarar só componentes existentes; `exported` correto.
- Permissões mínimas, cada uma com tela de explicação: Shizuku (`moe.shizuku.manager.permission.API_V23` + `ShizukuProvider`), `PACKAGE_USAGE_STATS` (detectar jogo em primeiro plano), notificações (Android 13+).
- Foreground Service somente durante sessão de jogo, com tipo correto e ação "Parar".
- `<queries>` restrito (detecção de jogos e Shizuku).
- Estados do Shizuku na UI: `não instalado`, `não iniciado`, `permissão pendente`, `concedido`, `versão incompatível`, cada um com guia.
- Sem Shizuku o app segue útil: monitor, benchmark, diagnóstico e ajustes que não exigem privilégio.
- Sem `INTERNET` se o app não usar rede.

---

## 8. BUILD, DEX, NATIVO

- Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, wrapper com checksum, R8, shrink de recursos, cache. **Valide a compatibilidade** entre Gradle, AGP, Kotlin, JDK, NDK e SDK na documentação oficial. Verifique o `targetSdk` exigido hoje.
- `versionCode` automático e monotônico (número da execução do CI). Flavors: `advanced` (GitHub, com Shizuku) e `store` (opcional, sem ajustes privilegiados).
- DEX gerado só pelo D8/R8. Regras R8 para JNI, reflection, serialização, Shizuku e AIDL. `mapping.txt` arquivado.
- Motor nativo em `:performance` (C++20, CMake, JNI): `-fvisibility=hidden`, flags de segurança, **alinhamento de 16 KB**, ABIs só as validadas (`arm64-v8a` obrigatória), sem exceção cruzando o JNI, diagnóstico com chamada JNI real e **fallback Kotlin**.
- Assinatura Release por GitHub Secrets. Sem keystore, o CI assina Debug e **declara** que não é Release.

---

## 9. DADOS E FUNCIONALIDADES

- **Room:** sessões, métricas agregadas, benchmark, resultados de shaders, **trilha de auditoria** (ajuste, valor anterior, valor novo, resultado, data). Migrations testadas. Retenção automática.
- **DataStore:** tema, idioma, modo (padrão/avançado/experimental), consentimentos.
- **Fontes de dados reais (sem inventar):** `Build`, `ActivityManager.getMemoryInfo`, `/proc/meminfo`, `/proc/stat` quando legível, `PowerManager` térmico (status, headroom), `BatteryManager`, `StatFs`, `Display.getSupportedModes`, `GameManager`, `PerformanceHintManager` (ADPF), `PackageManager`. FPS do jogo exige Shizuku (`dumpsys SurfaceFlinger --latency`) e é rotulado `Medido · Shizuku`.
- **Sessão de jogo:** registra baseline ao iniciar, aplica o perfil, compara ao encerrar e mostra o resultado com honestidade, inclusive quando não houve melhora.

---

## 10. ROBUSTEZ, SEGURANÇA, TESTES, AUDITORIA, CI/CD

**Robustez:** handler global de crash com relatório local exportável; logging com rotação e redação; StrictMode em Debug; app não trava se um comando falhar, se o Shizuku cair ou se o WebView falhar (`onRenderProcessGone`); i18n pt-BR/en; acessibilidade (TalkBack nas telas principais); gesto de voltar preditivo; edge-to-edge; privacidade (LGPD) com dados locais por padrão; tela de licenças; Baseline Profile.

**Segurança:** WebView sem `file://` (usar `WebViewAssetLoader` em `https://appassets.androidplatform.net/assets/ui/`), `allowFileAccess=false`, CSP restritiva, depuração remota só em Debug, links externos com confirmação; bridge com `addWebMessageListener` e origens permitidas; allowlist de `type`; catálogo imutável com hash; SBOM; checksums; modelo de ameaças em `docs/SECURITY.md`.

**Testes obrigatórios (rodam no CI):**
- Catálogo: valida o JSON contra o schema; **todo ajuste tem `probe` ou `read`, e `revert` ou justificativa**; nenhum comando da denylist; nenhum `su`/root; todo placeholder tem definição.
- `TweakEngine` com shell **falso**: fluxo probe/snapshot/apply/read-back, reversão, falha parcial, timeout, Shizuku caindo, fusão de comandos, conflito de perfis.
- Validação de parâmetros (injeção, pacote inexistente, valor fora do enum).
- Bridge: allowlist, payload malformado, origem inválida.
- Room (migrations), permissões, máquina de estados do Shizuku.
- JNI e fallback.
- UI web: testes dos módulos JS (store, bridge, i18n, tweak-card) e teste instrumentado com `index.html` + bridge simulada, verificando os estados de cada tela.
- Macrobenchmark de inicialização; orçamento de memória do WebView registrado.
- Qualidade: `ktlint`/`spotless`, `detekt`, Android Lint, lint de JS/CSS.

**Auditoria do APK (artefato do CI):** manifest, `classes*.dex`, `resources.arsc`, `assets/ui/**` e `assets/catalog/**` presentes, `.so` (ELF, ABI, símbolos JNI, **16 KB**), assinatura (`apksigner`), varredura de URLs remotas e segredos, instalação e abertura em emulador com `logcat` sem crash.

**CI/CD (GitHub Actions):** JDK, SDK, NDK e CMake com versões fixadas; cache; lint; testes; Debug em todo push; Release assinado quando houver Secrets; auditoria; emulador; publicação de APK, `mapping.txt`, relatórios, SBOM e SHA-256; GitHub Release em tag `vX.Y.Z`; **pré-visualização da pasta `ui/` no GitHub Pages**; segredos mascarados; resumo legível no `GITHUB_STEP_SUMMARY`.

---

## 11. FASES (cada uma termina com validação no CI)

1. **Auditoria e fundação:** inspeção do repositório, Gradle, Application/Activity, WebView com página local, CI mínimo.
2. **UI web e bridge:** tokens, componentes, roteador, 5 telas com `mock.js`, bridge com allowlist, pré-visualização no Pages.
3. **Camada Android:** manifest, permissões, Room/DataStore, logging, crash handler.
4. **Shizuku e TweakEngine:** UserService, executor com argv, validação, denylist, snapshot/read-back/reversão, trilha de auditoria, testes com shell falso.
5. **Catálogo e perfis:** as 7 categorias da seção 6, perfis, relatório de compatibilidade.
6. **Monitor, sessão de jogo e shaders:** telemetria adaptativa, antes/depois, fluxo de 5 etapas.
7. **Motor nativo, qualidade e distribuição:** JNI com diagnóstico, testes completos, Release, auditoria, documentação, GitHub Release.

---

## 12. DOCUMENTAÇÃO E RELATÓRIO

Entregar em `docs/`: `ARCHITECTURE.md`, `BRIDGE.md`, `DESIGN.md` (como mudar tema e telas), `CATALOG.md` (cada ajuste: o que muda, privilégio, reversão, limites por Android/fabricante), `SECURITY.md`, `BUILD.md`, `PRIVACY.md`, `CHANGELOG.md`, `README.md`.

Ao fim de cada fase, relatar: arquivos criados/modificados/removidos (com justificativa), dependências (com versões), funcionalidades concluídas, comandos executados e link do workflow, resultados de testes e auditoria, pendências. Classificar cada item: `IMPLEMENTADO E VALIDADO`, `IMPLEMENTADO, MAS NÃO VALIDADO`, `PARCIALMENTE IMPLEMENTADO`, `PENDENTE`.

---

## 13. CRITÉRIO FINAL DE ACEITAÇÃO

- Repositório organizado, multi-módulo, sem duplicações e sem remoção indevida.
- UI em HTML/CSS/JS dentro de `assets/ui`, **editável sem build**, com tema 100% em `tokens.css` e pré-visualização no navegador.
- Bridge tipada, versionada e testada; WebView endurecido.
- **Catálogo com as 7 categorias** (GPU, CPU, Toque, Motor de renderização, Aumentar FPS, Estabilizar FPS, Preparar Shaders), com 5 ajustes cada, todos com probe, read-back e reversão, sem nenhum comando de root.
- Executor Shizuku com argv, validação de parâmetros e denylist, testado com shell falso.
- Nenhum ajuste marcado como `validated` sem teste do dono; relatório de compatibilidade funcional.
- Nenhum valor inventado; origem em cada métrica; nenhum ganho exibido sem medição.
- Monitoramento leve, com orçamento medido.
- APK auditado, instalável, testado em emulador, com Release assinado ou identificado como Debug.
- CI/CD publicando artefatos e Releases.

**REGRA FINAL:** não entregue telas estáticas, estruturas vazias nem declarações de funcionalidade. Implemente, conecte, compile no CI, inspecione e valide cada etapa. Onde o Android, o fabricante ou a falta de root impedir algo, documente a limitação e mostre `Não suportado` ou `Indisponível` ao usuário, em vez de simular.
