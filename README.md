# 见晴 Solclair — 跨平台 MR 低视力视觉增强与无障碍导盲系统 (PICO + iPadOS KMP)

> PICO 新版默认进入弱视模式。停稳可自动放大门牌，指向或语音可直接识读。交互、权限、实测边界见[主动感知与原位读字](docs/PICO_ACTIVE_READING.md)。

**[简体中文](#中文说明) | [独立的中文文档 (README.zh-CN.md)](README.zh-CN.md) | [English](#english-documentation) | [iPadOS 编译与安装指南](iosApp/README.md)**

---

<a id="中文说明"></a>

## 中文说明

**见晴（Solclair）** 是一个基于 **Kotlin Multiplatform (KMP)** 构建的开源、模块化**混合现实（MR）低视力视觉增强与无障碍导盲系统**。通过单一纯 Kotlin 共享业务核心（`11` 个跨平台模块），同时驱动 **PICO Spatial SDK 6.3（`DefaultStage` 混合现实实景透视态）** 与 **iPadOS 17+（`SwiftUI + ARKit + LiDAR + Apple Vision`）** 双端应用，并保留零核心改动扩展至开放透视相机硬件（如 Meta Horizon OS）的适配器隔离架构。

### 核心能力概览
1. **行进间三维避障、原始 Z-Depth 深度点云聚类与多模态引导**
   - 纯 KMP 针孔毫米级 Z-Depth 三维反投影与连通域障碍物/行人聚类（`DepthSpaceProjector`，打通 iPad Pro `ARFrame.sceneDepth` LiDAR 与 PICO 深度流，零预置空间网格依赖），结合跨帧相对速度 **`CPA` / `TTC` 人群碰撞过滤**（自动抑制同向渐远与侧道安全擦肩行人误警，仅对迎面碰撞行人提前预警）及定位丢失 Fail-Closed 保护。
   - **4 档中频泛音 3D 雷达提示音 + 3–6 字极简电报体 TTS**：在安全中频段（`440 / 587 / 784 / 1046 Hz` 四度音阶）随距离靠近逐档升调并加快脉冲节拍（`< 0.8 m` 双短音，含 `0.12 m` 迟滞防抖、停步自动消音与 TTS 播报期 `-9 dB` 压低避让）；行进语音统一精简至 `3–6` 字（时长随语速调整，如 `"红灯停，5米"`、`"前1米，来人"`、`"人多，靠右"`），同时支持双/单手柄空间方位震动编码。
2. **默认弱视能见度优先模式、三维立体包围体与临床眼科精准增强**
   - **默认弱视泡沫模式 + 三维云壳与脚底光环**：启动默认进入 `弱视泡沫`（系统 UI 采用 `>15:1` 高对比抗眩光设计），自动压暗 `75%` 背景干扰，将障碍与行人渲染为深度轮廓贴合的**三维晶雾云壳**，并对步入 2 米内或趋近目标绘制随接近速度增强的脚底关注光环；**重度压黑**提供 `95%` 暗场隔离与 `75%` 去饱和衬底及 `3 Hz` 安全慢呼吸微光翼；**健全视界** `1:1` 呈现光学水滴液态玻璃胶囊界面与**三维立体八顶点透视角框 + 激光测距准星**。
   - **六大临床低视力能力**：① **5 套科尔纳定律（Köllner's Rule）高对比冗余配色**（黑底纯黄 `#FFFF00`、黑底纯白、黑底荧光绿、白底纯黑、深蓝底黄，只编码 2 级风险并绑定双外框与 `3 Hz` 安全慢脉冲三重冗余）；② **3 类病因亚型适配**（对比敏感度下降/白内障去眩光强轮廓、黄斑变性 AMD 偏心视网膜偏移映射、青光眼/RP 管状视野 `0.42x` 广角中心微缩窗）；③ **双焦点（Bioptic）2x/4x/6x 自适应二值化反色悬浮放大窗**（步行速度 `> 0.55 m/s` 自动暂收防前庭眼动冲突眩晕）；④ **深度图二阶逆深度突变 3D 物理边缘提取**（零平面地砖/地毯噪点）；⑤ **端侧语义寻物降噪**（找楼梯/出口/红绿灯/斑马线/行人/路障）；⑥ **明眼开发者临床视障视觉仿真层**（黄斑暗斑、管状视野、白内障雾化吸蓝、全色盲畏光）。
   - **地面可通行安全区染色与三维斜纹高差坡道警示**：基于三维深度点云实时投影半透明翡翠绿可通行安全走廊，并在路沿、台阶及高度突变处绘制三维透视斜纹琥珀色高差警示带。
3. **系统级语音、零瞄准双手捏合盲操选单与智能屏幕峰值亮度**
   - **优先调用系统能力**：菜单收起时，**单手捏合**或按手柄 `A / X` 键直接调用系统语音识别/头显系统语音助手（音量使用机身物理音量键；弱视暗底默认 100% 屏幕峰值亮度，白底纯黑、防眩柔光与健全模式自动恢复系统舒适亮度，全盲模式低亮省电）。
   - **零瞄准双手捏合选单**：站立时**双手同时捏合**（或按手柄 `B / Y` 键）盲呼出/收起选单并即时语音播报；**捏合左右移动**（或摇杆左右）切换项目并播报，**捏合上下滑动**（或摇杆上下）调节模式、避障灵敏度（`1.3 m / 2.0 m / 2.8 m`）、压暗与防眩（`70%–95%` + 防眩柔光）、配色、放大倍数与语速（`50%–200%`），**单指原地短捏**（或扣扳机）确认。iPad 端同步支持双指轻点选单（全屏左右划切项、上下划调档、轻点确认）、ARKit 双手捏合、VoiceOver「障碍物 / 参数调节」双转子与 Siri 快捷指令。详见[手势与语速](docs/PICO_ACTIVE_READING.md)和 [Vibe Lab 静态素材](docs/VIBELAB_CN.md)。
4. **双模指向识物与离线/云端中文 OCR 朗读**
   - 支持手柄射线、裸手食指 `400 ms` 驻留识读、捏合唤起语音、iPad 屏幕点选；前置防幻觉画质门控（拦截反光/过暗/模糊）；内置 100% 离线中文 OCR（ML Kit / Apple Vision）与离线 2D 神经网络日常物体识别，可选接入 OpenAI 兼容多模态云端 VLM（无网自动回退本地，读字模式完整保留原文）。
5. **实时 2D 红绿灯/公共标识米制测距识别 + Blender Cycles 真实街景验证 + 手机高德步行伴侣**
   - `< 1 ms` 实时检测红/黄/绿灯、横/纵向斑马线、安全出口、无障碍、禁行与施工警示并融合深度图测距（`MAE ≈ 0.10–0.12 m`），针对药房绿十字、餐饮招牌、机动车双红刹车灯、积水倒影与行人衣物专项抗干扰硬化；内置 **Blender 5.0.1 Cycles** 物理光追真实街景视频与毫米级 `.depth` 传感器流；支持局域网手机浏览器高德步行导航伴侣（`:8765`）。

### 快速编译与 iOS 云端打包指南
- **PICO Spatial APK 与单元测试（Windows / macOS / Linux，JDK 21）**：
  ```bash
  ./gradlew jvmTest testDebugUnitTest assembleDebug
  ```
- **iOS / iPadOS（`Solclair`）如何编译与安装到真机 iPad**：
  1. 推送和拉取请求默认只运行 PICO 和共享测试，产物为 `Solclair-pico-debug-apk`。需要 iPad 云端构建时，在 [GitHub Actions](https://github.com/visest/Solclair/actions/workflows/ci-multiplatform.yml) 的 **Solclair Multiplatform CI** 中选择 **Run workflow**，勾选 `build_ipad` 并留空 `preview_run_id`。构建成功后下载 `Solclair-ipados-unsigned-ipa`。
  2. **在 Windows 上签名刷入 iPad**：从 GitHub Actions 运行页面的 **Artifacts** 下载 `Solclair-ipados-unsigned-ipa`（解压得到 `Solclair-ipados-unsigned.ipa`），在 Windows 上使用 **Sideloadly**（配合普通免费 Apple ID 与 USB 数据线）即可一键重签名并安装到真机 iPad。
  3. **在 Mac 上本地编译**：若有 Mac 电脑，直接按 [iosApp/README.md](iosApp/README.md) 执行 `xcodegen generate` 后用 Xcode 打开 `Solclair.xcodeproj` 连接 iPad 运行即可。

---

<a id="english-documentation"></a>

## English Documentation

An open-source, modular **Mixed-Reality Blind Guidance & Low-Vision Visual Enhancement System** built on **Kotlin Multiplatform (KMP)**, targeting **PICO Spatial SDK 6.3 (`DefaultStage` Mixed Reality)** and **iPadOS 17+ (`SwiftUI + ARKit + Apple Vision`)** from a single shared pure-Kotlin domain core.

### Core Capabilities

1. **Walking Obstacle Perception, Raw Z-Depth 3D Clustering & Multi-Modal Guidance**
   - 3D swept-body clearance, azimuth (`SpatialMath`), **pure-KMP 3D pinhole Z-Depth back-projection & connected-component obstacle/pedestrian clustering (`DepthSpaceProjector`, zero pre-baked mesh dependency, wired to live `ARFrame.sceneDepth` LiDAR on iPadOS and `.depth` streams on PICO)**, relative-velocity **Closest-Point-of-Approach (`CPA`) / `TTC` dynamic crowd filtering**, and Fail-Closed `UNKNOWN` on tracking loss.
   - **3D Positional 4-Tier Harmonic Radar Audio & Terse Telegraph TTS**: PICO `ObjectAudioComponent` (`DistanceAttenuationMode.INVERSE_SQUARED`) + iOS `AVAudioEngine` stereo-panned warm marimba harmonic cues quantized across 4 safe mid-band musical tiers (`440 / 587 / 784 / 1046 Hz` with `0.12 m` hysteresis, `< 0.8 m` double-pip cadence, stationary silence, and `-9 dB` TTS ducking) + 3–6 character telegraph-style Chinese TTS (adjustable speaking rate for short walking prompts and full OCR readouts).
   - **Directional Controller Haptics (`HapticPulsePlanner`)**: Dual-controller left/right/both spatial vibration pulses (`LocalHandControllerHaptic` on PICO; `CoreHaptics` on iPad) + single-controller cane-friendly cadence encoding with anti-desensitization duty cycle.

2. **Three-Track Low-Vision MR Visual Enhancement**
   - **Track 1 — True 3D Surface & Obstacle Contours (Path B)**: (Sighted and blind tiers on headset hardware; the low-vision and severe-dark tiers hide the mesh and highlight only the obstacles that matter.) Real-world spatial mesh wireframes (`MeshResource.loadFromMeshAnchor` + `PolygonFillMode.LINE` on PICO; `ARMeshAnchor` / `ARPlaneAnchor` on iPad) with automatic floor/ceiling filtering and instant hide-all on tracking loss.
   - **Track 2 — Planar Target Framing & Anti-Nausea Localized Electronic Magnifier**: High-contrast 3D borders around flat visual targets + localized **3×3 Sobel edge-enhanced viewport** (`VisualFrameProcessor.renderEdgeEnhancedMagnifier`).
   - **Track 3 — Ultra-Low-Vision `5×3` Light-Perception Block Matrix & External LED Array Port**: Maps hazards into 5 horizontal azimuth sectors × 3 vertical elevation bands with zero light bleed on safe sectors, steady luminance on `WARN`, and **safe `3 Hz` slow pulsing** on `CRITICAL` (never `10–25 Hz`), driving both on-screen blocks and a 17-byte `0xA5` binary protocol (`PeripheralLightArrayPort`).

3. **Dual-Mode Pointing Object Identification & Offline/Cloud Chinese OCR**
   - Supports **6DoF Controller Ray**, **Bare-Hand Finger Tracking** (`400 ms` dwell to inspect, short pinch for speech on PICO), and **iPad Touch Ray** (`TOUCH_RAY`), gated by `VisualFrameProcessor.assessQuality`.
   - **100% Offline Bundled OCR + Optional Cloud VLM Fallback**: Bundled Google ML Kit Chinese OCR on PICO/Android and Apple `Vision` on iPadOS, plus optional OpenAI-compatible Multimodal Cloud VLM (`HYBRID_CLOUD`, uploading only cropped ROIs).

4. **Real-Time 2D Traffic-Light, Sign & Metric Distance Recognition + Blender Cycles Photorealistic Verification**
   - Pure-KMP `Salient2DSceneAnalyzer` (`< 1 ms` per `480×360` RGBA frame) + `DepthSpaceProjector.enrichDetectionsWithDistance` measuring live 3D metric distance (`MAE ≈ 0.10–0.12 m`) to traffic lights, crosswalks, caution boards, and exit signs, hardened against urban commercial clutter, brake taillights, and wet-road glare.
   - Bundled offline 2D neural object classification (`MlKitOffline2DObjectBackend` MobileNet on PICO/Android; `VNClassifyImageRequest` on iPadOS) + 8 bundled test streams including **Blender 5.0.1 (`bpy`) Cycles** photorealistic street & crowd `.mp4` + noisy millimeter `.depth` sensor streams.

5. **Default Low-Vision Clinical Suite, True 3D Stereoscopic Cuboids & Hands-Free `"见晴"` Voice Control**
   - **4-Tier Visual & Acoustic Modes (Default `Low-Vision Foam`)**: **Low-Vision Foam (`弱视泡沫`, default)** with visibility-first high-contrast UI (`>15:1`), `75%` background darkening, **depth-traced 3D frosted cloud shells + closing-speed attention footprints**, 5 Köllner's Rule CVD-safe clinical palettes (`3 Hz` safe slow pulse triple redundancy), 3 etiology subtypes (Contrast/Cataract, AMD PRL eccentric shift, Glaucoma `0.42x` wide-angle minification keyhole), floating Bioptic `2x/4x/6x` adaptive-binarized reader with `> 0.55 m/s` VOR vertigo suppression, depth-discontinuity 3D physical edges, and semantic target-only denoising; **Sighted (`健全视界`)** with 1:1 Apple Optical Water-Droplet Liquid Glass, **8-vertex 3D stereoscopic corner-bracket cuboids**, walkable teal safe corridor, 3D chevron curb ramp, laser rangefinder reticle, and developer vision-impairment simulation; **Severe Dark (`重度压黑`)** with `95%` dark & desaturated isolation; **Totally Blind (`全盲听触`)** with 4-tier harmonic sonar and dual-controller haptics.
   - **System-native speech, zero-aiming two-hand pinch menu & smart peak brightness**: With the menu closed, a single-hand pinch (or PICO `A / X`) invokes OS speech recognition / system voice assistant (`Activity.showAssist`), hardware volume buttons control audio volume directly, and Low-Vision dark modes default to 100% peak headset display brightness (restoring system brightness on light backdrops, anti-glare soft preset, or Sighted mode). While standing, a **simultaneous two-hand pinch** (or PICO `B / Y`) summons or dismisses the spoken eyes-free rotor anywhere in 3D space: pinched horizontal movement (or thumbstick Left/Right) steps categories with voice readout, pinched vertical slide (or thumbstick Up/Down) adjusts mode, obstacle sensitivity (`1.3 / 2.0 / 2.8 m`), dimming & anti-glare (`70%–95%`), clinical palette, Bioptic zoom, and speaking rate (`50%–200%`), and a single-pinch tap (or Trigger) confirms. On iPadOS, supports two-finger tap eyes-free full-screen swipe rotor, ARKit two-hand pinch, VoiceOver `"障碍物"` & `"参数调节"` Rotors, Magic Tap, Escape, and Siri App Intents.
   - Zero-install LAN mobile browser companion (`http://<headset-ip>:8765`, `AmapCompanionNavigationGateway`) + iPadOS `IOSNavigationAdapter` (AMap / OSRM / Apple MapKit + voice-triggered route launch).

### Architecture & Module Isolation

```text
├── core/               # KMP (commonMain): contracts, geometry (3D math, Z-depth clustering, 2D signs), orchestrator
├── feature/            # 6 Decoupled KMP Business Modules (input, obstacle, enhancement, pointing, recognition, feedback)
├── shared/ios-kit/     # Exports static BlindAssistShared.framework (IosAssistFacade) for iPadOS
├── testing/fakes/      # Deterministic SimulatedRoomSensorInput & synthetic frame fixtures
├── adapter/            # PICO Spatial SDK 6.3 (:adapter:pico) & Offline AI / AMap / Blender streams (:adapter:ai-android)
├── app/                # PICO Full Space DefaultStage(Mixed) SpatialUI frontend
└── iosApp/             # iPadOS 17+ SwiftUI + ARKit (LiDAR) + Apple Vision + CoreHaptics application (XcodeGen)
```

### Build & Verification

```bash
# PICO Spatial APK & KMP Unit Tests (JDK 21)
./gradlew jvmTest testDebugUnitTest assembleDebug

# Run on PICO Emulator (6.3.1+) or PICO 4 Ultra Headset
pico-cli emulator start --avd PicoSpatial_AVD
pico-cli app install app/build/outputs/apk/debug/Solclair-pico-debug.apk --device emulator-5554
pico-cli app launch com.visest.solclair --device emulator-5554
```

For **iPadOS (`Solclair`)** cloud `.ipa` builds on GitHub Actions and Windows sideloading / macOS Xcode instructions, see [iosApp/README.md](iosApp/README.md).

### License

Licensed under the [MIT License](LICENSE).
