# PicoSpatialStarter — PICO MR Blind & Low-Vision Assist Prototype

## Overview
- **Project Name**: `PicoSpatialStarter` (MR Blind Guidance & Low-Vision Enhancement Prototype)
- **Package / Application ID**: `com.example.picospatialstarter.p2026a1b2` (temporary demo identity; replace before formal release)
- **Container & SDK**: Full Space **`DefaultStage` (`pico.spatial.stage.style = 1` Mixed)**, PICO Spatial SDK BOM `6.3.4`, Android API 35, Kotlin `2.1.20` + Compose
- **Design Baseline**: Modular 4-layer architecture (`core` + 6 decoupled `feature` modules + `adapter` + `testing:fakes`) built for parallel Codex / Antigravity development and future cross-platform (KMP / iOS ARKit) expansion.

## Multi-Module Architecture & Strict Dependency Rules
1. **Core Layer (Pure Kotlin JVM — ZERO `android.*` / `com.pico.*` imports)**:
   - `:core:contracts` — Immutable spatial types (`Vec3`, `Pose`, `Ray`, `Roi`, `Stamp`, `SensorFrame`, `Hazard`, `PointingTarget`, `DrawCommand`, `FeedbackEvent`), 6 module ports, and deferred `NavigationPort`.
   - `:core:geometry` — 3D spatial math (`SpatialMath`: right-handed `-Z` azimuth, ray-AABB intersection, swept-body clearance, TTC estimation).
   - `:core:orchestrator` — `BlindAssistOrchestrator` coordinating the Fast Safety Loop (geometry obstacle -> enhancement -> critical audio) and Slow Semantic Loop (pointing lock -> recognition -> TTS).
2. **6 Decoupled Business Modules (Pure Kotlin JVM — ZERO cross-feature dependencies)**:
   - `:feature:input` — `DefaultSensorInputNormalizer` (velocity estimation, epoch reset, stale-mesh health downgrade).
   - `:feature:obstacle` — `DefaultObstaclePerceptionEngine` (swept-body obstacle risk, Fail-Closed `RiskLevel.UNKNOWN` when tracking lost/unscanned).
   - `:feature:enhancement` — `DefaultEnhancementPlanner` (L1 high-contrast contour commands, mandatory hide-all when tracking lost).
   - `:feature:pointing` — `DefaultPointingLocatorEngine` (ray-AABB hit, 400 ms dwell lock, unified Object vs Pinch-to-OCR intent).
   - `:feature:recognition` — `DefaultRecognitionRouter` (privacy-gated priority router with deadline timeout; pluggable offline LiteRT/OCR & cloud VLM backends).
   - `:feature:feedback` — `DefaultFeedbackArbiter` (CRITICAL preemption over ongoing TTS, cooldown deduplication, request cancellation).
3. **Platform Adapters & Emulator Test Suite**:
   - `:adapter:pico` — `PicoSensingAdapter` (`MeshTrackingManager` + `HandTrackingProvider` with permission guards), `PicoEnhancementRenderer` (`UnlitMaterial` + `PolygonFillMode.LINE` wireframe boxes & reticle), `AndroidAudioFeedbackAdapter` (`TextToSpeech` + `ToneGenerator`).
   - `:testing:fakes` — `SimulatedRoomSensorInput` (deterministic indoor room with chair/table/exit-sign/stairs + controllable approaching hazard & pointing modes) and `StubRecognitionBackend` (placeholder while real AI/OCR is deferred).
   - `:app` — `DefaultStage(Mixed)` entry ([Main.kt](app/src/main/java/com/example/picospatialstarter/p2026a1b2/Main.kt)), runtime permission handling, SpatialUI floating HUD & `SpatialView` mounting ([HomePage.kt](app/src/main/java/com/example/picospatialstarter/p2026a1b2/content/HomePage.kt)).

## Mandatory Rules (For Codex & All Agents)
- **SpatialUI Only**: All 2D UI must use PICO SpatialUI (`com.pico.spatial.ui.*`) wrapped in `PicoTheme` with `PicoTheme.colorScheme.*` and `PicoTheme.typography.*`. Material/Material3 is strictly forbidden.
- **Zero Platform Leakage**: Never import `android.*`, `com.pico.*`, `Bitmap`, `GlobalTensor`, or `Entity` inside `:core:*` or `:feature:*`.
- **Zero Cross-Feature Coupling**: The 6 `:feature:*` modules must never depend on each other; coordinate exclusively via `:core:orchestrator`.
- **Deferred Extensions**:
  - Real AI / OCR / Cloud VLM: Add a new `:adapter:*` module implementing `RecognitionBackend` and register it with higher priority in `DefaultRecognitionRouter`.
  - Map Navigation: Implement `NavigationPort` in a phone-companion adapter and feed instructions into `FeedbackArbiter` at lower priority than obstacle alerts.

## Build, Test & Emulator Commands
```powershell
# Run all unit tests across all pure-Kotlin modules + build Debug APK
.\gradlew.bat test assembleDebug

# Launch PICO Emulator (6.3.1) visibly on desktop
pico-cli.cmd emulator start --avd PicoSpatial_AVD

# Install & launch prototype on emulator
pico-cli.cmd app install app\build\outputs\apk\debug\app-debug.apk --device emulator-5554
pico-cli.cmd app launch com.example.picospatialstarter.p2026a1b2 --device emulator-5554

# Stop emulator when idle
pico-cli.cmd emulator stop --avd PicoSpatial_AVD
```
