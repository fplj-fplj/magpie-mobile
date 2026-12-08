# 0.1.80 发布验收记录

当前验证候选为 `0.1.80-upstream-v0.1.5955` / versionCode `81`，上游 revision `952114c4cd66891c7732f6af61ceca30e2330591`，Android 宿主核心 `0.1.5955-androidhost.4`。全部构建、测试和签名验收均在 GitHub Actions 执行；此候选尚未发布。

## 2026-12-08 Actions 修复与稳定版跟进

[定时同步 `48079541153`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48079541153) 在适配 `v0.1.5941` 时失败：上游给插件宿主加入连续重启退避，与 Android 的凭据刷新入口同时修改 `internal/plugin/host.go` 中的 `getLocked`。同步器只识别这两段已审阅代码的确切冲突，保留完整上游退避分支，并在其前处理 Android 凭据刷新；未识别的变化继续保留冲突并中止。准备期间上游先后发布了 `v0.1.5951` 和 `v0.1.5954`，本候选固定到后者。

插件文件反复变化时仍复用尚在退避期的宿主。Android 专用 Key 临近过期或用户显式恢复连接时，后续调用立即切换宿主，旧请求继续沿原有 retire 路径结束；凭据刷新不等待插件文件变化的退避。新增回归同时检查普通变化的退避和凭据变化的立即切换，Actions 使用固定哈希的 Bun 执行这些检查及上游相关用例的 race 回归。

上游新增 `stateGatewayMode`，管理页每次读取状态时会重新判定网关模式。Android 分支复用启动时的宿主模式判定，避免无本机 Agent 的手机在刷新后隐藏管理功能；显式开关与 `--gateway` 的优先级继续保留。新增 Android 宿主回归覆盖自动模式、显式开关、启动参数及状态读取已发现 Agent 的情况。

`v0.1.5954` 进一步修复旧会话缓存首次读取后的二进制改写，优化分组价格读取，并允许有 Memory 权限但限制模型的 Key 读取 Library 技能，继续拒绝受 MCP 列表限制的 Key。Actions 显式加入上游的缓存改写、价格读取复用和技能权限回归，并分别保留报告；会话缓存检查使用 Android host 编译标签。

[Validation `47585662700`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47585662700) 的 Android 报告记录 35 项中 1 项失败，异常为 `performMeasureAndLayout called during measure layout`，发生在提供商用例的初始 `setContent`，尚未执行草稿编辑。后续 `v0.1.5833` 和 `v0.1.5901` 分支虽已通过完整 Validation，但不据此宣称该测量时序已经修复。本候选先让外层界面完成挂载，再显示会发起异步读取的提供商面板；保留全部既有断言，并在完整套件后增加三轮独立提供商回归，以 Actions 的实际结果评估这项修正。

`v0.1.5954` 候选提交 `89f5c0fc0ff47a72bd30d011f516c649fb274f3f` 的 [Validation `48113421435`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48113421435) 已通过：JVM 1,155 项、Android 完整套件 35 项及三轮提供商用例各 10 项均无失败、错误或跳过。插件凭据到期与显式恢复用例、上游重启退避用例在 Bun race 阶段实际执行并通过；新增 gateway-mode、会话改写、价格读取和技能权限用例通过。早先的 Go 阶段因尚未准备 Bun，跳过了两项凭据子用例与一个消息用量用例；下一候选将 Bun 准备移到全部 Go 回归之前。

该提交的[签名构建 `48113573614`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48113573614) 已通过，未发布 Release。APK 为 117,026,392 bytes，SHA-256 `12d0ebe2903c01c5c6083ffe4adf005af7926e8d856a5acb425375b6f0bf2f9b`，独立 APK artifact 与签名 bundle 内 APK 相同，ZIP 摘要与 GitHub artifact digest 一致；固定证书、APK 内 ARM64 核心与 CI 重建核心一致性及 Go/Bun 载荷检查通过。

同步工作流在无需更新时仍进入依赖 adapt 输出 code 的后续步骤，原因是跳过步骤的空输出与数值零的比较。维护分支与默认分支现均要求 adapt outcome 为 success；默认分支[同步运行 `48113678822`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48113678822) 已确认锁为最新版时正确跳过后续生成、PR 与构建派发。

2026-12-08 17:16 UTC 上游发布 `v0.1.5955`，仅将 Cursor mover 的插件最低版本从 `0.2.75` 提升为 `0.2.78`，对应工具返回图片保留在工具结果中的插件修复。本候选继续同步到该版本，Actions 同时覆盖上游 Cursor 迁移、已迁移插件更新及内置迁移提示回归；最终提交仍需独立通过全部 Validation 与签名构建。

## v0.1.5782 早期候选记录

早期候选为 `0.1.80-upstream-v0.1.5782` / versionCode `81`。当时上游固定于 `v0.1.5782`，revision `93c509fd49397c4d6e5327b2cd6e5a21fd08fd19`，核心 `0.1.5782-androidhost.4`；该标签是 2026-12-05 23:36 UTC 检测到的最新稳定版本。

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
