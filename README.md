# Spatial Blind & Multi-Tier Low-Vision Assist System (PICO MR + iPadOS KMP)

An open-source, modular **Mixed-Reality Blind Guidance & Low-Vision Visual Enhancement System** built on **Kotlin Multiplatform (KMP)**, targeting **PICO Spatial SDK 6.3 (`DefaultStage` Mixed Reality)** and **iPadOS 17+ (`SwiftUI + ARKit + Apple Vision`)** from a single shared pure-Kotlin domain core.

## Core Capabilities

1. **Walking Obstacle Perception, Raw Z-Depth 3D Clustering & Multi-Modal Guidance**
   - 3D swept-body clearance, azimuth (`SpatialMath`), **pure-KMP 3D pinhole Z-Depth back-projection & connected-component obstacle/pedestrian clustering (`DepthSpaceProjector`, zero pre-baked mesh dependency, wired to live `ARFrame.sceneDepth` LiDAR on iPadOS and `.depth` streams on PICO)**, relative-velocity **Closest-Point-of-Approach (`CPA`) / `TTC` dynamic crowd filtering** (suppressing false alarms on receding same-direction and safe lateral passersby while promoting collision-course oncoming walkers early to `CRITICAL`), and Fail-Closed `UNKNOWN` on tracking loss.
   - **3D Positional 4-Tier Harmonic Radar Audio & Terse Telegraph TTS**: PICO `ObjectAudioComponent` (`DistanceAttenuationMode.INVERSE_SQUARED`) + iOS `AVAudioEngine` stereo-panned warm marimba harmonic cues quantized across 4 safe mid-band musical tiers (`440 / 587 / 784 / 1046 Hz` with `0.12 m` hysteresis, `< 0.8 m` double-pip cadence, stationary silence, and `-9 dB` TTS ducking) + 3–6 character telegraph-style Chinese TTS (`< 0.8 s` walking callouts, while preserving full verbatim OCR readout).
   - **Directional Controller Haptics (`HapticPulsePlanner`)**: Dual-controller left/right/both spatial vibration pulses (`LocalHandControllerHaptic` on PICO; `CoreHaptics` on iPad) + single-controller cane-friendly cadence encoding with anti-desensitization duty cycle.

2. **Three-Track Low-Vision MR Visual Enhancement**
   - **Track 1 — True 3D Surface & Obstacle Contours (Path B)**: Real-world spatial mesh wireframes (`MeshResource.loadFromMeshAnchor` + `PolygonFillMode.LINE` on PICO; `ARMeshAnchor` / `ARPlaneAnchor` on iPad) with automatic floor/ceiling filtering and instant hide-all on tracking loss.
   - **Track 2 — Planar Target Framing & Anti-Nausea Localized Electronic Magnifier**: High-contrast 3D borders around flat visual targets (exit signs, screens, medicine labels) + localized **3×3 Sobel edge-enhanced viewport** (`VisualFrameProcessor.renderEdgeEnhancedMagnifier`, strictly localized to prevent vestibular motion sickness).
   - **Track 3 — Ultra-Low-Vision `5×3` Light-Perception Block Matrix & External LED Array Port**: Dedicated optional mode for users with only faint light perception who cannot resolve thin contours. Maps hazards into 5 horizontal azimuth sectors × 3 vertical elevation bands (`Overhead`, `Torso`, `Ground/Drop-off`) with zero light bleed on safe sectors, steady luminance on `WARN`, and **safe `3 Hz` slow pulsing** on `CRITICAL` (strictly avoiding `10–25 Hz` photosensitive strobe frequencies). Synchronously drives both on-screen blocks and a 17-byte `0xA5` binary protocol via `PeripheralLightArrayPort` for future BLE/USB-Serial external LED array visors.

