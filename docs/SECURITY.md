# Modelo de Ameaças e Segurança — Método da Akuma

1. **Superfície WebView:** Sem `file://`, `allowFileAccess=false`, `domStorageEnabled=false`, CSP restritiva (`connect-src 'none'`, `script-src 'self'`), carregamento exclusivamente via `WebViewAssetLoader`. Links externos pedem confirmação explícita do usuário.
2. **Superfície Bridge:** Allowlist fechada de `type`, validação de `v == 1` e verificação de origem (`https://appassets.androidplatform.net`). A UI nunca envia comandos brutos, apenas IDs de ajuste.
3. **Superfície Shizuku / Shell:** Execução via `UserService` AIDL com `ProcessBuilder(argv)` (sem `sh -c`, sem pipes), timeout de 5s, saída limitada a 64 KB, `ParameterValidator` estrito e `CommandDenylist` dupla (no app e dentro do `ShizukuShellService`).
4. **Integridade do Catálogo:** `catalog.json` empacotado no APK e verificado por SHA-256 (`catalog.sha256`) antes do carregamento.
5. **Rede:** Sem permissão `INTERNET` no `AndroidManifest.xml`; zero telemetria externa.
