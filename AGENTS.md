# PicoSpatialStarter — Cross-Platform MR Blind Guidance & Low-Vision Assist System

## Overview
- **Project Name**: `PicoSpatialStarter` & `BlindAssistPad` (MR Blind Guidance & Multi-Tier Low-Vision Assist System)
- **PICO Application ID**: `com.example.picospatialstarter.p2026a1b2` (demo identity; replace before store submission)
- **PICO Container & SDK**: Full Space **`DefaultStage` (`pico.spatial.stage.style = 1` Mixed)**, PICO Spatial SDK BOM `6.3.4`, Android API 35, Kotlin `2.1.20` + SpatialUI Compose
- **iPadOS Target**: `iosApp/` (`BlindAssistPad`, iPadOS 17.0+, SwiftUI + ARKit + Vision + CoreHaptics linking KMP static `BlindAssistShared.framework`)
- **Design Baseline**: Multiplatform 4-layer architecture (`11` KMP `commonMain` shared modules + PICO Android adapters/app + iPadOS Swift adapters/app) with strict module decoupling and zero personal/secret leakage.

## Multi-Module KMP Architecture & Strict Dependency Rules
1. **KMP Core Layer (`commonMain` — ZERO `android.*` / `com.pico.*` / `java.*` imports)**:
   - `:core:contracts` — Immutable spatial types (`Vec3`, `Pose`, `Ray`, `Roi`, `Stamp`, `DepthFrame` with `depthMillimeters` + `hfovDeg`/`vfovDeg`, `SensorFrame`, `Hazard`, `PointingTarget`, `CapturedImageFrame`, `LightPerceptionGrid`, `DrawCommand`, `FeedbackEvent`), 3-state viewer & acoustic profiles (`DisplayViewerMode`, `AcousticProfile`), 8-class 2D visual sign contracts (`VisualSignCategory`, `Salient2DDetection` with metric `estimatedDistanceM`), 6 module ports, `PeripheralLightArrayPort` (external `5×3` LED visor hardware port), and `NavigationPort` (`NavigationTelemetry`, `ManeuverType`).
   - `:core:geometry` — `SpatialMath` (right-handed `-Z` azimuth, ray-AABB hit, swept-body clearance, TTC, and 2D horizontal relative-velocity `CPA`/`TTC` crowd approach metrics), `DepthSpaceProjector` (IMU-compensated 3D pinhole Z-Depth back-projection, connected-component voxel obstacle/pedestrian clustering, and 2D ROI metric distance measurement), `VisualFrameProcessor` (`cropRoi`, anti-hallucination `assessQuality`, 3×3 Sobel `renderEdgeEnhancedMagnifier`), and `Salient2DSceneAnalyzer` (real-time `< 1 ms` 8-class 2D traffic signal, crosswalk, and public safety sign detector hardened against pharmacy green LED crosses, cluttered commercial signs, lanterns, vehicle brake taillights, wet-road reflections, tree canopies, and bright clothing).
   - `:core:orchestrator` — `BlindAssistOrchestrator` coordinating the Fast Safety Loop (mesh + Z-depth obstacle & crowd perception -> 3-state MR contours & 88% dark-isolation dome -> `5×3` light grid -> directional controller haptics -> quiet anti-clutter `HazardAudioPolicy` with 4-tier `440–1046 Hz` harmonic pitch/cadence radar, 3–6 char telegraph TTS, & multi-human corridor consolidation), Background ~3 Hz 2D Sign/Signal Watch (metric distance enrichment + terse edge-triggered announcements), Scheme A Walking Navigation milestone filter (`NavigationPrompts`), and Slow Semantic Loop (dual-mode pointing lock -> quality-gated offline/cloud recognition -> full verbatim OCR / terse object TTS).
