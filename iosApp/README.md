# BlindAssistPad — iPadOS Verification & Companion App (KMP + ARKit + Vision)

`BlindAssistPad` reuses the exact same **Kotlin Multiplatform (`BlindAssistShared.framework`)** core and 6 business feature modules as the PICO Spatial MR headset app:
- `:core:contracts`, `:core:geometry` (`SpatialMath` + `VisualFrameProcessor` Sobel electronic magnifier & anti-hallucination quality gate), `:core:orchestrator`
- `:feature:input`, `:feature:obstacle`, `:feature:enhancement` (3D contours + planar highlights + **`5×3` Ultra-Low-Vision Light-Perception Block Grid & 17-byte External LED Array protocol**), `:feature:pointing`, `:feature:recognition`, `:feature:feedback`
- `:testing:fakes` (`SimulatedRoomSensorInput`) + `:shared:ios-kit` (`IosAssistFacade`)

## Hardware Compatibility (All iPads Supported)
- **iPad Pro (with LiDAR)**: Uses real-time `ARMeshAnchor` 3D scene reconstruction + `ARPlaneAnchor` + `VNDetectHumanHandPoseRequest` bare-hand index-finger pointing & thumb-index pinch OCR.
- **Standard iPad / iPad Air / iPad mini (without LiDAR)**: Automatically falls back to `ARPlaneAnchor` vertical/horizontal obstacle detection + Vision bare-hand tracking + direct **Screen Tap-to-Identify / Tap-to-OCR (`TOUCH_RAY`)**, plus full **Simulated Indoor Room Mode**.

## Option A — Build & Run Locally on macOS (Xcode 15.4+)
```bash
# 1. From repository root: compile the KMP static frameworks
./gradlew :shared:ios-kit:linkDebugFrameworkIosArm64 \
          :shared:ios-kit:linkDebugFrameworkIosSimulatorArm64

# 2. Generate BlindAssistPad.xcodeproj via XcodeGen
brew install xcodegen
cd iosApp
xcodegen generate

# 3. Open in Xcode, select your Apple ID Signing Team, and run on your iPad
open BlindAssistPad.xcodeproj
```

## Option B — Build from Windows via GitHub Actions Cloud macOS Runner
Because Apple restricts iOS ARM64 SDK linking and code signing on Windows hosts, [ci-multiplatform.yml](../.github/workflows/ci-multiplatform.yml) runs on `macos-14` automatically:
1. Push to a private or public GitHub repository (or trigger **Workflow Dispatch**).
2. Download the `ipados-blind-assist-artifacts` bundle (`BlindAssistPad.app` + `BlindAssistPad.xcodeproj` + `BlindAssistShared.framework`).
3. Install `BlindAssistPad.app` onto your physical iPad using free Apple ID sideloading tools on Windows (**Sideloadly** or **AltServer**), or sign via Xcode / TestFlight.
