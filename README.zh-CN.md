# 见晴 Solclair — 跨平台 MR 低视力视觉增强与无障碍导盲系统 (PICO + iPadOS KMP)

> PICO 新版默认进入弱视模式。停稳可自动放大门牌，指向或语音可直接识读。交互、权限、实测边界见[主动感知与原位读字](docs/PICO_ACTIVE_READING.md)。

**[简体中文](README.zh-CN.md)** | **[English](README.md#english-documentation)** | **[iPadOS 编译与真机安装指南](iosApp/README.md)**

基于 **Kotlin Multiplatform (KMP)** 构建的开源、模块化**混合现实（MR）导盲与弱视视觉增强系统**。一套零平台耦合的纯 Kotlin 核心业务逻辑同时驱动 **PICO Spatial SDK 6.3（`DefaultStage` 混合现实透视态）** 与 **iPadOS 17+（`SwiftUI + ARKit + LiDAR + Apple Vision`）** 双端应用。

---

## 核心功能

1. **行进间三维避障、原始 Z-Depth 点云聚类与多模态引导**
   - 三维人体包络净空解算（`SpatialMath`）、**纯 KMP 针孔毫米级 Z-Depth 三维反投影与连通域障碍物/行人聚类（`DepthSpaceProjector`，无需预置空间网格，已打通 iPad Pro `ARFrame.sceneDepth` LiDAR 与 PICO 深度流）**、跨帧相对速度 **`CPA`（最近会遇距离）/ `TTC` 动态人群碰撞过滤**（自动抑制同向渐远与安全侧道擦肩行人的无效误报，仅对进入碰撞走廊的迎面/横切行人提前升级 `CRITICAL`），以及追踪丢失时的 Fail-Closed 安全降级。
   - **4 档中频泛音 3D 雷达提示音 + 3–6 字极简电报体 TTS**：PICO `ObjectAudioComponent`（平方反比空间衰减）与 iPadOS `AVAudioEngine` 立体声方位声像同步合成柔和木琴泛音，在 `440 / 587 / 784 / 1046 Hz` 四度音阶内随距离靠近逐档升调并加快节拍（`< 0.8 m` 切换双短音，带 `0.12 m` 后退迟滞防抖、停步自动消音、以及语音播报期间 `-9 dB` 自动压低避让）；所有行进态语音均压缩至 `3–6` 字（时长随语速调整，如 `"红灯停，5米"`、`"前1米，来人"`、`"人多，靠右"`）。
   - **方向编码手柄/机身震动（`HapticPulsePlanner`）**：双手柄左/右/双侧空间方位脉冲（PICO `LocalHandControllerHaptic` / iPad `CoreHaptics`）与单手持盲杖模式快慢节拍编码，内置占空比防触觉钝化保护。

2. **三轨制弱视 MR 视觉增强**
   - **轨道 1 — 真实三维环境与障碍物轮廓叠加（路径 B）**：（头显实机的健全与全盲模式显示；弱视和压黑模式隐藏网格，只突出真正需要注意的障碍。）直接挂载物理空间重建网格线框（PICO `MeshResource.loadFromMeshAnchor` + `PolygonFillMode.LINE`；iPad `ARMeshAnchor` / `ARPlaneAnchor`），自动剔除地面与天花板，定位丢失时 `0 ms` 瞬时清空防误导。
   - **轨道 2 — 平面目标框定与防眩晕局部电子放大镜**：对出口标识、屏幕、药盒标签生成高对比三维边框，并提供**局部 `3×3` Sobel 边缘强化放大视窗**（`VisualFrameProcessor.renderEdgeEnhancedMagnifier`，严格限制为局部视窗以防全屏边缘滤波诱发前庭眩晕）。
   - **轨道 3 — 极重度弱视 `5×3` 微光感知区块矩阵与外接 LED 阵列协议**：专为仅有微弱光感、无法分辨细线条的重度弱视人群设计。将前方空间映射为水平 5 扇区 × 垂直 3 高度层（头顶防撞、躯干通道、地面台阶），安全区全黑零漏光，`WARN` 恒亮，**`CRITICAL` 采用 `3 Hz` 安全慢脉冲**（严禁 `10–25 Hz` 光敏危险频段），同步输出 17 字节 `0xA5` 二进制帧（`PeripheralLightArrayPort`）供后续外接 BLE/串口 LED 导盲眼镜扩展。

3. **双模指向识物与离线/云端中文 OCR 文字朗读**
   - 无缝兼容 **6DoF 手柄射线**（扳机键瞬时识物、侧握键瞬时读字）、**裸手食指追踪**（`400 ms` 驻留锁定，PICO 短捏唤起见晴）与 **iPad 屏幕点选射线（`TOUCH_RAY`）**。
   - **防幻觉画质前置门控（`VisualFrameProcessor.assessQuality`）**：在调用 AI/OCR 前自动拦截强反光、过暗与运动模糊裁剪图，给出极简姿态纠正语音。
   - **100% 离线内置中文 OCR + 可选云端多模态大模型增强**：PICO/Android 内置 Google ML Kit 离线中文识别（`com.google.mlkit:text-recognition-chinese`），iPadOS 调用原生 Apple `Vision`（`zh-Hans`/`en-US`），支持可选接入 OpenAI 兼容多模态 VLM（`HYBRID_CLOUD` 模式仅上传局部 ROI 裁剪图，无网或未配密钥时自动无感回退本地离线引擎）；主动读字模式完整保留识别原文不截断。

4. **实时 2D 红绿灯/标识与米制测距识别 + Blender Cycles 真实街景验证**
   - 纯 KMP `Salient2DSceneAnalyzer`（`480×360` 单帧 `< 1 ms`）在后台 `~3 Hz` 巡检与主动指向中实时识别 8 类关键目标（红/黄/绿交通信号灯、横向与纵向阶梯斑马线、安全出口、无障碍通道、禁止通行、施工安全警示），针对药房绿十字灯箱、红黄餐饮招牌、红灯笼、机动车双红刹车尾灯、湿滑路面积水倒影、行道树冠与行人撞色衣物做专项抗干扰硬化，并由 `DepthSpaceProjector` 实时回算标识三维米制距离（红绿灯/安全出口测距 `MAE ≈ 0.10–0.12 m`）。
   - 双端内置离线 2D 神经网络日常物体分类（PICO/Android 端 `MlKitOffline2DObjectBackend` MobileNet；iPadOS 端 `VNClassifyImageRequest`），无需联网即可识别桌椅、门扇、楼梯、车辆、自行车、屏幕、水杯等日常实体。
   - 内置 9 个测试场景。PICO 模拟器和 iPad 回放默认进入自建的「林荫路口」，可切换到「门牌与行人」。这两个场景均使用 Blender 模型渲染的彩色帧和同步的 `80×60` 毫米深度，运行时计算障碍物轮廓与距离。PICO 真机正常启动仍读取设备传感器。

5. **默认弱视能见度优先模式、三维立体包围体、六大临床眼科增强与 1:1 光学液态玻璃界面**
   - **双界面分层与三维云壳**：启动默认进入 **`弱视泡沫`**（系统 UI 以能见度为先，采用高不透明度抗眩光深色底与 `>15:1` 临床高对比字重，前景障碍与行人渲染为深度轮廓贴合的**三维晶雾云壳**，对步入 2 米内或趋近目标绘制随接近速度增强的脚底关注光环）；切换至 **`健全视界`** 即 `1:1` 还原晶莹通透的水滴光学液态玻璃胶囊界面与**三维立体八顶点透视角框 + 激光测距准星**；保留 **`重度压黑`**（`95%` 暗场去饱和隔离 + `3 Hz` 微光翼）与 **`全盲听触`**（三维泛音声呐 + 双手柄触觉）。
   - **六大临床低视力能力**：① **5 套科尔纳定律（Köllner's Rule）高对比冗余配色**（黑底纯黄 `#FFFF00`、黑底纯白、黑底荧光绿、白底纯黑、深蓝底黄 + 双外框与 `3 Hz` 安全慢脉冲三重冗余，禁用多色物体分类卡与低亮度深蓝冷色）；② **3 类病因亚型策略**（对比度下降/白内障去眩光强轮廓、黄斑变性 AMD 偏心注视偏移、青光眼/RP 管状视野 `0.42x` 广角中心微缩窗）；③ **双焦点（Bioptic）2x/4x/6x 自适应二值化反色悬浮放大窗**（步速 `> 0.55 m/s` 自动暂收防前庭眩晕）；④ **环境深度二阶逆深度突变 3D 物理结构描边**（零地砖花纹噪点）；⑤ **端侧语义寻物降噪**（语音或一键找楼梯/出口/红绿灯/斑马线/行人/路障）；⑥ **明眼开发者临床视障视觉仿真层**（黄斑暗斑、管状视野、白内障雾化吸蓝、全色盲畏光）。
   - **可通行安全区与三维斜纹高差警示**：实时投影地面半透明翡翠绿安全通行走廊，并在路沿/台阶处绘制三维透视斜纹琥珀色高差警示坡道。

6. **系统级语音、零瞄准双手捏合盲操选单与智能屏幕峰值亮度**
   - **优先调用系统能力**：菜单收起时，**单手捏合**（短捏调用系统语音识别服务，长捏 0.9 秒或无内置识别服务时调起头显系统语音助手 `Activity.showAssist`，均不可用时自动播报前方路况）或按手柄 `A / X` 键即可语音操控；音量直接使用头显/iPad 物理音量键；弱视与重度压黑暗底模式默认开启 **100% 峰值屏幕亮度**以凸显三维高光云壳，切至白底纯黑、防眩柔光或健全模式时自动恢复系统舒适亮度（全盲模式自动降亮省电）。
   - **零瞄准双手捏合语音选单**：站立时**双手同时捏合**（或按手柄 `B / Y` 键）无需瞄准任何屏幕区域即可盲呼出/收起选单并语音播报；菜单打开后，**单手或双手捏合左右移动**（或左右推摇杆）切换选单并播报指认，**捏合上下滑动**（或上下推摇杆）直接调节**工作模式、避障灵敏度（1.3 m / 2.0 m / 2.8 m）、背景压暗与防眩（70%–95% + 防眩柔光）、高对比配色、双焦点放大倍数（关/2×/4×/6×）与播报语速（50%–200%）**，**单指原地短捏**（或扣扳机）确认选择。
   - **iPadOS 原生无障碍同步**：iPad 开启 VoiceOver 时提供「障碍物」与「参数调节」双自定义转子（上下轻扫直接调档）、双指双击（Magic Tap）说话与双指 Z 字涂抹收起；未开启 VoiceOver 时双指轻点画面任意处呼出选单，全屏单指左右划切项、上下划调档、轻点确认，ARKit 实景同样支持双手同时捏合，并内置 Siri 快捷指令。详见[手势与语速](docs/PICO_ACTIVE_READING.md)和 [Vibe Lab 静态素材](docs/VIBELAB_CN.md)。

7. **方案 A 手机高德步行导航伴侣（`AmapCompanionNavigationGateway`）**
   - 头显端零安装局域网手机网页伴侣（`http://<头显IP>:8765`，带一次性配对 Token 鉴权）与 iPadOS 本机直航适配器（`IOSNavigationAdapter`），支持高德开放平台步行路径规划（含 `WGS-84 -> GCJ-02` 坐标对齐）、OSRM / Apple MapKit 免密钥自动回退及一键室内模拟步行回放；仅在起步、`30 m`、`15 m`、到达四个关键节点播报极简转向语音，GPS 精度劣化（`> 22 m`）时自动挂起。

---

## 模块化架构与隔离边界

```text
├── core/
│   ├── contracts/      # KMP (commonMain): 空间/深度/图像数据结构、6 大业务端口、5x3 LED 外设端口、导航端口
│   ├── geometry/       # KMP (commonMain): 右手系三维几何、CPA/TTC、针孔深度三维聚类测距、Sobel 放大与 2D 标识检测
│   └── orchestrator/   # KMP (commonMain): 快安全环 + 慢语义环双环编排器、4 档变调雷达与电报体语音策略
├── feature/            # 6 个完全解耦的 KMP 业务模块（零跨模块依赖、零平台 API 泄漏）
│   ├── input/          # 速度估计、worldEpoch 重置与陈旧网格降级
│   ├── obstacle/       # 人体包络避障、原始 Z-Depth 跨帧聚类追踪、人群 CPA/TTC 过滤与 Fail-Closed 保护
│   ├── enhancement/    # 三态空间绘制指令 + 独立 5x3 微光感知矩阵规划
│   ├── pointing/       # 射线-包围盒求交、裸手 400ms 驻留锁定 vs 手柄/触屏瞬时触发
│   ├── recognition/    # 画质前置门控、隐私策略过滤与云端->离线多级自动回退路由
│   └── feedback/       # CRITICAL 语音抢占、播报期滴声自动压低(-9dB)、方向编码手柄震动规划
├── shared/ios-kit/     # 导出静态 BlindAssistShared.framework (IosAssistFacade) 供 iPadOS 链接
├── testing/fakes/      # 确定性室内仿真传感器源与合成测试帧
├── adapter/
│   ├── pico/           # PICO Spatial SDK 6.3 传感器适配、路径 B 真实网格线框渲染、4 档 3D 空间音频、17 字节 LED 协议
│   └── ai-android/     # 离线 ML Kit 中文 OCR / 2D 物体分类、可选云端 VLM、高德局域网伴侣网关、Blender 视频+深度流源
├── app/                # PICO Full Space DefaultStage(Mixed) SpatialUI 前端
└── iosApp/             # iPadOS 17+ SwiftUI + ARKit(LiDAR) + Apple Vision + CoreHaptics 前端 (XcodeGen)
```

---

## 编译与运行指南

### 1. PICO Spatial APK 与全量 KMP 单元测试（Windows / macOS / Linux，JDK 21）
```powershell
.\gradlew.bat jvmTest testDebugUnitTest assembleDebug
```
在 PICO Emulator (`6.3.1+`) 或 PICO 4 Ultra 真机安装运行：
```powershell
pico-cli emulator start --avd PicoSpatial_AVD
pico-cli app install app\build\outputs\apk\debug\Solclair-pico-debug.apk --device emulator-5554
pico-cli app launch com.visest.solclair --device emulator-5554
```

### 2. iOS / iPadOS 版本（`Solclair`）编译与真机安装
在 Mac 上可直接用 Xcode 编译。需要云端构建时，可手动运行 [GitHub Actions 工作流](.github/workflows/ci-multiplatform.yml)。日常推送与拉取请求只运行 PICO 和共享测试，生成 `Solclair-pico-debug-apk`。
- **在 Windows 上（无 Mac 电脑）刷入真机 iPad**：
  1. 在仓库 **Actions → Solclair Multiplatform CI → Run workflow** 勾选 `build_ipad`，留空 `preview_run_id`，启动云端 iPad 编译。
  2. 打开 GitHub 仓库 **Actions** 页面，点进最新一次成功的构建，在底部 **Artifacts** 下载 `Solclair-ipados-unsigned-ipa` 并解压出 `Solclair-ipados-unsigned.ipa`。
  3. 在 Windows 电脑安装免费签名刷机工具 **Sideloadly**（需同时安装苹果官方 Windows 版 iTunes + iCloud 非微软商店版以提供 USB 驱动），用数据线连接 iPad，将 `Solclair-ipados-unsigned.ipa` 拖入 Sideloadly，输入你的普通免费 Apple ID 即可自动签名并安装到 iPad（首次打开需在 iPad `设置 -> 通用 -> VPN与设备管理` 中信任你的开发者证书，并在 `隐私与安全性 -> 开发者模式` 开启开发者模式）。
- **在 Mac 电脑上本地编译调试**：详见 [iosApp/README.md](iosApp/README.md)。

---

## 隐私与开源安全
- 仓库不追踪任何 `local.properties`、`.pico-env.json`、`secrets.properties`、API 密钥或本机路径。
- 无需配置任何云端或高德 API Key，三维避障、三态弱视增强、2D 红绿灯/标识测距、离线中文 OCR 与室内模拟步行导航均可开箱离线运行；如需开启云端多模态 VLM，可参考 [secrets.properties.example](secrets.properties.example)。

## 开源协议
本项目基于 [MIT License](LICENSE) 开源。
