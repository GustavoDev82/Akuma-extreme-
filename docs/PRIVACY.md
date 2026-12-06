# Privacidade (LGPD) — Método da Akuma

- O aplicativo funciona 100% offline e **não declara permissão `INTERNET`**.
- Histórico de sessões, snapshots de reversão, trilha de auditoria e logs locais permanecem exclusivamente no dispositivo (Room + DataStore + `filesDir/logs` com rotação e redação).
- A permissão opcional `PACKAGE_USAGE_STATS` é usada apenas localmente para detectar qual jogo está em primeiro plano durante uma sessão ativa.
