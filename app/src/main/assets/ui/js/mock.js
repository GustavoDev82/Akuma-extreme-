// js/mock.js — Simulador local ativado apenas com ?mock=1 para pré-visualizar o layout no navegador.
export function installMockBridge() {
  const mockTweaks = [
    { id: "gpu.game.mode", category: "GPU", title: "Modo de Jogo (GameManager)", summary: "Prioriza desempenho no pacote; fabricante pode ignorar.", scope: "game", privilege: "shizuku", risk: "low", confidence: "média", validated: false, supported: true, state: "idle", icon: "gpu", params: { mode: { type: "enum", values: ["standard", "performance", "battery"], default: "performance" } }, argv: "cmd game mode performance com.dts.freefireth", revertInfo: "cmd game reset com.dts.freefireth" },
    { id: "gpu.game.downscale", category: "GPU", title: "Escala de Renderização (Downscale)", summary: "Reduz resolução interna via GameManager.", scope: "game", privilege: "shizuku", risk: "low", confidence: "média", validated: false, supported: true, state: "idle", icon: "gpu", params: { scale: { type: "range", min: 0.5, max: 0.9, step: 0.05, default: "0.8" } }, argv: "cmd game set --mode performance --downscale 0.8 com.dts.freefireth", revertInfo: "cmd game reset com.dts.freefireth" },
    { id: "cpu.art.compile", category: "CPU", title: "Compilação ART do Jogo", summary: "Compila DEX (speed-profile); demora e aquece.", scope: "game", privilege: "shizuku", risk: "low", confidence: "alta", validated: false, supported: true, state: "applied", icon: "cpu", params: { filter: { type: "enum", values: ["speed-profile", "speed"], default: "speed-profile" } }, argv: "cmd package compile -m speed-profile -f com.dts.freefireth", revertInfo: "cmd package compile --reset com.dts.freefireth" },
    { id: "touch.anim.window", category: "TOQUE", title: "Escala de Animação de Janela", summary: "Reduz atraso visual de menus.", scope: "system", privilege: "shizuku", risk: "low", confidence: "alta", validated: false, supported: true, state: "idle", icon: "touch", params: { s: { type: "enum", values: ["0", "0.5", "1"], default: "0.5" } }, argv: "settings put global window_animation_scale 0.5", revertInfo: "Restaura valor anterior" },
    { id: "engine.hwui.renderer", category: "MOTOR", title: "Renderizador HWUI (SkiaGL / SkiaVK)", summary: "Afeta UI do Android em processos novos.", scope: "system", privilege: "shizuku", risk: "low", confidence: "alta", validated: false, supported: true, state: "idle", icon: "tune", params: { r: { type: "enum", values: ["skiagl", "skiavk"], default: "skiavk" } }, argv: "setprop debug.hwui.renderer skiavk", revertInfo: "setprop debug.hwui.renderer \"\"" },
    { id: "fps.refresh.peak_aosp", category: "FPS_AUMENTAR", title: "Taxa de Atualização Máxima (AOSP)", summary: "Usa apenas Hz suportados pelo display.", scope: "system", privilege: "shizuku", risk: "low", confidence: "média", validated: false, supported: true, state: "idle", icon: "fps", params: { hz: { type: "display_hz", values: ["60", "90", "120"], default: "120" } }, argv: "settings put system peak_refresh_rate 120.0", revertInfo: "Restaura valor anterior" },
    { id: "stable.refresh.lock", category: "FPS_ESTABILIZAR", title: "Travar Faixa de Atualização", summary: "Iguala min e peak_refresh_rate.", scope: "system", privilege: "shizuku", risk: "low", confidence: "média", validated: false, supported: true, state: "idle", icon: "fps", params: { hz: { type: "display_hz", values: ["60", "90", "120"], default: "60" } }, argv: "settings put system min_refresh_rate 60.0", revertInfo: "Restaura valor anterior" },
    { id: "shaders.precheck.storage", category: "SHADERS", title: "Etapa 1: Checar Armazenamento e Cache", summary: "Somente leitura: recomenda ≥ 3 GB livres.", scope: "system", privilege: "shizuku", risk: "low", confidence: "alta", validated: false, supported: true, state: "idle", icon: "tune", params: {}, argv: "df /data", revertInfo: "Somente leitura" },
  ];

  const mock = {
    onmessage: null,
    postMessage(raw) {
      const req = JSON.parse(raw);
      const reply = (data, source = "Sistema") => {
        setTimeout(() => {
          mock.onmessage?.({ data: JSON.stringify({ v: 1, id: req.id, ok: true, data, source }) });
        }, 40);
      };
      switch (req.type) {
        case "app.getState":
          return reply({
            language: "pt-BR", mode: "standard", adpfHintsEnabled: true,
            activeGamePkg: "com.dts.freefireth", activeProfileId: "equilibrado",
            shizukuStatus: "not_started", shizukuBound: false, androidVersion: "15", sdkInt: 35,
            manufacturer: "Preview", model: "Browser Mock", appVersion: "1.0.0",
            catalogSha256: "8f4c999a", catalogVerified: true, usageStatsGranted: true, sessionActive: false,
          });
        case "device.getInfo":
          return reply({
            manufacturer: "Preview", model: "Browser Mock", androidRelease: "15", sdkInt: 35,
            adpfSupported: true, maxRefreshHz: 120,
            displayModes: [{ w: 1080, h: 2400, hz: 60 }, { w: 1080, h: 2400, hz: 120 }],
          });
        case "metrics.snapshot":
          return reply({
            ramUsedMb: 6451, ramTotalMb: 11469, ramPercent: 56, ramSource: "Medido",
            cpu: { value: "38%", numeric: 38, source: "Medido" },
            temp: { value: "36.4 °C", numeric: 36.4, source: "Medido" },
            thermal: { value: "Normal", numeric: 0, source: "Sistema" },
            fps: { value: "60 FPS", numeric: 60, source: "Medido" },
            batteryPercent: 78, batteryCharging: false,
            batteryRemaining: { value: "~4h 12m", numeric: 252, source: "Estimado" },
            storageFreeGb: "42.5", appRamMb: "34.2", appCpuMs: 120, adpfSupported: true,
          });
        case "games.list":
          return reply({
            activePkg: "com.dts.freefireth",
            detectedAsGames: true,
            games: [
              { pkg: "com.dts.freefireth", label: "Free Fire", categoryDetected: true },
              { pkg: "com.tencent.ig", label: "PUBG Mobile", categoryDetected: true },
            ],
          });
        case "catalog.list":
          return reply({ tweaks: mockTweaks.filter((t) => !req.payload.category || t.category === req.payload.category) });
        case "profile.list":
          return reply({
            activeProfileId: "equilibrado",
            profiles: [
              { id: "economia", title: "Economia", count: 5 },
              { id: "equilibrado", title: "Equilibrado", count: 6 },
              { id: "desempenho", title: "Desempenho", count: 11 },
              { id: "personalizado", title: "Personalizado", count: 0 },
            ],
          });
        case "tweak.apply": {
          const item = mockTweaks.find((t) => t.id === req.payload.id);
          if (item) item.state = "applied";
          return reply({ tweakId: req.payload.id, outcome: "applied", message: "Aplicado e confirmado via read-back" });
        }
        case "tweak.revert": {
          const item = mockTweaks.find((t) => t.id === req.payload.id);
          if (item) item.state = "idle";
          return reply({ tweakId: req.payload.id, outcome: "applied", message: "Revertido" });
        }
        case "memory.optimize":
          return reply({ beforeUsedMb: 4600, afterUsedMb: 4280, deltaMb: 320, honestNote: "Simulação de navegador (?mock=1)" });
        case "report.compat":
          return reply({ device: "Browser Mock", sdkInt: 35, androidRelease: "15", total: mockTweaks.length, supportedCount: mockTweaks.length, items: mockTweaks.map((t) => ({ id: t.id, supported: true, reason: "" })) });
        case "audit.list":
          return reply({ entries: [{ tweakId: "cpu.art.compile", action: "apply", before: "verify", after: "speed-profile", outcome: "applied", detail: "Simulado", timestampMs: Date.now() }] });
        case "diagnostics.run":
          return reply({ nativeAvailable: false, activeBackend: "Kotlin", kotlinDurationNs: 820000, nativeDurationNs: -1, meminfoReadable: true, cpuStatReadable: true, reason: "Simulação de navegador" });
        default:
          return reply({});
      }
    },
  };
  window.akumaNative = mock;
}
