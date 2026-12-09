# 0.1.80 发布验收记录

当前验证候选为 `0.1.80-upstream-v0.1.6061` / versionCode `81`，上游 revision `c2c450eee05f5cf11994a22e2f71eccd9998ff78`，Android 宿主核心 `0.1.6061-androidhost.4`。全部构建、测试和签名验收均在 GitHub Actions 执行；此候选尚未发布。

## 2026-12-08 Actions 修复与稳定版跟进

[定时同步 `48079541153`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48079541153) 在适配 `v0.1.5941` 时失败：上游给插件宿主加入连续重启退避，与 Android 的凭据刷新入口同时修改 `internal/plugin/host.go` 中的 `getLocked`。同步器只识别这两段已审阅代码的确切冲突，保留完整上游退避分支，并在其前处理 Android 凭据刷新；未识别的变化继续保留冲突并中止。准备期间上游先后发布了 `v0.1.5951` 和 `v0.1.5954`，本候选固定到后者。

插件文件反复变化时仍复用尚在退避期的宿主。Android 专用 Key 临近过期或用户显式恢复连接时，后续调用立即切换宿主，旧请求继续沿原有 retire 路径结束；凭据刷新不等待插件文件变化的退避。新增回归同时检查普通变化的退避和凭据变化的立即切换，Actions 使用固定哈希的 Bun 执行这些检查及上游相关用例的 race 回归。

上游新增 `stateGatewayMode`，管理页每次读取状态时会重新判定网关模式。Android 分支复用启动时的宿主模式判定，避免无本机 Agent 的手机在刷新后隐藏管理功能；显式开关与 `--gateway` 的优先级继续保留。新增 Android 宿主回归覆盖自动模式、显式开关、启动参数及状态读取已发现 Agent 的情况。

`v0.1.5954` 进一步修复旧会话缓存首次读取后的二进制改写，优化分组价格读取，并允许有 Memory 权限但限制模型的 Key 读取 Library 技能，继续拒绝受 MCP 列表限制的 Key。Actions 显式加入上游的缓存改写、价格读取复用和技能权限回归，并分别保留报告；会话缓存检查使用 Android host 编译标签。

[Validation `47585662700`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/47585662700) 的 Android 报告记录 35 项中 1 项失败，异常为 `performMeasureAndLayout called during measure layout`，发生在提供商用例的初始 `setContent`，尚未执行草稿编辑。后续 `v0.1.5833` 和 `v0.1.5901` 分支虽已通过完整 Validation，但不据此宣称该测量时序已经修复。本候选先让外层界面完成挂载，再显示会发起异步读取的提供商面板；保留全部既有断言，并在完整套件后增加三轮独立提供商回归，以 Actions 的实际结果评估这项修正。

`v0.1.5954` 候选提交 `89f5c0fc0ff47a72bd30d011f516c649fb274f3f` 的 [Validation `48113421435`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48113421435) 已通过：JVM 1,155 项、Android 完整套件 35 项及三轮提供商用例各 10 项均无失败、错误或跳过。插件凭据到期与显式恢复用例、上游重启退避用例在 Bun race 阶段实际执行并通过；新增 gateway-mode、会话改写、价格读取和技能权限用例通过。早先的 Go 阶段因尚未准备 Bun，跳过了两项凭据子用例与一个消息用量用例；下一候选将 Bun 准备移到全部 Go 回归之前。

该提交的[签名构建 `48113573614`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48113573614) 已通过，未发布 Release。APK 为 117,026,392 bytes，SHA-256 `12d0ebe2903c01c5c6083ffe4adf005af7926e8d856a5acb425375b6f0bf2f9b`，独立 APK artifact 与签名 bundle 内 APK 相同，ZIP 摘要与 GitHub artifact digest 一致；固定证书、APK 内 ARM64 核心与 CI 重建核心一致性及 Go/Bun 载荷检查通过。

