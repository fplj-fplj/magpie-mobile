# 0.1.80 发布验收记录

验证候选版本 `0.1.80-upstream-v0.1.5760` / versionCode `81`。上游 Magpie 固定于 `v0.1.5760`，revision `f60ad52892c287b6b96214e6f7c15e831035c8a3`；Android 宿主核心 `0.1.5760-androidhost.4`。

模型选择器在搜索没有匹配结果时，弹出的键盘会遮住空状态。修复后按输入法 inset 调整面板可用高度，让搜索结果和空状态都留在可见区域；回归继续断言被排除的模型不存在，并检查空状态可见。

同步上游的 Android DNS 路径及 provider 重命名、合并和历史引用迁移。Actions 的 Android host Go 用例现在显式覆盖 `internal/androiddns` 和 `internal/access` 中的 DNS、provider key/model-pick 迁移检查。

Actions workflow 更新到支持 Node 24 的维护版本，并保留现有 Java 17、Go 版本、Node 22、Gradle 与缓存、artifact 参数。最终验证和签名构建必须在应用版本号、上游锁及工作流改动都确定后的同一提交上运行。

## 精确提交验证

待最终版本提交的 GitHub Actions Validation 通过后填写。本地不运行编译、构建或测试。

## 签名构建与 Release

待精确提交的签名 APK、签名证书、ARM64 核心和 Bun 载荷摘要核验通过后填写；此候选尚未发布。
