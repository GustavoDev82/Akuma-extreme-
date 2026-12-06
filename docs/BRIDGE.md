# Contrato da Bridge (`akumaNative`)

Canal: `WebViewCompat.addWebMessageListener("akumaNative", ["https://appassets.androidplatform.net"])`

## Envelope
- **Requisição:** `{ "v": 1, "id": "string", "type": "string", "payload": {} }`
- **Resposta OK:** `{ "v": 1, "id": "string", "ok": true, "data": {}, "source": "string" }`
- **Erro:** `{ "v": 1, "id": "string", "ok": false, "error": { "code": "string", "message": "string" } }`
- **Evento:** `{ "event": "telemetry.tick | shizuku.changed | session.state", "data": {} }`

## Tipos permitidos (Allowlist)
`app.getState`, `app.setSettings`, `device.getInfo`, `metrics.snapshot`, `metrics.setScreen`, `memory.optimize`, `games.list`, `games.setActive`, `catalog.list`, `profile.list`, `profile.apply`, `profile.revert`, `tweak.apply`, `tweak.revert`, `tweak.confirmDisplay`, `session.start`, `session.stop`, `shaders.start`, `shaders.measure`, `shaders.status`, `shaders.stop`, `shizuku.status`, `shizuku.requestPermission`, `permissions.requestUsageStats`, `report.compat`, `audit.list`, `diagnostics.run`, `crash.getLast`, `licenses.list`.