同步工作流在无需更新时仍进入依赖 adapt 输出 code 的后续步骤，原因是跳过步骤的空输出与数值零的比较。维护分支与默认分支现均要求 adapt outcome 为 success；默认分支[同步运行 `48113678822`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48113678822) 已确认锁为最新版时正确跳过后续生成、PR 与构建派发。

2026-12-08 17:16 UTC 上游发布 `v0.1.5955`，仅将 Cursor mover 的插件最低版本从 `0.2.75` 提升为 `0.2.78`，对应工具返回图片保留在工具结果中的插件修复。提交 `064fbddfedb03a8c3ee5a9bec7ae889d478377b1` 的 [Validation `48119581601`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48119581601) 与[签名构建 `48119694353`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48119694353) 均通过。JVM 1,155 项、Android 完整套件 35 项及三轮提供商用例各 10 项均无失败、错误或跳过；归档 Go 与 race 报告没有跳过用例，凭据刷新、消息用量和 Cursor 迁移回归实际通过。APK SHA-256 为 `3042dc9b6f2d821bea0f6d6259f78022441328c9e56da13dfbc8734370c031dd`，独立 APK 与签名 bundle 内 APK 相同，两个 ZIP 摘要均与 GitHub artifact digest 一致；没有发布 Release。

## 2026-12-09 跟进 v0.1.6044

2026-12-09 15:59 UTC 发布的稳定版 `v0.1.6044` 已在候选提交 `bfef25805b1f0f562fb30fd190eb3382448d09a4` 通过完整验证；本版本没有发布 Release。

上游宿主退休前先与调用接纳同步，尚未发出的调用交给替代宿主；这与 Android 凭据刷新使用的 retire 路径直接相关。Actions 将三个上游停止/交接用例与现有凭据刷新、退避用例一起执行 race 检查。中间件在超时后退出本次请求，后续调用不会被前次迟到的中断影响；Actions 另执行五项上游超时、慢调用和恢复用例并归档 JSONL。

其余上游更新包含网关请求解析与缓存优化、搜索和 web_fetch 协议兼容、插件用量字段及共享目录扫描优化。这里只记录已纳入的源码行为；第三方真实账号与 ARM64 真机未在本次流程中验证。

## 2026-12-09 跟进 v0.1.6049

随后发布的 `v0.1.6049` 新增网关调用 Key 的模型选择范围限制、未展示的卡片不得提前启动流，以及共享消息 ID 的会话归并修复；同时修复终端问题被拆分读取或重复读取时重复应答、额度后台读取时钟问题，并改进 Smart Create 对多个请求名的展示。从 6044 三方适配无冲突，继续保持 13 个源码补丁和 29 个 overlay。

Actions 显式加入 gateway 卡片时序、caller-key 模型与账户路由、跨文件 session 消息、terminal 多次读取，以及 provider quota clock 的回归用例。该版本已由 `bfef25805b1f0f562fb30fd190eb3382448d09a4` 完成完整 Validation、签名构建和产物核验；没有发布 Release。

## 2026-12-09 跟进 v0.1.6057

上游 `v0.1.6057`（`2b3a84539cef4763bafa8e3097b75af019623e23`）新增严格分组在账户消失时拒绝会话、保存 affinity 流、Grok URL memo、Bili 通道检测与余额历史保留修复。从 `v0.1.6054` 三方适配仍无冲突，继续保持 13 个源码补丁和 29 个 overlay，核心版本为 `0.1.6057-androidhost.4`。

Actions 追加 strict routing、DSH 压缩切换、Grok/Bili、余额历史、插件续期保活、中间件容量及日志行为回归，并将跨 package 的 sessions、tuidrive 与 quota 用例分别按所属 package 执行。

本候选尚未完成 Actions Validation、签名构建和产物核验；不发布 Release。

## 2026-12-09 跟进 v0.1.6059

