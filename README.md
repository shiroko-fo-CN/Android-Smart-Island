<div align="center">

<img src="docs/icon.png" width="104" alt="SmartIsland" />

# SmartIsland

**把状态栏变成一枚会呼吸的胶囊。**

音乐、歌词、通知、充电、计时——全部收进屏幕顶部那一小块。
不 root、不 Hook、不注入系统进程，只用无障碍服务画一块透明画布。
**不绑定机型**：手机、平板、折叠屏，Android 8.0 以上都能装。

[特性](#特性) · [截图](#截图) · [安装](#安装) · [构建](#从源码构建) · [权限](#它要了哪些权限) · [FAQ](#faq)

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![API 26+](https://img.shields.io/badge/minSdk-26-blue)
![Devices](https://img.shields.io/badge/devices-phone%20%7C%20tablet%20%7C%20foldable-8A2BE2)
![License MIT](https://img.shields.io/badge/license-MIT-black)

</div>

---

## 这是什么

Android 系统没有「灵动岛」。但 `TYPE_ACCESSIBILITY_OVERLAY` 允许无障碍服务在**所有应用之上**画一块窗口，
于是可以在挖孔周围画一枚胶囊，把系统里散落的信息收拢到同一个位置：

- 播放音乐时展开成卡片：封面、歌名、歌手、进度、上一首/下一首，右侧三行歌词跟着走；
- 来通知时弹出一枚小胶囊，左侧是**应用真实图标**（`EXTRA_LARGE_ICON` → `getLargeIcon()` → 应用图标兜底）；
- 插电时自动展开充电卡，显示电量环与快充状态，几秒后收成一枚 `⚡ 正在充电 82%` 的小胶囊；
- 空闲时留一枚小胶囊，点一下展开快捷面板（手电筒、静音、计时器、音乐）。

没有服务器、没有账号、没有统计 SDK。歌词来自公开接口，只缓存在本机。

**通用适配**：不绑定任何机型。安装包在运行时读取状态栏高度与挖孔坐标——
顶部居中的挖孔 / 刘海就贴上去，左上角的小孔不跟随，没有挖孔则贴在状态栏下沿；
宽度随屏幕夹取、高度随状态栏收敛，手机、平板、折叠屏用的是同一套逻辑。

## 特性

| | |
|---|---|
| **音乐岛** | 封面取色、实时进度、拖动进度条、播放/暂停/切歌；收起态保留封面与歌名 |
| **滚动歌词** | 三行歌词窗，当前句清晰、上下句随距离模糊；句间平滑上移，不是硬切行 |
| **真实通知图标** | 优先大图标，取不到再用应用图标，最后才退回小图标 |
| **充电** | 插入自动展开，识别快充，显示电量环；拔线即收起 |
| **常驻胶囊** | 空闲也留在顶部，点击展开快捷面板；可在设置里关闭 |
| **主题** | 深色 / 浅色 / 毛玻璃 / 跟随封面四种，插画封面铺底而不是死黑 |
| **零窗口跳动** | 绘制层整屏固定、尺寸永不变化，收回时不会横向弹一下（见 `CollapseTest`） |
| **通用适配** | 不认机型，只认状态栏高度与挖孔坐标；无挖孔、居中挖孔、刘海、平板共用一套布局（见 `AdaptiveLayoutTest`） |
| **省电** | 弹簧静止后停止逐帧重绘，收起态是静态画面 |

## 截图

| 音乐卡 | 浅色主题 |
|---|---|
| ![音乐](docs/screenshots/music.png) | ![浅色](docs/screenshots/music-light.png) |

| 常驻胶囊 | 充电 |
|---|---|
| ![常驻](docs/screenshots/always-on.png) | ![充电](docs/screenshots/charging.png) |

| 通知 | 歌词滚动 |
|---|---|
| ![通知](docs/screenshots/notification.png) | ![歌词](docs/screenshots/lyrics.png) |

> 截图取自一台 Android 13 平板；胶囊的尺寸与位置按屏幕密度和状态栏高度实时换算，其它设备上比例一致。

## 安装

1. 到 [Releases](../../releases) 下载最新的 `SmartIsland-x.y.z.apk`（Android 8.0 / API 26 以上）；
2. 安装后打开应用，按首页引导依次开启：
   - **无障碍服务**（必需）——用来画胶囊；
   - **通知使用权**（必需）——用来读通知与媒体会话；
3. 可选装 [Shizuku](https://shizuku.rikka.app/)：授权后，被系统悄悄关掉的无障碍开关可以自己写回来，
   不用每次进设置手动点。

第一次使用建议在「功能 → 音乐 → 模拟播放」里试一遍，不依赖任何播放器就能看到完整效果。

## 从源码构建

没有用 Gradle。仓库里是一套 `aapt2 → javac → d8 → zipalign → apksigner` 的脚本，构建链更短、更好读。

**依赖**

- JDK 17 或更高
- Android SDK：`build-tools;34.0.0` + `platforms;android-34`

**构建**

```bash
git clone https://github.com/shiroko-fo-CN/Android-Smart-Island.git
cd Android-Smart-Island
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"   # 或 macOS: ~/Library/Android/sdk
./build.sh
# 产物：build/SmartIsland-1.9.0.apk
```

`build.sh` 会自动在 SDK 里挑版本号最大的 build-tools；也可以用 `API_LEVEL` / `BUILD_TOOLS` 指定。
首次构建会在 `.keystore/` 生成一个调试签名（已被 `.gitignore` 忽略），**只用于自己安装，不要用它上架**。

**关于字体**：设置里的「华康娃娃体」是商业字体，仓库不包含 `res/font/wawa.ttf`。
想启用它，把字体文件放到 `res/font/wawa.ttf` 再构建即可；没有这个文件时自动回落系统字体，功能不受影响。

## 它要了哪些权限

| 权限 | 用途 | 能不能不给 |
|---|---|---|
| `BIND_ACCESSIBILITY_SERVICE` | 画悬浮胶囊、展开/收起、接收手势 | 不能，核心机制 |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | 读通知标题/图标、读媒体会话（歌名、封面、进度） | 不能，音乐与通知都靠它 |
| `POST_NOTIFICATIONS` | 前台服务保活时显示常驻通知 | 可以拒绝 |
| `WRITE_SECURE_SETTINGS` | 仅 Shizuku/adb 授权后可用：恢复被系统关闭的无障碍开关 | 可以不给，只是要手动重开 |
| `VIBRATE` / `FLASHLIGHT` / `ACCESS_NOTIFICATION_POLICY` | 触感反馈、快捷面板手电筒、静音开关 | 可以不给 |
| `INTERNET` | 拉取歌词（LRCLIB / 网易云公开接口） | 可以断网，只用本地缓存 |

应用不申请位置、通讯录、存储、相机等任何与功能无关的权限。

## 项目结构

```
src/com/dynamicisland/smartisland/
├── IslandAccessibilityService.java   双窗口：整屏绘制层 + 透明手势层
├── IslandView.java                   所有绘制与手势（胶囊、卡片、歌词、弹簧）
├── IslandController.java             全局状态（当前卡片、歌曲、通知、电量）
├── DeviceProfile.java                运行环境（机型、SDK、屏幕 dp/dpi），不做机型判断
├── MediaBridge.java                  MediaSession 轮询与歌词触发
├── Lyrics.java                       歌词匹配（LRCLIB → 网易云）、解析、缓存
├── IslandNotificationListener.java   通知监听与图标优先级
├── AccessibilityGuard.java           无障碍开关被系统关闭后的自愈
├── ShizukuBridge.java                Shizuku 授权与 WRITE_SECURE_SETTINGS 调用
├── Blur.java                         预乘 alpha 的盒式模糊
├── Spring.java                       近临界阻尼弹簧
├── SettingsStore.java                设置项
└── MainActivity.java                 设置页
res/drawable-nodpi/                   封面与插画（演示素材，可替换）
libs/                                 Shizuku 官方 client 库（Apache-2.0）
```

## 已知限制

- 在 Android 13 / 14 的多台设备上验证过；不同 ROM 的挖孔形状、状态栏高度、后台策略仍有差异，
  如果位置或尺寸看起来不对，欢迎提 Issue 附机型与截图；
- 部分播放器不暴露 `MediaSession` metadata，歌词会显示「暂无歌词」；
- 系统限制下，某些应用的通知（前台服务、小组件）不会回调给监听服务；
- 竖屏全屏视频时胶囊仍然在顶部，这是常驻模式的取舍，可以在设置里关掉常驻。

## FAQ

**会被封号吗？**
不会。它不修改任何应用、不注入进程，只是读系统公开的通知与媒体会话，再画一层自己的窗口。

**耗电吗？**
静止时不重绘；音乐播放时按帧刷新歌词与进度。实测待机额外耗电极低，但不同 ROM 差异较大。

**为什么不用 Shizuku 直接改系统？**
Shizuku 只用于「把无障碍开关写回来」这一件事。真正画界面仍然走官方无障碍 API，卸载后系统干净。

**支持 iPhone 那种「点一下展开成大卡片」吗？**
支持。点胶囊展开，点卡片外或按返回收起。

## 致谢

- [Shizuku](https://github.com/RikkaApps/Shizuku) — 无需 root 的权限代理（Apache-2.0）
- [LRCLIB](https://lrclib.net/) — 开放的歌词库
- 插画素材由 AI 生成，仅作演示，可自由替换

## 免责声明

这是一个独立的个人项目，面向所有运行 Android 8.0 以上的设备，不隶属于任何厂商，也不针对某一款机型做定制。
「灵动岛 / Dynamic Island」是 Apple Inc. 的产品设计名称，本项目是 Android 平台上的独立实现。
截图中的歌词仅用于展示界面效果，歌词版权归原作者与版权方所有；本项目不存储、不分发歌词文本。

## License

[MIT](LICENSE) © SmartIsland contributors<div align="center">

<img src="docs/icon.png" width="104" alt="SmartIsland" />

# SmartIsland

**把状态栏变成一枚会呼吸的胶囊。**

音乐、歌词、通知、充电、计时——全部收进屏幕顶部那一小块。
不 root、不 Hook、不注入系统进程，只用无障碍服务画一块透明画布。
**不绑定机型**：手机、平板、折叠屏，Android 8.0 以上都能装。

[特性](#特性) · [截图](#截图) · [安装](#安装) · [构建](#从源码构建) · [权限](#它要了哪些权限) · [FAQ](#faq)

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![API 26+](https://img.shields.io/badge/minSdk-26-blue)
![Devices](https://img.shields.io/badge/devices-phone%20%7C%20tablet%20%7C%20foldable-8A2BE2)
![License MIT](https://img.shields.io/badge/license-MIT-black)

</div>

---

## 这是什么

Android 系统没有「灵动岛」。但 `TYPE_ACCESSIBILITY_OVERLAY` 允许无障碍服务在**所有应用之上**画一块窗口，
于是可以在挖孔周围画一枚胶囊，把系统里散落的信息收拢到同一个位置：

- 播放音乐时展开成卡片：封面、歌名、歌手、进度、上一首/下一首，右侧三行歌词跟着走；
- 来通知时弹出一枚小胶囊，左侧是**应用真实图标**（`EXTRA_LARGE_ICON` → `getLargeIcon()` → 应用图标兜底）；
- 插电时自动展开充电卡，显示电量环与快充状态，几秒后收成一枚 `⚡ 正在充电 82%` 的小胶囊；
- 空闲时留一枚小胶囊，点一下展开快捷面板（手电筒、静音、计时器、音乐）。

没有服务器、没有账号、没有统计 SDK。歌词来自公开接口，只缓存在本机。

**通用适配**：不绑定任何机型。安装包在运行时读取状态栏高度与挖孔坐标——
顶部居中的挖孔 / 刘海就贴上去，左上角的小孔不跟随，没有挖孔则贴在状态栏下沿；
宽度随屏幕夹取、高度随状态栏收敛，手机、平板、折叠屏用的是同一套逻辑。

## 特性

| | |
|---|---|
| **音乐岛** | 封面取色、实时进度、拖动进度条、播放/暂停/切歌；收起态保留封面与歌名 |
| **滚动歌词** | 三行歌词窗，当前句清晰、上下句随距离模糊；句间平滑上移，不是硬切行 |
| **真实通知图标** | 优先大图标，取不到再用应用图标，最后才退回小图标 |
| **充电** | 插入自动展开，识别快充，显示电量环；拔线即收起 |
| **常驻胶囊** | 空闲也留在顶部，点击展开快捷面板；可在设置里关闭 |
| **主题** | 深色 / 浅色 / 毛玻璃 / 跟随封面四种，插画封面铺底而不是死黑 |
| **零窗口跳动** | 绘制层整屏固定、尺寸永不变化，收回时不会横向弹一下（见 `CollapseTest`） |
| **通用适配** | 不认机型，只认状态栏高度与挖孔坐标；无挖孔、居中挖孔、刘海、平板共用一套布局（见 `AdaptiveLayoutTest`） |
| **省电** | 弹簧静止后停止逐帧重绘，收起态是静态画面 |

## 截图

| 音乐卡 | 浅色主题 |
|---|---|
| ![音乐](docs/screenshots/music.png) | ![浅色](docs/screenshots/music-light.png) |

| 常驻胶囊 | 充电 |
|---|---|
| ![常驻](docs/screenshots/always-on.png) | ![充电](docs/screenshots/charging.png) |

| 通知 | 歌词滚动 |
|---|---|
| ![通知](docs/screenshots/notification.png) | ![歌词](docs/screenshots/lyrics.png) |

> 截图取自一台 Android 13 平板；胶囊的尺寸与位置按屏幕密度和状态栏高度实时换算，其它设备上比例一致。

## 安装

1. 到 [Releases](../../releases) 下载最新的 `SmartIsland-x.y.z.apk`（Android 8.0 / API 26 以上）；
2. 安装后打开应用，按首页引导依次开启：
   - **无障碍服务**（必需）——用来画胶囊；
   - **通知使用权**（必需）——用来读通知与媒体会话；
3. 可选装 [Shizuku](https://shizuku.rikka.app/)：授权后，被系统悄悄关掉的无障碍开关可以自己写回来，
   不用每次进设置手动点。

第一次使用建议在「功能 → 音乐 → 模拟播放」里试一遍，不依赖任何播放器就能看到完整效果。

## 从源码构建

没有用 Gradle。仓库里是一套 `aapt2 → javac → d8 → zipalign → apksigner` 的脚本，构建链更短、更好读。

**依赖**

- JDK 17 或更高
- Android SDK：`build-tools;34.0.0` + `platforms;android-34`

**构建**

```bash
git clone https://github.com/shiroko-fo-CN/Android-Smart-Island.git
cd Android-Smart-Island
export ANDROID_SDK_ROOT="$HOME/Android/Sdk"   # 或 macOS: ~/Library/Android/sdk
./build.sh
# 产物：build/SmartIsland-1.9.0.apk
```

`build.sh` 会自动在 SDK 里挑版本号最大的 build-tools；也可以用 `API_LEVEL` / `BUILD_TOOLS` 指定。
首次构建会在 `.keystore/` 生成一个调试签名（已被 `.gitignore` 忽略），**只用于自己安装，不要用它上架**。

**关于字体**：设置里的「华康娃娃体」是商业字体，仓库不包含 `res/font/wawa.ttf`。
想启用它，把字体文件放到 `res/font/wawa.ttf` 再构建即可；没有这个文件时自动回落系统字体，功能不受影响。

## 它要了哪些权限

| 权限 | 用途 | 能不能不给 |
|---|---|---|
| `BIND_ACCESSIBILITY_SERVICE` | 画悬浮胶囊、展开/收起、接收手势 | 不能，核心机制 |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | 读通知标题/图标、读媒体会话（歌名、封面、进度） | 不能，音乐与通知都靠它 |
| `POST_NOTIFICATIONS` | 前台服务保活时显示常驻通知 | 可以拒绝 |
| `WRITE_SECURE_SETTINGS` | 仅 Shizuku/adb 授权后可用：恢复被系统关闭的无障碍开关 | 可以不给，只是要手动重开 |
| `VIBRATE` / `FLASHLIGHT` / `ACCESS_NOTIFICATION_POLICY` | 触感反馈、快捷面板手电筒、静音开关 | 可以不给 |
| `INTERNET` | 拉取歌词（LRCLIB / 网易云公开接口） | 可以断网，只用本地缓存 |

应用不申请位置、通讯录、存储、相机等任何与功能无关的权限。

## 项目结构

```
src/com/dynamicisland/smartisland/
├── IslandAccessibilityService.java   双窗口：整屏绘制层 + 透明手势层
├── IslandView.java                   所有绘制与手势（胶囊、卡片、歌词、弹簧）
├── IslandController.java             全局状态（当前卡片、歌曲、通知、电量）
├── DeviceProfile.java                运行环境（机型、SDK、屏幕 dp/dpi），不做机型判断
├── MediaBridge.java                  MediaSession 轮询与歌词触发
├── Lyrics.java                       歌词匹配（LRCLIB → 网易云）、解析、缓存
├── IslandNotificationListener.java   通知监听与图标优先级
├── AccessibilityGuard.java           无障碍开关被系统关闭后的自愈
├── ShizukuBridge.java                Shizuku 授权与 WRITE_SECURE_SETTINGS 调用
├── Blur.java                         预乘 alpha 的盒式模糊
├── Spring.java                       近临界阻尼弹簧
├── SettingsStore.java                设置项
└── MainActivity.java                 设置页
res/drawable-nodpi/                   封面与插画（演示素材，可替换）
libs/                                 Shizuku 官方 client 库（Apache-2.0）
```

## 已知限制

- 在 Android 13 / 14 的多台设备上验证过；不同 ROM 的挖孔形状、状态栏高度、后台策略仍有差异，
  如果位置或尺寸看起来不对，欢迎提 Issue 附机型与截图；
- 部分播放器不暴露 `MediaSession` metadata，歌词会显示「暂无歌词」；
- 系统限制下，某些应用的通知（前台服务、小组件）不会回调给监听服务；
- 竖屏全屏视频时胶囊仍然在顶部，这是常驻模式的取舍，可以在设置里关掉常驻。

## FAQ

**会被封号吗？**
不会。它不修改任何应用、不注入进程，只是读系统公开的通知与媒体会话，再画一层自己的窗口。

**耗电吗？**
静止时不重绘；音乐播放时按帧刷新歌词与进度。实测待机额外耗电极低，但不同 ROM 差异较大。

**为什么不用 Shizuku 直接改系统？**
Shizuku 只用于「把无障碍开关写回来」这一件事。真正画界面仍然走官方无障碍 API，卸载后系统干净。

**支持 iPhone 那种「点一下展开成大卡片」吗？**
支持。点胶囊展开，点卡片外或按返回收起。

## 致谢

- [Shizuku](https://github.com/RikkaApps/Shizuku) — 无需 root 的权限代理（Apache-2.0）
- [LRCLIB](https://lrclib.net/) — 开放的歌词库
- 插画素材由 AI 生成，仅作演示，可自由替换

## 免责声明

这是一个独立的个人项目，面向所有运行 Android 8.0 以上的设备，不隶属于任何厂商，也不针对某一款机型做定制。
「灵动岛 / Dynamic Island」是 Apple Inc. 的产品设计名称，本项目是 Android 平台上的独立实现。
截图中的歌词仅用于展示界面效果，歌词版权归原作者与版权方所有；本项目不存储、不分发歌词文本。

## License

[MIT](LICENSE) © SmartIsland contributors
