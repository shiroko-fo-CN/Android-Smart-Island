# Security Policy

## 这个项目能接触到什么

SmartIsland 依赖两项敏感授权，这里说明边界：

| 授权 | 能读到 | 不会做 |
|---|---|---|
| 通知使用权 | 通知的标题、正文、图标、`PendingIntent` | 不截取通知里的验证码/密码，不写日志，不上传 |
| 无障碍服务 | 只能看到自己绘制的窗口事件 | 不读取其他应用的界面内容（未声明 `canRetrieveWindowContent`），不代替用户点击 |

应用没有服务器，没有账号体系，不集成任何统计或崩溃上报 SDK。
歌词请求只带歌名/歌手，直接发往 LRCLIB 与网易云公开接口，响应只落本地缓存。

## 报告漏洞

请**不要**开公开 Issue。用 GitHub 的 [Private vulnerability reporting](../../security/advisories/new)
提交，或在 Issue 里只写「已通过 Security Advisory 提交」，不要贴细节。

请包含：

- 影响版本（`设置 → 关于` 或 APK 文件名里的版本号）
- 复现步骤与影响（能读到什么 / 能触发什么）
- 你的设备与 Android 版本

一般 72 小时内回复。确认后会在修复版本的 Release notes 里致谢（如果你愿意署名）。
