# Arquitetura — Método da Akuma (AKUMA EXTREME)

## Camadas
1. **UI Web (`app/src/main/assets/ui/`)**: HTML/CSS/JS puro com ES Modules, sem bundler, sem CDN, servida via `WebViewAssetLoader` (`https://appassets.androidplatform.net/assets/ui/`). Contém apenas apresentação e estado visual.
2. **Bridge (`BridgeController`)**: Canal JSON versionado (`v = 1`) sobre `WebViewCompat.addWebMessageListener("akumaNative")`, com allowlist estrita de `type` e validação de origem.
3. **Shell Kotlin (`:app`)**:
   - `CatalogRepository`: verifica SHA-256 (`catalog.sha256`) antes de carregar `catalog.json`.
   - `TweakEngine`: fluxo obrigatório `probe → snapshot (Room) → apply (argv + CommandMerger) → read-back → audit_trail`.
   - `ParameterValidator`: valida `{pkg}`, `{hz}`, `{w}`, `{h}`, `{layer}`, enums e intervalos.
   - `ShizukuManager` + `ShizukuShellService` (AIDL): executa `ProcessBuilder(argv)` como processo `shell` sem root e sem `sh -c`, protegido por `CommandDenylist`.
   - `TelemetryRepository`: coleta adaptativa e honesta (`Medido`, `Sistema`, `Estimado`, `Medido · Shizuku`, `Indisponível`).
   - `ShaderWarmupCoordinator`: fluxo guiado de 5 etapas com baseline de disco/temperatura, ART `speed-profile` e medição `SurfaceFlinger --latency`.
   - `GameSessionService`: Foreground Service (`specialUse`) apenas durante sessão ativa.
4. **Módulo `:performance`**: Engine de leitura rápida (`/proc/meminfo`, `/proc/stat`) e micro-benchmark em C++20/JNI (`libakuma_perf.so`) com fallback automático para Kotlin quando o NDK ou a `.so` não estão presentes.