2. **6 Decoupled KMP Business Modules (`commonMain` — ZERO cross-feature dependencies)**:
   - `:feature:input` — `DefaultSensorInputNormalizer` (velocity estimation, `worldEpoch` reset, stale-mesh health downgrade).
   - `:feature:obstacle` — `DefaultObstaclePerceptionEngine` (swept-body risk, raw `DepthFrame` persistent `"depth_trk_*"` cluster association, per-ID 3D EMA velocity & CPA/TTC crowd collision promotion vs receding/lateral passerby suppression, Fail-Closed `RiskLevel.UNKNOWN` when tracking lost/unscanned).
   - `:feature:enhancement` — `DefaultEnhancementPlanner` (`BackgroundDimmerDome` 88% dark isolation, solid `FILL` vs `LINE` `HighlightBox`, `MeshSurfacePolicy`, `PlanarTargetHighlight`, `PointingReticle`, plus independent `planLightGrid` `5×3` sector luminance mapping with mandatory clear on `TrackingHealth.LOST`).
   - `:feature:pointing` — `DefaultPointingLocatorEngine` (bare-hand 400 ms dwell + pinch OCR vs instant controller Trigger/Grip & iPad touch ray).
   - `:feature:recognition` — `DefaultRecognitionRouter` + `Visual2DSignRecognitionBackend` (image quality pre-gate, privacy policy filter, priority routing across Cloud VLM -> 2D Sign Detector -> Offline ML Kit / Vision OCR -> Spatial Object fallback).
   - `:feature:feedback` — `DefaultFeedbackArbiter` & `HapticPulsePlanner` (`CRITICAL` preemption, speech-active radar beep ducking, dual/single controller directional tactile pulses with anti-desensitization duty cycle).
3. **Shared Test Fakes & iOS Bridge (`commonMain` + `iosMain`)**:
   - `:testing:fakes` — `SimulatedRoomSensorInput` & `SyntheticSceneImageFactory`.
   - `:shared:ios-kit` — `IosAssistFacade` exporting `BlindAssistShared.framework` for iPadOS.
4. **Platform Adapters & Frontends**:
   - `:adapter:pico` — `PicoSensingAdapter` (`MeshTrackingManager` + `ControllerTrackingProvider` + `HandTrackingProvider`), `PicoEnhancementRenderer` (7 m `BackgroundDimmerDome` + solid `FILL` luminous volumes with pure-white rims + `MeshResource.loadFromMeshAnchor` Path B surface wireframes), `AndroidAudioFeedbackAdapter` (`ObjectAudioComponent` 3D audio + `TextToSpeech` + haptic bridge), `PeripheralLedArrayTelemetryAdapter` (17-byte `0xA5` LED array packet encoder).
   - `:adapter:ai-android` — `MlKitOfflineChineseOcrBackend` (bundled offline Chinese OCR), `MlKitOffline2DObjectBackend` (bundled MobileNet 2D neural object & scene classifier), `OfflineSceneObjectBackend`, `OpenAiCompatibleCloudVlmBackend`, `AmapCompanionNavigationGateway` (`:8765` token-authenticated LAN mobile companion + AMap Web walking route + OSRM fallback + simulated replay), `RenderedVideoSceneSensorInput` (Blender 5.0.1 Cycles photorealistic real-street `.mp4` + millimeter `.depth` Z-depth streams & 3D scene streams), `AndroidRenderedSimSensorInput`.
   - `:app` — PICO `DefaultStage(Mixed)` Scheme 2 Translucent 3-State SpatialUI frontend ([Main.kt](app/src/main/java/com/example/picospatialstarter/p2026a1b2/Main.kt), [HomePage.kt](app/src/main/java/com/example/picospatialstarter/p2026a1b2/content/HomePage.kt)).
   - `iosApp/` — iPadOS SwiftUI + ARKit (`ARFrame.sceneDepth` LiDAR -> `80×60` `DepthFrame`) + Apple Vision + CoreHaptics + `IOSNavigationAdapter` (AMap/MapKit) + `IOSRenderedVideoSceneAdapter` (`.mp4` + `.depth`) 3-State frontend (`project.yml` XcodeGen).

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
