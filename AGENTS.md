# PicoSpatialStarter — Cross-Platform MR Blind Guidance & Low-Vision Assist System

## Overview
- **Project Name**: `PicoSpatialStarter` & `BlindAssistPad` (MR Blind Guidance & Multi-Tier Low-Vision Assist System)
- **PICO Application ID**: `com.example.picospatialstarter.p2026a1b2` (demo identity; replace before store submission)
- **PICO Container & SDK**: Full Space **`DefaultStage` (`pico.spatial.stage.style = 1` Mixed)**, PICO Spatial SDK BOM `6.3.4`, Android API 35, Kotlin `2.1.20` + SpatialUI Compose
- **iPadOS Target**: `iosApp/` (`BlindAssistPad`, iPadOS 17.0+, SwiftUI + ARKit + Vision + CoreHaptics linking KMP static `BlindAssistShared.framework`)
- **Design Baseline**: Multiplatform 4-layer architecture (`11` KMP `commonMain` shared modules + PICO Android adapters/app + iPadOS Swift adapters/app) with strict module decoupling and zero personal/secret leakage.

## Multi-Module KMP Architecture & Strict Dependency Rules
1. **KMP Core Layer (`commonMain` — ZERO `android.*` / `com.pico.*` / `java.*` imports)**:
   - `:core:contracts` — Immutable spatial types (`Vec3`, `Pose`, `Ray`, `Roi`, `Stamp`, `SensorFrame`, `Hazard`, `PointingTarget`, `CapturedImageFrame`, `LightPerceptionGrid`, `DrawCommand`, `FeedbackEvent`), 6 module ports, `PeripheralLightArrayPort` (external `5×3` LED visor hardware port), and deferred `NavigationPort`.
   - `:core:geometry` — `SpatialMath` (right-handed `-Z` azimuth, ray-AABB hit, swept-body clearance, TTC) + `VisualFrameProcessor` (`cropRoi`, anti-hallucination `assessQuality`, 3×3 Sobel `renderEdgeEnhancedMagnifier`).
   - `:core:orchestrator` — `BlindAssistOrchestrator` coordinating the Fast Safety Loop (obstacle perception -> 3D/planar contours -> `5×3` light grid -> directional controller haptics -> 3D spatial audio/TTS) and Slow Semantic Loop (dual-mode pointing lock -> quality-gated offline/cloud recognition -> preemptible TTS).
2. **6 Decoupled KMP Business Modules (`commonMain` — ZERO cross-feature dependencies)**:
   - `:feature:input` — `DefaultSensorInputNormalizer` (velocity estimation, `worldEpoch` reset, stale-mesh health downgrade).
   - `:feature:obstacle` — `DefaultObstaclePerceptionEngine` (swept-body risk, Fail-Closed `RiskLevel.UNKNOWN` when tracking lost/unscanned).
   - `:feature:enhancement` — `DefaultEnhancementPlanner` (`MeshSurfacePolicy`, `PlanarTargetHighlight`, `HighlightBox`, `PointingReticle`, plus independent `planLightGrid` `5×3` sector luminance mapping with mandatory clear on `TrackingHealth.LOST`).
   - `:feature:pointing` — `DefaultPointingLocatorEngine` (bare-hand 400 ms dwell + pinch OCR vs instant controller Trigger/Grip & iPad touch ray).
   - `:feature:recognition` — `DefaultRecognitionRouter` (image quality pre-gate, privacy policy filter, priority routing with automatic cloud-to-offline fallback).
   - `:feature:feedback` — `DefaultFeedbackArbiter` & `HapticPulsePlanner` (`CRITICAL` preemption, dual/single controller directional tactile pulses with anti-desensitization duty cycle).
3. **Shared Test Fakes & iOS Bridge (`commonMain` + `iosMain`)**:
   - `:testing:fakes` — `SimulatedRoomSensorInput` & `SyntheticSceneImageFactory`.
   - `:shared:ios-kit` — `IosAssistFacade` exporting `BlindAssistShared.framework` for iPadOS.
4. **Platform Adapters & Frontends**:
   - `:adapter:pico` — `PicoSensingAdapter` (`MeshTrackingManager` + `ControllerTrackingProvider` + `HandTrackingProvider`), `PicoEnhancementRenderer` (`MeshResource.loadFromMeshAnchor` Path B surface wireframes + `PolygonFillMode.LINE`), `AndroidAudioFeedbackAdapter` (`ObjectAudioComponent` 3D audio + `TextToSpeech` + haptic bridge), `PeripheralLedArrayTelemetryAdapter` (17-byte `0xA5` LED array packet encoder).
   - `:adapter:ai-android` — `MlKitOfflineChineseOcrBackend` (bundled offline Chinese OCR), `OfflineSceneObjectBackend`, `OpenAiCompatibleCloudVlmBackend`, `AndroidRenderedSimSensorInput`.
   - `:app` — PICO `DefaultStage(Mixed)` SpatialUI frontend ([Main.kt](app/src/main/java/com/example/picospatialstarter/p2026a1b2/Main.kt), [HomePage.kt](app/src/main/java/com/example/picospatialstarter/p2026a1b2/content/HomePage.kt)).
   - `iosApp/` — iPadOS SwiftUI + ARKit + Apple Vision + CoreHaptics frontend (`project.yml` XcodeGen).

## Mandatory Rules (For Codex & All Agents)
- **SpatialUI Only on PICO**: All 2D UI in `:app` must use PICO SpatialUI (`com.pico.spatial.ui.*`) wrapped in `PicoTheme` with `PicoTheme.colorScheme.*` and `PicoTheme.typography.*`. Material/Material3 is strictly forbidden.
- **Zero Platform Leakage**: Never import `android.*`, `com.pico.*`, `java.*`, `Bitmap`, or `Entity` inside any KMP `commonMain` source set.
- **Zero Cross-Feature Coupling**: The 6 `:feature:*` modules must never depend on each other; coordinate exclusively via `:core:orchestrator`.
- **Photosensitive Safety**: Ultra-low-vision `CRITICAL` light blocks and external LED packets must only pulse in the safe `2–4 Hz` band (`3 Hz` default), never `10–25 Hz`.
- **Open-Source Privacy Hygiene**: Never commit `local.properties`, `.pico-env.json`, `secrets.properties`, API keys, or host usernames/paths.

## Build, Test & Emulator Commands
```powershell
# Run all KMP JVM unit tests + Android unit tests + build PICO Debug APK
.\gradlew.bat jvmTest testDebugUnitTest assembleDebug

# Launch PICO Emulator (6.3.1), install & launch prototype
pico-cli.cmd emulator start --avd PicoSpatial_AVD
pico-cli.cmd app install app\build\outputs\apk\debug\app-debug.apk --device emulator-5554
pico-cli.cmd app launch com.example.picospatialstarter.p2026a1b2 --device emulator-5554
pico-cli.cmd emulator stop --avd PicoSpatial_AVD
```
