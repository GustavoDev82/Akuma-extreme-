# Changelog

## 1.0.0
- Estrutura multi-módulo `:app` + `:performance` (C++20 JNI com alinhamento 16 KB + fallback Kotlin).
- Interface WebView endurecida (`WebViewAssetLoader` + `WebMessageListener`) em HTML/CSS/JS puro com pré-visualização `?mock=1`.
- Motor de ajustes via Shizuku (`UserService` AIDL, `ProcessBuilder(argv)`, `CommandDenylist`, `ParameterValidator`, `CommandMerger`, read-back obrigatório e reversão automática de display em 15s).
- Catálogo fechado com 7 categorias (37 ajustes, `validated: false`) e 4 perfis, protegido por SHA-256.
- Telemetria adaptativa honesta, sessões de jogo com Foreground Service e fluxo guiado de aquecimento de shaders em 5 etapas.
