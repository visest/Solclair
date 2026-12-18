# 见晴 · PICO Vibe Lab 中国大陆发布准备

本地材料按 [PICO 大陆发布指南](https://developer.picoxr.com/zh/document/distribute/upload-to-vibelab/) 和 [Android Spatial 云打包要求](https://developer.picoxr.com/document/distribute/pico-vibelab-requirements/) 核对。平台将从 GitHub 拉取指定版本。表单文字保存在仓库根目录的 [vibelab.yaml](../vibelab.yaml)，静态文件按现有约定保存在本机 `assets/`，该目录由 Git 忽略。

## 表单和物料

| 位置 | 本次准备 | 平台限制 |
| --- | --- | --- |
| 作品名称、简介 | Solclair，中文展示名见晴。应用简介首行保留项目参赛前缀 | 名称 50 字以内，一句话 80 字以内，应用简介 1,000 字以内 |
| 内容 | 应用，实用工具，Android Spatial | 内容标签至多 10 项 |
| 特性 | 混合现实、手势追踪、支持手柄 | 至少选 1 项 |
| 图标 | `assets/icon.jpg`，沿用定稿 | 可选，1024 × 1024，至多 4 MB |
| 海报 | `assets/poster.png` | 必填，2560 × 1440，至多 5 MB |
| 详情页 | `assets/detail-1.png` 到 `assets/detail-5.png`，按下表顺序 | 1 至 7 张，每张 2560 × 1440，至多 5 MB |
| 视频 | 留空 | 可选 |
| 版本 | 沿用本地草稿和 Android 工程的 `V1.0.0` | 版本名 50 字以内，说明 1,000 字以内 |

图像允许 JPG、JPEG 或 PNG。图标和宣传海报分别上传，以下五张详情图按顺序上传。本地材料包供逐项取用，平台从表单接收图像文件。

| 顺序 | 内容 | 画面来源 |
| --- | --- | --- |
| 1 | 门牌 B207 自动放大，同时保留行人距离与云壳高亮 | 自建门厅，弱视模式，`solclair_entry` |
| 2 | 深度贴合三维云壳、绿灯测距与可通行走廊 | 自建林荫路口，默认弱视模式，`low_vision` |
| 3 | 95% 重度环境压暗、红灯测距与蓝色停步线 | 同一路口，压黑模式，`dark_isolation` |
| 4 | 三维透视框、激光测距准星与带标注底部控件 | 同一路口，健全模式，`sighted_default` |
| 5 | 陪同者可查看音阶档位、节拍环与目标距离 | 同一路口，全盲模式，`blind_mode` |

五张详情图均由 PICO 模拟器运行 Debug APK 后用 `pico-cli.cmd capture screenshot --device emulator-5554 --spatial --size 2560x1440` 直接截取。应用读取 Blender 渲染的彩色帧及其对应的深度数据，实时计算并绘制标记。第 1 张使用自动识读，无预置指向和语音指令。海报沿用同一门厅的桌面回放与品牌排版。两张语速状态图仅供本地复核。

## 提交前核对

1. 登录 [PICO 创作者平台](https://developer-cn.picoxr.com/vibelab/myapp) 查看已有作品的草稿类型。当前文件按项目原有草稿整理。若有在架版本且此次更新代码，须使用新的版本名称和包含改动的新提交。保持现有包名 `com.visest.solclair`。
2. 原草稿保存的主要创作工具和模型是 Antigravity 和 Gemini 2.5 Pro，本轮开发使用 Codex。平台各单选一项，按整个作品的主要创作工具和模型据实复核。不要上传个人凭据。
3. 在目标头显上复核捏合、语音、空间感知和触觉反馈。在仓库根目录运行 `.\gradlew.bat assembleRelease`，确认只生成一个 Release APK。保留 Linux 脚本 `gradlew` 的可执行位。
4. 检查 Git 暂存区只包含计划发布的源码和资源，包含新增的 KMP 文件、Android 适配器及所需的 Gradle Wrapper。不得包含本机配置、签名文件、令牌、私有路径及 `.vibelab/` 缓存。提交并推送后，在 [Solclair 源码仓库](https://github.com/visest/Solclair) 复制包含本轮改动的完整 40 位 Commit ID。旧提交不含这次工作。
5. 在表单中填入上一项核实过的仓库地址和 Commit ID，上传图标、海报、五张详情图。保存草稿、送审和发布均为独立的线上操作。

## 工程静态检查

项目使用单一 Android 应用模块 `:app`，Gradle Wrapper 8.13、AGP 8.13.2、编译和目标 API 35、最低 API 35，工具链为 JDK 17。仓库包含 Wrapper 脚本和 JAR。依赖使用公开仓库，包含 PICO Volcengine 源。Release 未配置本地私钥签名。云端打包及设备能力需分别验证。
