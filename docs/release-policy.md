# Release 发布规则

`Build signed APK` 的构建 job 完成固定源码、ARM64 核心、APK 编译、固定签名、载荷哈希和运行时探测后，会把签名 APK 与证据保留在对应 Actions run。所有适配、测试、构建、签名和发布均在 GitHub Actions 执行。

## 自动上游发布

默认分支上的 `Sync stable Magpie upstream` 每六小时检查一次已正式发布的稳定版本（UTC 的 00:17、06:17、12:17、18:17；GitHub 的定时调度可能延迟）。`MAGPIE_UPSTREAM_SYNC_ENABLED=true` 启用定时任务；手动运行同一工作流也执行完整链路。

维护分支保存 Android 适配代码和上一次同步的基线。每次定时运行都重新查询上游 `releases/latest`，手动运行时将 `target_tag` 留空也会跟踪最新稳定版。锁文件记录单次构建使用的完整提交，供校验与复现。后续移动端改动也应在验证后快进到维护分支，避免下次同步遗漏这些改动。

手动勾选 `preview_only` 可以只预演合并、版本生成和适配包检查。预演不会提交、创建问题或发布。发现更新时可从运行附件下载报告、适配补丁，以及成功时的 `candidate.patch` 或合并冲突时带标记的源码。

1. 从维护分支 `rikkahub-provider-layout` 读取锁文件，解析新版本 tag 的完整 revision，三方合并 Android host 适配并验证源码和 overlay 的 SHA-256。无法识别的合并冲突保留报告并停止。
2. 自动递增应用 `versionCode` 和移动端版本 patch，更新上游版本后缀与本次 Release 说明。候选分支同时包含目标 tag 和维护分支基线 SHA；重复运行只复用内容及父提交相同的候选，避免覆盖已有修改。
3. 显式派发候选完整提交的 `Validation`，等待最新可信 attempt 的 `regression` 与 `runtime-emulator` 均实际执行成功。失败、跳过、旧提交或旧 attempt 均不满足门禁。
4. 确认维护分支仍在生成时的基线，以普通 fast-forward 推进到已验证候选。基线变化或非 fast-forward 均停止，不强制覆盖。若 push 触发了新一轮 Validation，再等待同提交最新 attempt 成功。
5. 自动派发该提交的签名构建并设置 `publish_release=true`、`prerelease_release=true` 和 `upstream_auto_release=true`。固定签名证书、APK 内核心与本轮核心哈希、ARM64 载荷及运行时探测全部通过后，发布 job 才能开始。
6. 自动发布额外核对维护分支和候选分支仍指向该提交、版本与锁文件及 build-info 一致、`versionCode` 高于当前稳定 Latest 的 build-info。预发布不要求版本名高于 Latest，不提升或替换 Latest。上传附件后再次核对分支、Validation 和 Latest，再公开预发布。

整个同步任务串行执行，避免多个定时任务相互覆盖。候选已推进维护分支但构建或发布中断时，下次无更新检查会识别自动适配提交并继续验证与发布；已公开版本重新核对成功的 Validation／签名构建、固定 tag、四附件、attempt 专属 publication-evidence 归档及原始签名 Actions artifact 中的 APK／核心说明摘要，不重新构建或覆盖。build-info 中的 Actions run／attempt 必须匹配本次选中的签名构建，且公开附件必须逐字节匹配该 attempt 的 publication-evidence artifact。原始证据缺失或过期时停止恢复。维护分支随后出现其它提交时，需要重新生成适配候选。

Robolectric 的测试用 Android 运行库由其独立下载器解析，不使用 Gradle 的仓库列表。JVM 测试显式使用与 Gradle 一致的 Maven Central Google 镜像，避免默认 `repo1.maven.org` 的 HTTP 429 让整个 Android 单元测试阶段在启动前失败。

## 通用发布门禁

`build` 与 `publish` job 只允许维护分支 `rikkahub-provider-layout` 和 `automation/upstream-*` 候选分支。默认分支保留工作流注册但不执行构建或发布 job；即使在旧 `main` 手动 dispatch，job 也会跳过，避免发布旧版本。可在允许的维护／候选分支手动运行 `Build signed APK`；`publish_release` 与 `prerelease_release` 默认均为 `true`，发布预发布并保持当前 Latest。

publish job 只使用本轮构建并校验过的产物，先创建 `v<versionName>-<sha8>` 草稿，上传并核对全部四项附件的名称、大小与 SHA-256。预发布草稿在上传前即标记为 prerelease；公开前与公开后均核对当前 Latest 未变化。附件完成后再次检查同一提交的最新 Validation run／attempt，只有它仍与 build-info 记录的已通过 attempt 一致，才会立即公开。草稿允许重试补传；既有公开 Release 不覆盖附件或移动 tag。

`prerelease_release=true` 时忽略 `latest_mode`，绝不请求提升 Latest；已有公开版本只有 channel 与请求相符、附件完全一致且 Latest 状态不变时才作为只读幂等成功。`prerelease_release=false` 时沿用稳定发布规则：`latest_mode=auto` 只在新版本号严格高于当前 Latest 时提升；恢复旧版本或同版本不同提交时保留当前 Latest。`latest_mode=latest` 与 `keep-current` 可显式覆盖；`keep-current` 在不存在 Latest 时失败。自动上游模式仍要求版本 `versionCode` 高于 Latest build-info。稳定发布公开前后均读取 `/releases/latest` 核对实际状态；channel 不符时失败而不是报告虚假成功。

`Validation` 继续独立运行 JVM、Go、插件和 Android 模拟器回归。验证失败会保留报告，也不会删除已经通过签名与载荷检查的 Actions 产物；发布门禁会拒绝把未验收候选放到 Release。Release 说明与 build-info 记录实际通过的 Validation attempt 链接。

Release 页面只保留当前可用 Latest，以及明确需要长期保留的正式版本。同一功能的中间修复、失败构建和候选 APK 不再保留在 Releases；历史构建仍可从 Actions run 追溯。

## Weekly Release 清理

`.github/workflows/cleanup-releases.yml` 每周一 04:29 UTC 自动清理，并可通过 `workflow_dispatch` 手动启动。它从维护分支读取清理脚本，先将 dry-run 计划写入 Actions summary，再应用同一计划。

清理保留最新发布的三个 Release，并额外确保当前稳定 Latest 不被删除；草稿和缺少发布时间的对象保留待人工处理。只删除 GitHub Release object，不删除 Git tag。清理步骤通过串行 concurrency 执行，并在每次删除前重新确认 Release 身份及 Latest 未变化。

这是 weekly newest-three retention policy 的唯一自动清理路径；旧的手动 tag allowlist 示例和对应版本快照已移除，避免与动态保留策略冲突。所有构建产物仍可从对应 GitHub Actions run 追溯。