3. **Dual-Mode Pointing Object Identification & Offline/Cloud Chinese OCR**
   - Seamless switching between **6DoF Controller Ray** (`Trigger` = instant identify, `Grip` = instant OCR), **Bare-Hand Finger Tracking** (400 ms dwell lock + thumb-index pinch = OCR), and **iPad Touch Ray** (`TOUCH_RAY`).
   - **Anti-Hallucination Image Quality Gate (`VisualFrameProcessor.assessQuality`)**: Rejects over-exposed glare, dark, or motion-blurred crops with actionable voice guidance before invoking AI/OCR.
   - **100% Offline Bundled OCR + Optional Cloud VLM Fallback**: Bundled Google ML Kit Chinese OCR (`com.google.mlkit:text-recognition-chinese`) on PICO/Android and Apple `Vision` (`VNRecognizeTextRequest` `zh-Hans`/`en-US`) on iPadOS, plus pluggable OpenAI-compatible Multimodal Cloud VLM (`HYBRID_CLOUD` mode, uploading only cropped ROIs and automatically falling back to offline engines when unconfigured or offline).

4. **Real-Time 2D Traffic-Light, Sign & Metric Distance Recognition + Blender Cycles Photorealistic Verification**
   - Pure-KMP `Salient2DSceneAnalyzer` (`< 1 ms` per `480×360` RGBA frame, hardened against pharmacy green LED crosses, cluttered restaurant signage, hanging lanterns, vehicle brake taillights, wet-road specular reflections, tree canopies, and pedestrian clothing) + `DepthSpaceProjector.enrichDetectionsWithDistance` measuring live 3D metric distance to every detected traffic light, crosswalk, caution board, and exit sign (`MAE ≈ 0.10–0.12 m`).
   - Bundled 100% offline 2D neural object classification on both platforms (`MlKitOffline2DObjectBackend` via `com.google.mlkit:image-labeling` MobileNet on PICO/Android; `VNClassifyImageRequest` with Chinese semantic mapping on iPadOS) identifying everyday 2D objects (chairs, desks/tables, vehicles/cars, bicycles, doors, stairs, screens, bottles/cups) with zero network or GMS dependency.
   - Eight bundled `.mp4` test videos — highlighted by **Blender 5.0.1 (`bpy`) Cycles path-traced real-street-photo scenes paired with raw noisy `80×60` millimeter Z-Depth streams** (`scene7_blender_photoreal_street.{mp4,depth}` & `scene8_blender_photoreal_crowd.{mp4,depth}`, running with `meshSnapshot = null` so 100% of 3D obstacles, moving pedestrians, and sign distances are computed live from sensor data) alongside `scene1`–`scene6` on both PICO (`RenderedVideoSceneSensorInput`) and iPadOS (`IOSRenderedVideoSceneAdapter`).

5. **Translucent Passthrough-First 3-State UI & Severe Low-Vision 88% Dark Isolation**
   - **State 1 (`TESTER_TRANSLUCENT`)**: Frosted translucent bottom AR-HUD + detachable right 3-tab testing sub-panel (true-color RGB + 2D sign/ROI overlay vs 3×3 Sobel magnifier, AMap companion pairing, 3D video switcher).
   - **State 2 (`LOW_VISION_CONTOUR`)**: Automatically collapses all side testing panels so 90%+ of the field remains unobstructed for 3D obstacle contours and floating target callout cards.
   - **State 3 (`SEVERE_DARK_ISOLATION`)**: Collapses side panels and darkens the background by `88%` (`70%–96%` adjustable `BackgroundDimmerDome` / dark camera curtain) to eliminate bright wall/window glare while rendering foreground obstacles as solid self-luminous high-contrast volumes with pure-white rims.

6. **Scheme A Phone Companion Walking Navigation (AMap / 高德开放平台) & Acoustic Anti-Clutter Policy**
   - Zero-install LAN mobile browser companion (`http://<headset-ip>:8765`, `AmapCompanionNavigationGateway`) + iPadOS `IOSNavigationAdapter` supporting AMap Web Service POI/Walking Direction (`WGS-84 -> GCJ-02` alignment), automatic OSRM / Apple MapKit zero-key fallback, and 1-tap indoor simulated walking replay.
   - **Strict Acoustic Hygiene (`QUIET_EDGE_ONLY`)**: Unchanged traffic signals announce once per state transition, while stationary obstacles suppress repeats for extended quiet intervals (`>= 18 s` on `WARN`, `>= 6.5 s` on stationary `CRITICAL`); `WARN` radar beeps mute automatically when controller haptics are active or while TTS speech is playing; macro-navigation speaks only at discrete `Start / 30m / 10m / Arrived` milestones and suspends when GPS accuracy degrades (`> 22m`).

