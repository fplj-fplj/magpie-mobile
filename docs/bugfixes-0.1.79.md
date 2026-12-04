# 0.1.79 发布验收记录

应用版本 `0.1.79-upstream-v0.1.5643` / versionCode `80`。上游固定在 `v0.1.5643`，revision `002087901b94eb4fcb9cb43a8f16d0b976f66be7`；宿主核心 `0.1.5643-androidhost.4`。此为 2026-12-04 冻结发布候选时检测到的最新稳定版本。

从 0.1.78 的 `v0.1.5418` 三方合并到 `v0.1.5641`，随后同步工作期间上游发布的 `v0.1.5643`。人工解决 `api.go` 的 boot 参数冲突，同时保留 artifactWebBase 与 Android 宿主标识；解决 `syncfiles.js` 的导出冲突，使用上游的全局 syncBar，并保留 Android 加密下载、错误反馈与重试路径。技能和 MCP 的选择传递到 Android 备份请求；浏览器回归同时检查两个选项的关闭场景。

聊天消息区根据实际内容末尾决定跟随位置，修复长回复更新时停在消息顶部的问题。手动上翻暂停跟随，显示使用现有暖色主题的“回到最新”按钮；点击后回到末尾并恢复跟随。仪器回归使用超过一屏的真实 Compose 文本布局，检查初次呈现、追加流式内容、手动上翻保持位置和点击恢复，并导出阅读与末尾两张截图。

## 精确提交验证

发布提交为 `f9aba035c0f549adbf83b0b0c1c16faf5d72f204`。GitHub Actions [Validation `47384625125`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47384625125) 的三个 job 全部成功；下载该轮原始报告后核对如下：

| 验证范围 | 结果 |
| :--- | :--- |
| JVM | 110 份 XML，共 1,155 项；失败、错误、跳过均为 0 |
| Android API 35 x86_64 模拟器 | 35 项；失败、错误、跳过均为 0，`android-errors.txt` 为空 |
| Go mobile / AndroidHost | 分别 53 / 61 项通过；分别 4 / 5 个包通过 |
| 真实核心与 TLS | 两条构建路线的聊天预设、历史、模型路由、证书和 pin 边界检查通过 |
| 官方与社区插件 | Bun 桥接、跨源重定向、工具 MCP、同步中间件、PowerContext、异步 hook、更新和取消检查通过 |
| 并发回归 | `internal/plugin` 与 `internal/gui` 的 race 检查通过 |
| Android 载荷 | 模拟器 APK 的 Go 和 Bun 载荷探测通过 |

长回复用例依次追加至 100、120、140 段，要求实际滚动偏移随内容增长；手动上翻后追加内容不改变阅读位置，点击“回到最新”后恢复末尾并隐藏按钮。下载的最终 `chat-stream-latest.png` 可见第 113 至 140 段，按钮已消失；相邻位置记录为 `firstOffset=8949`、`canScrollForward=false`，与末尾画面一致。阅读截图显示上翻后的段落及“回到最新”按钮。

Android 运行验证使用 GitHub Actions 的 API 35 x86_64 模拟器；ARM64 job 只检查 runner 能力，正式 ARM64 包核对签名及载荷，不将其描述为 ARM64 真机运行验证。

## 签名候选

同提交的[签名候选构建 `47384635148`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47384635148) 成功，候选 APK 为 115,928,904 bytes，SHA-256 `232b0dce559fda5590ffc7ba9872fb8c072d708ee9c780be28b05dff565e48a8`。该候选未直接公开，正式发布使用独立发布 run 的产物。

直接读取候选 APK 的二进制 manifest，确认包名 `cc.fplj.magpiemobile`、versionName `0.1.79-upstream-v0.1.5643`、versionCode `80`；从 APK v2 签名块提取的证书 SHA-256 为 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6`，与 Actions 固定签名核验报告一致。

APK 内 `libmagpie_exec.so` 的 SHA-256 为 `23239961cf56e1a43bf5817083f42f82daee1e945febac688ded28e1485c1530`，与 Actions 的核心摘要一致；Go 构建信息记录 Go `1.26.8`、`nogui,androidhost`、`GOOS=android`、`GOARCH=arm64` 和固定的上游 revision。`libbun_exec.so` 的 SHA-256 为 `f2970336bfccf36e4e8a408b25c627122f210e941672f184198c31f4dbd377a0`；两个 ELF 均为 AArch64。

## 正式发布与公开附件

[正式构建／发布 `47389423223`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47389423223) 的 build 与 publish 均成功，构建与 tag 均指向上述已验证的完整提交。Release [`v0.1.79-upstream-v0.1.5643-f9aba035`](https://github.com/fplj-fplj/magpie-mobile/releases/tag/v0.1.79-upstream-v0.1.5643-f9aba035) 于 2026-12-04 17:43:33 UTC 公开，`draft=false`、`prerelease=false`，`/releases/latest` 已返回该版本。

四项附件均通过无认证的公开下载，大小与 SHA-256 均和 GitHub asset digest 一致：

| 附件 | 大小（bytes） | SHA-256 |
| :--- | ---: | :--- |
| `magpie-mobile-0.1.79-upstream-v0.1.5643.apk` | 115,928,904 | `2a1abf57ac935a2c0ae94af6ecbaed1af71700727011f27f97e265edafa4011c` |
| `magpie-mobile-0.1.79-upstream-v0.1.5643.apk.sha256` | 110 | `35d20eec7617c47e2ba643655fb7d6ce3a76e86f9900cbd4dab79100a9222a7f` |
| `build-info.txt` | 900 | `48252454da21cb30a24aeb31f2573e0b20374c29c00c88ba78c84d7ced06e877` |
| `mobile-core-build-info.txt` | 10,646 | `7b6697051fc179bacfb5c8b5fc930bf8b67a0e8571a5df97e9b857a118160b92` |

公开 APK 与本轮正式签名 artifact 的 SHA-256 相同，公开 checksum 记录的文件名与摘要也一致。公开 APK 的二进制 manifest 与已独立读取的候选一致；Go/Bun 两个 ARM64 载荷摘要与候选及正式核心记录一致。正式 Actions 再次通过固定签名检查，证书与候选相同。

`build-info.txt` 记录包名、versionCode、应用／核心版本、上游 revision、发布提交、正式 run 和 Validation attempt 1；公开核心构建信息与正式 artifact 逐字节一致。正式包由发布 run 独立构建，摘要以本轮 artifact 与公开附件的核对结果为准，不沿用早先候选 APK 的摘要。

本次未执行旧 Release 清理，0.1.78 与 0.1.62 长期版本仍保留。发布后的 README、Release notes 和验收记录通过单独的文档提交更新，发布 tag 保持在已通过完整 Actions 的代码提交。

本地仅进行源码适配、静态差异审阅、Git 操作和 Actions 报告／产物读取；没有执行任何本地编译、构建或测试。