上游 `v0.1.6059`（`66b85196160e7a2168bbc1f2afff6aa06955fda4`）将 Codex 应用的三秒后台检查改为仅在结果可能变化时构建 agent，并在 Windows 上就地计算环境哈希；同时修复网关近容量检查对读取 turns 的计数。从 6057 三方适配无冲突，继续保持 13 个源码补丁和 29 个 overlay，核心版本为 `0.1.6059-androidhost.4`。

本候选尚未完成 Actions Validation、签名构建和产物核验；不发布 Release。

## 2026-12-09 跟进 v0.1.6060

上游 `v0.1.6060`（`cd3efe774b1f71e15aad6b98a17badcdf1777256`）在没有 Claude 账户时跳过系统代理指纹检查，避免后台轮询启动 macOS `scutil`；从 6059 三方适配无冲突，继续保持 13 个源码补丁和 29 个 overlay，核心版本为 `0.1.6060-androidhost.4`。Actions 将 `TestKeepAsksNothingWithoutChoices` 纳入共享 egress 回归，验证无账户时不读取网络指纹。

本候选尚未完成 Actions Validation、签名构建和产物核验；不发布 Release。

## 2026-12-09 跟进 v0.1.6061

上游 `v0.1.6061`（`c2c450eee05f5cf11994a22e2f71eccd9998ff78`）让保留请求共享重复数据块，降低长会话内存使用，并补充 Windows bridge 会话保留说明。从 6060 三方适配无冲突，继续保持 13 个源码补丁和 29 个 overlay，核心版本为 `0.1.6061-androidhost.4`。Actions 将 `internal/maskrec` 的重复块共享回归纳入验证。

首轮 Validation 因 runner 在 Maven 依赖下载期间出现瞬时 `HttpURLConnection` I/O 错误而失败，未发现源码断言回归；同一提交的第二次尝试 [Validation `48413990813`（attempt 2）](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48413990813/attempts/2) 的 `regression`、`runtime-emulator` 和 ARM64 能力检查均成功。JVM core＋app 共 1,155 项，失败、错误、跳过均为 0；Android 完整套件 35 项及三轮独立 ProviderPanel 回放各 10 项同样全部通过。`internal/maskrec` 的三个新增回归实际执行并通过，插件宿主 race、官方插件 smoke、Android Go/Bun 运行时探针及核心载荷检查均有成功报告。

同一提交的[签名构建 `48413990477`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48413990477) 的 `build` 成功，`publish` 按 `publish_release=false` 跳过，未发布 Release。签名 APK 为 117,205,880 bytes，SHA-256 `19369103265ff59fa3ca7e601a89d1e2f4095e08de0c7b58795b85b1d2225daf`；独立 APK 与 signed bundle 中的 APK 字节一致。固定签名证书 SHA-256 为 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6`，CI 重建的 ARM64 核心 SHA-256 为 `b386449f6c4fb543b30be375eeaa48ab9e763e495ef95b5c20f7476d17551a24`，APK 内核心匹配且 ARM64/Bun runtime probe 无问题。APK artifact digest 为 `sha256:c4b20951b0e923567d6cdc92677d269fa98fa44b9cd84c2a584a291deb43b406`，signed bundle digest 为 `sha256:6406efb85e8430fc6102ead7f623da32f4edc7435553a46dfd9ec908236221b0`，Room schema digest 为 `sha256:e90a7776da6575f8860a0625498dba08e9ca1f000e8c6ef94644e16db9e7b39c`。

维护分支的[同步无更新检查 `48413992436`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/48413992436) 成功，锁定 `v0.1.6061` 时正确跳过生成、PR 和构建派发。当前候选不发布 Release。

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

已核验源码提交 `e7e381306f1829d80b648815c8288727c1bdb2bd` 的上述 Validation attempt 2；报告中的 JVM、Go、race、插件和 Android XML/JSONL 结果均为实际执行结果。本地不运行编译、构建或测试。

## 签名构建与 Release

已核验同一源码提交的签名 APK、签名证书、ARM64 核心和 Bun 载荷摘要；`publish_release=false`，此候选尚未发布 Release。
