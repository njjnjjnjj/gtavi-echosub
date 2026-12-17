<div align="center">

# EchoSub TV · GTA VI 电视端离线字幕

**基于本地离线声学指纹识别的 Android TV 游戏音频双语字幕分支版本**

[![Platform](https://img.shields.io/badge/Platform-Android%20TV%208.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Engine](https://img.shields.io/badge/Engine-C%2B%2B20%20NDK-00599C?logo=cplusplus&logoColor=white)](DEV_GUIDE.md)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)
[![Forked From](https://img.shields.io/badge/Forked%20From-cuicui--V5%2Fgtavi--radio--zh--android-6e5494)](https://github.com/cuicui-V5/gtavi-radio-zh-android)
[![Upstream](https://img.shields.io/badge/Data%20%26%20Algo-Veyra--LocalizationPlus-FF4D8D)](https://github.com/liusihang/Veyra-LocalizationPlus)

</div>

> **分支说明**：本仓库为 [cuicui-V5/gtavi-radio-zh-android](https://github.com/cuicui-V5/gtavi-radio-zh-android) 的独立维护分支（应用包名 `io.github.njjnjjnjj.echosub.tv`，与上游隔离不互相覆盖）。**本项目专注于 Android TV 电视端 HDMI 直采场景，不提供、也不再维护手机端功能与手机端构建流程**，后续版本发布与打包均以 **TV APK** 为准。

---

## 📺 TV 核心特性

- **HDMI 本地直采与离线识别**
  - 直接采集电视 HDMI 输入的数字音频流（无需 PC 采集卡、无需 Remote Play、无需联网），由本地 `C++20 NDK` 声学指纹引擎毫秒级匹配。
  - 原有验证机型为小米 `MiTV-MFTP0`（Android 9，HDMI 3）与 Redmi `MiTV-MFFU1`（Android 14，HDMI 2），其他机型与端口视系统固件开放的 TV 输入和数字音频路由而定。
  - 支持连接状态优先选口、记忆上次端口、点击「启动 EchoSub」自动切入对应 HDMI 信号源与右侧静音画面预览（固件未开放预览时仍可正常选口）。
  - 支持 **HDMI 瞬断 / HDR 切换自动重连**（路由或音频帧瞬断时自动指数退避重连，恢复后无感续播）、**开机自动待命**（切入主机 HDMI 画面即刻出字幕）与 **一键 HDMI 音频通路诊断**（实时查看设备路由、电平 dB 与系统静音状态）。

- **四库同步追踪与电台歌词流**
  - **基础内置库**（随 TV APK 打包）：**电台节目 (`radio`)**、**电台音乐 (`music`)**、**路人 NPC 对话 (`npc`)**（含 `conversations.bin` 对话上下文收敛）。
  - **可选警用扩展包 (`police`)**：支持通过 **U 盘自动扫描 / 文件选择器** 或 **电视端局域网网页扫码上传** 导入 `police_pack.zip`，在画面左侧显示独立警方无线电卡片。
  - **右侧电台与音乐歌词流**：识别电台或曲目时可在右侧独立展示常驻歌词流，内置 **22 个 GTA VI 电台方形台标** 与 **661 首曲目归属映射**，支持自定义无声停留时长（5 / 8.5 / 12 秒）。
  - **离线指纹库状态面板**：可在「系统 → 离线指纹库状态」查看各已装库的版本、曲目/片段条数、字幕句数与上下文库状态。

- **电视遥控器交互、分区域字幕外观与手机伴侣**
  - 专为 D-Pad 遥控器及手柄（L1/R1 切页、A/B 确认返回）优化，内置 4 步首次引导与 **15 秒全屏实测预览**（全屏 16:9 HUD 线框动态演示电台台标切换、歌词滚动与警方无线电，屏幕正中显示倒计时，按任意键随时退出）。
  - 字幕外观按 **通用设置 + 三大独立区域** 组织，并支持 **4 套一键外观预设**（默认双语 / 电影极简 / 护眼高对比 / 纯中文沉浸）与 **全局画面安全边距**（0%–5% 防过扫描裁切）：
    - **通用设置**：共用的字幕语言（双语同行 / 仅中文 / 仅原文 / 双语上下行）、通用文字颜色、行距、原文字号比例及 `±500 ms` HDMI 音画偏移。
    - **NPC 对话**：独立开关、**显示说话人名称**、底部 / 罗盘下方布局、边距、对齐、字号、颜色、描边、阴影、背景样式与轻量淡入淡出动画。
    - **电台与音乐**：独立开关、**音乐匹配所属电台**（开启匹配台标，关闭则使用通用音乐图标）、字号、电台/音乐颜色、背景透明度与无声停留时长。
    - **警方无线电**：独立开关、等比卡片大小（紧凑 / 标准 / 大号，默认标准适配安全留白）、字体颜色、背景透明度、最短停留时长与轻量滑入淡出动画。
  - **识别性能与防烧屏**：支持可调 **识别性能档位**（省电 / 均衡 / 极限）、**HDMI 输入增益**（1.0x–3.0x）以及 **OLED 防烧屏保护**（定期微移角标与卡片像素、稳定运行时自动淡隐 ES 角标）。
  - **局域网手机伴侣遥控页**：开启后手机扫码即可在不打断电视游戏画面的情况下远程启停 EchoSub、切换 HDMI 口、查看实时电平、微调时间偏移与开关各字幕区域，并回看最近 25 条识别台词。
  - 字幕使用内置子集化 [Noto Sans SC](https://github.com/google/fonts/tree/main/ofl/notosanssc)（Medium 500 / Bold 700），字体许可随包附在 [OFL.txt](app/src/tv/assets/fonts/OFL.txt)。

---

## 🛠️ 安装与电视端配置

### 1. 下载与安装
前往本仓库的 **[Releases 页面](https://github.com/njjnjjnjj/gtavi-echosub/releases)** 下载 TV 安装包（`app-tv-release.apk`），通过 U 盘或 ADB 安装到电视：

```powershell
adb install -r app-tv-release.apk
```

### 2. 无障碍与录音权限配置
字幕通过系统无障碍悬浮窗（`TYPE_ACCESSIBILITY_OVERLAY`）显示，服务不订阅无障碍事件，也不读取屏幕内容或按键。

- **方式 A（系统设置直开）**：在「立即开始 → 授权管理 → 打开无障碍设置」中启用「EchoSub 字幕」。
- **方式 B（本机 ADB 一键授权，适用于隐藏系统入口或无弹窗授权固件）**：
  1. 在电视开发者选项中临时开启网络 ADB 调试（端口 `5555`）。
  2. 在引导页或「授权管理 → 连接本机 ADB 授权」按确认，允许本机 `127.0.0.1:5555` 调试连接；授权成功后可关闭网络调试。
- **方式 C（外部主机 ADB 脚本）**：若本机环回 ADB 受限，可在已连接电视的主机执行：
  ```bash
  bash tools/echosub-tv.sh <电视IP>:5555 enable
  # 如需关闭
  bash tools/echosub-tv.sh <电视IP>:5555 disable
  ```

若部分电视固件在系统已显示允许录音的情况下仍提示 `Cannot create AudioRecord`，可检查 AppOps 权限（仅在机主知情同意时执行）：

```bash
TV=<电视IP>:5555
PKG=io.github.njjnjjnjj.echosub.tv
adb -s "$TV" shell pm grant "$PKG" android.permission.RECORD_AUDIO
adb -s "$TV" shell appops set "$PKG" RECORD_AUDIO allow
```

如需撤销安全设置写入权限：

```bash
adb shell pm revoke --user 0 io.github.njjnjjnjj.echosub.tv android.permission.WRITE_SECURE_SETTINGS
```

---

## 📦 TV 端构建与打包

仓库不追踪大型二进制指纹库与字幕数据库（`resources/`、`*.bin`、`*.sqlite` 已在 `.gitignore` 中忽略）。构建任务 `syncBasePacks` 会自动调用 [tools/sync_upstream_packs.py](tools/sync_upstream_packs.py) 从上游 Release 拉取并转换基础库（`radio`、`music`、`npc`）。

### 环境要求
- **JDK 17+**（如 Android Studio 内置 JBR）
- **Android SDK 34**、**NDK `28.2.13676358`**、**CMake `>= 3.22.1`**（Gradle 会自动匹配 SDK 中已安装的最高可用版本）
- **Python 3.9+**（Windows 下若默认 `python` 指向 `WindowsApps` 占位符，构建脚本会自动跳过并探测 Conda/本地 Python，也可显式传 `-PpythonExe=<路径>` 或设置 `PYTHON_EXE` 环境变量）

### 克隆与编译 TV 包
```powershell
git clone https://github.com/njjnjjnjj/gtavi-echosub.git
cd gtavi-echosub

# 如需手动预先同步基础库或同时构建警用扩展包：
python tools/sync_upstream_packs.py
python tools/sync_upstream_packs.py --with-police

# 运行 TV 单元测试并构建 TV Debug 包
.\gradlew.bat :app:testTvDebugUnitTest :app:assembleTvDebug --no-daemon

# 构建 TV Release 包
.\gradlew.bat :app:assembleTvRelease --no-daemon
```

- TV Debug 产物：`app/build/outputs/apk/tv/debug/app-tv-debug.apk`
- TV Release 产物：`app/build/outputs/apk/tv/release/app-tv-release.apk`
- 安装并启动 TV 版：
  ```powershell
  adb install -r app/build/outputs/apk/tv/debug/app-tv-debug.apk
  adb shell am start -n io.github.njjnjjnjj.echosub.tv/com.gtaviradio.subtitles.tv.TvSubtitleActivity
  ```

### Release 签名隔离配置
`tvRelease` 默认优先读取本地未入库的 `keystore.properties`（放在仓库根目录或 `app/` 下）或环境变量，未配置时才回退到调试签名：

```properties
storeFile=path/to/your-release.jks
storePassword=your-store-password
keyAlias=your-alias
keyPassword=your-key-password
```

也可通过环境变量 `ECHOSUB_STORE_FILE`、`ECHOSUB_STORE_PASSWORD`、`ECHOSUB_KEY_ALIAS`、`ECHOSUB_KEY_PASSWORD` 传入。请勿将正式发布密钥提交到公开仓库。

> 更多 C++20 引擎架构与二进制索引格式（`GSFPIDX1` / `WVT1` / `SPF1` / `GSCNV1`）说明请查阅 [DEV_GUIDE.md](DEV_GUIDE.md)。

---

## 🙏 上游项目与特别致谢

- **直接上游**：[cuicui-V5/gtavi-radio-zh-android](https://github.com/cuicui-V5/gtavi-radio-zh-android)
  - 原作者 **cuicui-V5** 完成了离线声学指纹引擎的 `C++20 NDK` 移植、HDMI 采集、无障碍双语字幕与 TV 基础架构。本仓库在其基础上作为独立 TV 分支继续演进。
- **源头项目**：[liusihang/Veyra-LocalizationPlus](https://github.com/liusihang/Veyra-LocalizationPlus)
  - 原作者 **liusihang** 提出了核心声学指纹识别方案，并整理了海量电台、音乐、NPC 对话与警用无线电双语字幕及波形指纹数据库。

如果你在使用本分支时遇到问题，请在本仓库的 [Issues](https://github.com/njjnjjnjj/gtavi-echosub/issues) 反馈，避免将分支特有问题提交到上游仓库。

---

## 📄 开源协议与许可声明

- **本仓库协议**：采用 **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)** 开源发布。
  - 源头项目 [Veyra-LocalizationPlus](https://github.com/liusihang/Veyra-LocalizationPlus) 同为 **GPL-3.0**；直接上游 [gtavi-radio-zh-android](https://github.com/cuicui-V5/gtavi-radio-zh-android) 仓库当前未附带独立 `LICENSE` 文件，其声明声学指纹与字幕资源格式遵循 `Veyra-LocalizationPlus` 的开源协议与署名要求。
  - 允许自由使用、研究、修改与二次开发；任何基于本项目的修改版或衍生 APK 在对外分发时，必须同样遵循 **GPL-3.0** 公开完整源代码，并保留原作者与上游项目署名声明。
- **免费开源提醒**：本项目为免费开源的社区工具，无任何付费授权、收费版本或官方代装服务，请勿通过付费渠道购买或倒卖安装包。
- **内置字体与第三方组件**：
  - **Noto Sans SC**：遵循 **SIL Open Font License 1.1**，完整许可文本见 [app/src/tv/assets/fonts/OFL.txt](app/src/tv/assets/fonts/OFL.txt)。
  - **Dadb**、**ZXing Core**、**AndroidX / Jetpack / Kotlin**：均遵循 **Apache License 2.0**（详情可在 TV App 内「系统 → 开源许可与致谢」查看）。
