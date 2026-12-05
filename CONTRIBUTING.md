# Contributing

感谢愿意花时间。这个项目的目标是「一枚安静的胶囊」，所以改动请优先考虑：**不打扰、不耗电、不越权**。

## 提 Issue

- **Bug**：请附机型、Android 版本、ROM、复现步骤；能截图/录屏最好。涉及布局偏移的，请说明屏幕分辨率与 dpi；
- **功能建议**：先说清楚使用场景（什么情况下觉得缺了什么），再谈实现；
- **不确定是不是 Bug**：直接开 Discussion 或 Issue，标注 `question`。

## 改代码

1. Fork → 新建分支（`fix/collapse-jitter`、`feat/lyrics-offset` 之类）；
2. 保持现有风格：Java 8 语法、4 空格缩进、中文注释解释「为什么」而不是「做了什么」；
3. 涉及动画/布局的改动，请在 PR 里附上改前改后的帧序列或数值（这个项目的历史 bug 大多出在「看起来对了」）；
4. 提交前本地构建通过：

```bash
ANDROID_SDK_ROOT="$HOME/Android/Sdk" ./build.sh
```

5. PR 描述里写清楚：改了什么、为什么这么改、怎么验证的。

## 不要做的事

- 不要引入统计/崩溃上报 SDK、不要加网络请求到自有服务器；
- 不要新增与功能无关的权限；
- 不要提交 `build/`、`*.apk`、签名文件，或 `res/font/wawa.ttf`（商业字体，版权原因不入库）；
- 不要用 Hook / Xposed / 注入系统进程的方式实现功能——这个项目只走官方 API。

## 代码结构速查

| 想改什么 | 看哪里 |
|---|---|
| 胶囊/卡片的外观与动画 | `IslandView.java`（`onDraw`、`computeTargets`、各 `drawXxx`） |
| 什么情况下显示哪张卡 | `IslandController.java` + `IslandView.visibleTarget()` |
| 窗口与手势层 | `IslandAccessibilityService.java`（`addIsland`、`onContentFrame`） |
| 歌词匹配与缓存 | `Lyrics.java` |
| 媒体会话 | `MediaBridge.java` |
| 设置项 | `SettingsStore.java` + `MainActivity.java` |

## License

提交的代码默认以 [MIT](LICENSE) 授权。
