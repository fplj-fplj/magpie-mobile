# 0.1.80 发布验收记录

验证候选版本 `0.1.80-upstream-v0.1.5782` / versionCode `81`。上游 Magpie 固定于 `v0.1.5782`，revision `93c509fd49397c4d6e5327b2cd6e5a21fd08fd19`；Android 宿主核心 `0.1.5782-androidhost.4`。此为 2026-12-05 23:36 UTC 准备最终候选时检测到的最新稳定版本。

先从已发布的 `v0.1.5643` 适配到 `v0.1.5760`，随后同步工作暂停期间发布的 `v0.1.5782`。两次三方合并均无冲突，保留 13 个整文件补丁与 28 个 overlay；第二次同步见 [Actions `47583347524`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47583347524)。

模型选择器在搜索没有匹配结果时，弹出的键盘会遮住空状态。修复后按输入法 inset 调整面板可用高度，让搜索结果和空状态都留在可见区域；回归继续断言被排除的模型不存在，并检查空状态可见。

同步上游的 Android DNS 路径及 provider 重命名、合并和历史引用迁移。Actions 的 Android host Go 用例现在显式覆盖 `internal/androiddns` 和 `internal/access` 中的 DNS、provider key/model-pick 迁移检查。

`v0.1.5782` 同时带入上游网关重试、缓存与推理处理修复。Android 宿主仍由 APK 更新流程管理原生载荷；上游桌面自动更新路径保留 Android policy 早退。

Actions 另选择 54 项上游顶层用例，覆盖推理回填、缓存计数、no-channel 恢复、首 token 重试、message_start 用量、代理组、llama.cpp decision、导入 API 与语音模型。共享 gateway 和 GUI API fixture 不携带 Android 凭据，使用 `nogui` 验证共同算法；provider、netproxy 和语音模型状态使用 `nogui,androidhost`。正式 Android caller key 与 editor proof 仍由既有 Android host 回归验证，认证边界没有放宽。新增 JSONL 在失败时也上传。

首次 5782 候选的 [Validation `47584242920`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47584242920) 中，JVM 1,155 项及 Android 35 项全部通过，但跨包 Go 筛选中的 `Servers` 前缀误选了上游新增的 GUI `TestServersImportSome`，该桌面 fixture 因缺少 Android 管理凭据被拒绝。修正后 DNS 用例限制在 `internal/androiddns` 包，GUI 导入用例加入共享 `nogui` 回归；保留 Android 的 401 边界，并对修正后的精确提交重新完整验证。

Actions workflow 更新到支持 Node 24 的维护版本，并保留现有 Java 17、Go 版本、Node 22、Gradle 与缓存、artifact 参数。最终验证和签名构建必须在应用版本号、上游锁及工作流改动都确定后的同一提交上运行。

## 精确提交验证

待最终版本提交的 GitHub Actions Validation 通过后填写。本地不运行编译、构建或测试。

## 签名构建与 Release

待精确提交的签名 APK、签名证书、ARM64 核心和 Bun 载荷摘要核验通过后填写；此候选尚未发布。
