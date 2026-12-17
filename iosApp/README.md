# Solclair — iPadOS 导盲与弱视校验端编译安装指南 (KMP + ARKit + Vision)

`Solclair`（iPadOS 端）与 PICO 头显端完全复用同一套 **Kotlin Multiplatform (`BlindAssistShared.framework`)** 核心与 6 大业务模块（三维包络避障、原始 Z-Depth / LiDAR 点云聚类与米制测距、三态弱视增强与 `5×3` 微光区块、2D 红绿灯/标识抗干扰检测、4 档中频泛音雷达与 3–6 字电报体语音）。

## 硬件兼容性（支持全系 iPadOS 17.0+ 设备）
- **带激光雷达机型（iPad Pro LiDAR）**：实时读取 `ARFrame.sceneDepth` 毫米级深度图 + `ARMeshAnchor` 空间三维重建 + `VNDetectHumanHandPoseRequest` 裸手食指指向。确认同一只手从张开到捏合再松开后，见晴会聆听一次指令。
- **普通机型（无 LiDAR 的标准版 iPad / iPad Air / iPad mini）**：自动回退 `ARPlaneAnchor` 平面障碍检测 + 裸手追踪 + **屏幕点选识物/读字（`TOUCH_RAY`）**，并内置完整的 **8 段 3D / Blender 真实街景视频+深度流仿真模式** 与室内房间模拟模式。

## 按需语音

ARKit 实景中的捏合、双击屏幕和麦克风按钮均可向见晴提问。点按读字与实景捏合分开处理。Vision 以手掌为参照估算捏合程度，手侧不确定、关键点不可靠或画面过期时跳过手势。iPad 使用应用内识别器，系统快捷指令仍由系统负责。

可以说“慢一点”“语速调到一点二倍”或“恢复正常语速”。检视窗的语音调优页也提供按键和 VoiceOver 上下轻扫调速。50% 至 200% 的设置保存在当前设备。更换平台不自动同步。首次使用会请求语音识别和麦克风许可。

---

## 方式一：只有 Windows 电脑（无 Mac）—— 使用 GitHub Actions 云端自动编译并刷入真机 iPad

由于 Apple 禁止在 Windows 系统直接链接 iOS ARM64 SDK，仓库已配置好云端 `macos-26` 自动编译流水线 [.github/workflows/ci-multiplatform.yml](../.github/workflows/ci-multiplatform.yml)：

### 第 1 步：触发并下载云端编译好的 `.ipa`
1. 打开你的 GitHub 仓库页面：**Actions** -> 左侧点击 **Solclair Multiplatform CI (PICO Spatial + iPadOS)**。
   - 每次 `git push` 到 `main` 分支都会自动触发；你也可以随时点击右侧 **Run workflow** 手动触发。
2. 等待 `Solclair iPadOS App & Unsigned IPA` 任务变为绿色完成。
3. 点进该次运行记录，滑到页面最下方 **Artifacts** 区域，点击下载 **`Solclair-ipados-unsigned-ipa`**，解压后得到 **`Solclair-ipados-unsigned.ipa`**。
4. 查看 **`Solclair-ipados-preview`** 中的弱视、健全两张 iPad 模拟器截图。两种模式共用内置街景和深度回放。**`Solclair-ipados-simulator`** 内的应用可在 Apple 芯片 Mac 的 iPad 模拟器中运行。模拟器专用启动参数 `-SolclairLandscape` 请求横屏，`-SolclairSighted` 切换到健全模式。默认启动仍为弱视。

### 第 2 步：在 Windows 上使用免费 Apple ID 签名并安装到 iPad
云端编译出的 `.ipa` 为未签名包（Unsigned），需用你自己的 Apple ID 签名后才能装入未越狱的 iPad（**普通免费 Apple ID 即可，无需付费 \$99 开发者账号**）：
1. 在 Windows 电脑安装苹果官方驱动组件（需下载**非 Microsoft Store 独立安装包**版的 Windows `iTunes` 与 `iCloud` 并登录）以及免费侧载工具 **Sideloadly**（https://sideloadly.io/ ）。
2. 用 USB 数据线将 iPad 连接到 Windows 电脑，在 iPad 弹窗点击 **“信任此电脑”**。
3. 打开 **Sideloadly**：
   - 确认 `iDevice` 已识别出你的 iPad；
   - 将解压出的 `Solclair-ipados-unsigned.ipa` 拖入左侧 `IPA` 槽位；
   - 在 `Apple Account` 填入你的普通 Apple ID 邮箱，点击 **Start**（首次使用会提示输入密码与手机双重验证码，用于向 Apple 官方服务器申请免费 7 天个人开发签名证书）。
4. 安装完成后，首次在 iPad 打开 `Solclair` 前需完成两项系统授权：
   - 进入 iPad **设置 -> 通用 -> VPN 与设备管理**，点击你的 Apple ID 开发者应用并选择 **信任**；
   - 进入 iPad **设置 -> 隐私与安全性 -> 开发者模式**，开启 **开发者模式** 并按提示重启 iPad。

---

## 方式二：有 Mac 电脑（macOS + Xcode 15.4 / 16+）—— 本地一键生成工程与真机调试

```bash
# 1. 在仓库根目录编译 KMP iOS 真机与模拟器静态框架
./gradlew :shared:ios-kit:linkDebugFrameworkIosArm64 \
          :shared:ios-kit:linkDebugFrameworkIosSimulatorArm64

# 2. 使用 XcodeGen 生成 Solclair.xcodeproj
brew install xcodegen
cd iosApp
xcodegen generate

# 3. 用 Xcode 打开工程，在 Signing & Capabilities 选择你的 Personal Team (Apple ID)，连接 iPad 点击 Run
open Solclair.xcodeproj
```
> 提示：也可以直接从 GitHub Actions 下载 `Solclair-ipados-xcode-project`（已包含编译好的 `BlindAssistShared.framework` 与生成好的 `Solclair.xcodeproj`），省去在 Mac 上安装 JDK 21 与跑 Gradle 的步骤，直接用 Xcode 打开签名即可安装。
