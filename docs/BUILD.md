# Build, Assinatura e CI/CD

- **JDK:** 17 · **Compile/Target SDK:** 36 · **Min SDK:** 24
- **Comandos locais/CI:**
  - `gradle :app:testDebugUnitTest :performance:testDebugUnitTest`
  - `gradle :app:assembleDebug`
  - `gradle :app:assembleRelease` (com GitHub Secrets `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`)
- **Nativo (`:performance`):** C++20 com alinhamento de página ELF de **16 KB** (`-Wl,-z,max-page-size=16384`). Quando o NDK não está presente no ambiente, o módulo compila normalmente usando o fallback Kotlin.