## Architecture & Strict Module Isolation

```text
├── core/
│   ├── contracts/      # KMP (commonMain): Spatial types, LightPerceptionGrid, 6 module ports, PeripheralLightArrayPort, NavigationPort
│   ├── geometry/       # KMP (commonMain): Right-handed 3D math + Sobel magnifier, ROI crop & image quality gate
│   └── orchestrator/   # KMP (commonMain): Dual-loop coordinator (Fast Safety Loop + Slow Single-Flight Semantic Loop)
├── feature/            # 6 Decoupled KMP Business Modules (ZERO cross-feature dependencies, ZERO platform imports)
│   ├── input/          # Velocity estimation, worldEpoch reset, stale-mesh downgrade
│   ├── obstacle/       # Swept-body clearance, TTC, Fail-Closed UNKNOWN on tracking loss
│   ├── enhancement/    # 3D mesh/box/planar DrawCommands + independent 5x3 LightPerceptionGrid planner
│   ├── pointing/       # Ray-AABB hit, bare-hand 400ms dwell vs instant controller/touch trigger
│   ├── recognition/    # Quality-gated, privacy-aware priority router with automatic cloud->offline fallback
│   └── feedback/       # CRITICAL audio preemption, cooldown dedup, directional HapticPulsePlanner
├── shared/ios-kit/     # Exports static BlindAssistShared.framework (IosAssistFacade) for iPadOS
├── testing/fakes/      # Deterministic SimulatedRoomSensorInput & synthetic frame fixtures
├── adapter/
│   ├── pico/           # PICO Spatial SDK 6.3 sensing, Path B mesh wireframe renderer, 3D ObjectAudio, 17-byte LED telemetry
│   └── ai-android/     # Offline ML Kit Chinese OCR, offline spatial-color object classifier, optional Cloud VLM
├── app/                # PICO Full Space DefaultStage(Mixed) SpatialUI frontend
└── iosApp/             # iPadOS 17+ SwiftUI + ARKit + Apple Vision + CoreHaptics application (XcodeGen)
```

## Privacy & Open-Source Security

- **Zero Tracked Secrets or Personal Paths**: `local.properties`, `.pico-env.json`, `secrets.properties`, `.env*`, and IDE/agent local files are git-ignored.
- **Optional Cloud VLM Configuration**:
  - Copy [secrets.properties.example](secrets.properties.example) to app-private storage (`files/secrets.properties`) on PICO or configure via the in-app **Cloud VLM Settings** sheet on iPadOS.
  - Without any API key, all obstacle perception, 3D/Sobel/Light-Block enhancements, and offline Chinese OCR work out of the box.

## Build & Verification

### PICO Spatial APK & KMP Unit Tests (Windows / macOS / Linux, JDK 21)
```bash
./gradlew jvmTest testDebugUnitTest assembleDebug
```

### Run on PICO Emulator (`6.3.1+`) or PICO 4 Ultra Headset
```bash
pico-cli emulator start --avd PicoSpatial_AVD
pico-cli emulator config set background livingroom_day
pico-cli app install app/build/outputs/apk/debug/app-debug.apk --device emulator-5554
pico-cli app launch com.example.picospatialstarter.p2026a1b2 --device emulator-5554
```

### iPadOS Build (`BlindAssistPad`)
See [iosApp/README.md](iosApp/README.md) for local macOS XcodeGen instructions or automated Windows-to-iPad builds via [.github/workflows/ci-multiplatform.yml](.github/workflows/ci-multiplatform.yml).

## License

Licensed under the [Apache License 2.0](LICENSE).
