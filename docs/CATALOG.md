# Catálogo de Ajustes (Sem Root)

Todos os ajustes em `app/src/main/assets/catalog/catalog.json` iniciam com `validated: false`, possuem `probe` ou `read` obrigatório e `revert` (ou justificativa para ações pontuais/somente leitura).

## Categorias
1. **GPU (5):** `gpu.game.mode`, `gpu.game.downscale`, `gpu.driver.updatable_optin`, `gpu.display.resolution` (15s confirmação), `gpu.ui.disable_blur`.
2. **CPU (5):** `cpu.power.fixed_performance`, `cpu.art.compile`, `cpu.process.phantom_limit`, `cpu.app.standby_active`, `cpu.power.saver_off`.
3. **TOQUE (5 + 2 diagnóstico):** `touch.long_press_timeout`, `touch.multi_press_timeout`, `touch.anim.window`, `touch.anim.transition`, `touch.anim.animator`, `touch.diag.show_touches`, `touch.diag.pointer_location`.
4. **MOTOR (5):** `engine.hwui.renderer`, `engine.angle.per_app`, `engine.angle.all_apps`, `engine.hwui.dirty_regions`, `engine.app.restart`.
5. **FPS_AUMENTAR (5):** `fps.refresh.peak_aosp`, `fps.refresh.samsung_mode`, `fps.refresh.xiaomi_user_rate`, `fps.display.preferred_mode` (15s confirmação), `fps.egl.swapinterval`.
6. **FPS_ESTABILIZAR (5):** `stable.refresh.lock`, `stable.game.fps_cap`, `stable.dnd.priority`, `stable.net.low_latency`, `stable.battery.adaptive_off`.
7. **SHADERS (5 etapas guiadas):** `shaders.precheck.storage`, `shaders.precheck.conditions`, `shaders.warmup.prepare_code`, `shaders.warmup.launch`, `shaders.warmup.measure`.

## Limites sem root
Sem root, não é possível alterar clock/governor de CPU/GPU, taxa de amostragem de toque do hardware ou injetar shaders diretamente. Fabricantes podem ignorar ou reverter chaves `settings` e `cmd game`; o read-back detecta e exibe `Revertido pelo sistema`.
