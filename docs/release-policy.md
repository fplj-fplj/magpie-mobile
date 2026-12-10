# Release 发布规则

`Build signed APK` 的构建 job 完成固定源码、ARM64 核心、APK 编译、固定签名、载荷哈希和运行时探测后，会把签名 APK 与证据保留在对应 Actions run。所有适配、测试、构建、签名和发布均在 GitHub Actions 执行。

## 自动上游发布

默认分支上的 `Sync stable Magpie upstream` 每六小时检查一次已正式发布的稳定版本（UTC 的 00:17、06:17、12:17、18:17；GitHub 的定时调度可能延迟）。`MAGPIE_UPSTREAM_SYNC_ENABLED=true` 启用定时任务；手动运行同一工作流也执行完整链路。

1. 从维护分支 `rikkahub-provider-layout` 读取锁文件，固定目标 tag 的完整 revision，三方合并 Android host 适配并验证源码和 overlay 的 SHA-256。无法识别的合并冲突保留报告并停止。
2. 自动递增应用 `versionCode` 和移动端版本 patch，更新上游版本后缀与本次 Release 说明。候选分支同时包含目标 tag 和维护分支基线 SHA；重复运行只复用内容及父提交相同的候选，避免覆盖已有修改。
3. 显式派发候选完整提交的 `Validation`，等待最新可信 attempt 的 `regression` 与 `runtime-emulator` 均实际执行成功。失败、跳过、旧提交或旧 attempt 均不满足门禁。
4. 确认维护分支仍在生成时的基线，以普通 fast-forward 推进到已验证候选。基线变化或非 fast-forward 均停止，不强制覆盖。若 push 触发了新一轮 Validation，再等待同提交最新 attempt 成功。
5. 自动派发该提交的签名构建并设置 `publish_release=true` 和 `upstream_auto_release=true`。固定签名证书、APK 内核心与本轮核心哈希、ARM64 载荷及运行时探测全部通过后，发布 job 才能开始。
6. 自动发布额外核对维护分支和候选分支仍指向该提交、版本与锁文件及 build-info 一致、版本号及 `versionCode` 均高于当前 Latest。上传附件后再次核对分支与 Validation，再公开并提升 Latest。

整个同步任务串行执行，避免多个定时任务相互覆盖。候选已推进维护分支但构建或发布中断时，下次无更新检查会识别自动适配提交并继续验证与发布；已公开版本重新核对成功的 Validation／签名构建、固定 tag、四附件及原始 Actions 签名产物中的 APK／核心说明摘要，不重新构建或覆盖。原始证据缺失或过期时停止恢复。维护分支随后出现其它提交时，需要重新生成适配候选。

Robolectric 的测试用 Android 运行库由其独立下载器解析，不使用 Gradle 的仓库列表。JVM 测试显式使用与 Gradle 一致的 Maven Central Google 镜像，避免默认 `repo1.maven.org` 的 HTTP 429 让整个 Android 单元测试阶段在启动前失败。

## 通用发布门禁

普通 push 保留构建产物。手动发布仍可运行 `Build signed APK` 并勾选 `publish_release`；手动模式保留旧版恢复和 `latest_mode` 选择。

publish job 只使用本轮构建并校验过的产物，先创建 `v<versionName>-<sha8>` 草稿，上传并核对全部四项附件的名称、大小与 SHA-256。附件完成后再次检查同一提交的最新 Validation run／attempt，只有它仍与 build-info 记录的已通过 attempt 一致，才会立即公开。草稿允许重试补传；既有公开 Release 不覆盖附件或移动 tag。

手动模式的 `latest_mode=auto` 只在新版本号严格高于当前 Latest 时提升 Latest；恢复旧版本或同版本不同提交时保留当前 Latest。`latest_mode=latest` 与 `keep-current` 可显式覆盖；`keep-current` 在不存在 Latest 时失败。自动模式必须提升 Latest，不能使用 `keep-current`。公开前和公开后均读取 `/releases/latest` 核对实际状态；已有公开版本还必须不是 prerelease，状态不符时失败而不是报告虚假成功。

`Validation` 继续独立运行 JVM、Go、插件和 Android 模拟器回归。验证失败会保留报告，也不会删除已经通过签名与载荷检查的 Actions 产物；发布门禁会拒绝把未验收候选放到 Release。Release 说明与 build-info 记录实际通过的 Validation attempt 链接。

Release 页面只保留当前可用 Latest，以及明确需要长期保留的正式版本。同一功能的中间修复、失败构建和候选 APK 不再保留在 Releases；历史构建仍可从 Actions run 追溯。

## 受限 Release 清理

清理只能通过 `scripts/cleanup-releases.py` 执行，必须逐个列出需要保留的 Release tag，并包含当前 Latest。脚本默认只打印 `KEEP`、`DELETE` 和 `DRY RUN` 计划；没有显式确认不会修改任何对象。

当前应保留：

- Latest：`v0.1.79-upstream-v0.1.5643-f9aba035`
- 长期版本：`v0.1.62-chat-session-clipboard-fixes-90971632`

0.1.79 的精确提交验证、正式签名发布与四项公开附件核对已完成，详见 [0.1.79 验收记录](bugfixes-0.1.79.md)。本次未执行旧 Release 清理，0.1.78 暂仍保留。以后清理时先运行 dry-run 核对计划；执行前须下载并核验 Latest 与长期保留版本的 APK/checksum：

```sh
GH_TOKEN=... python3 scripts/cleanup-releases.py \
  --repository fplj-fplj/magpie-mobile \
  --keep v0.1.79-upstream-v0.1.5643-f9aba035 \
  --keep v0.1.62-chat-session-clipboard-fixes-90971632
```

历史 0.1.78 发布时，GitHub `/releases/latest` 与按 tag 查询均确认 0.1.78 正式 Release，但 `/releases` 集合接口没有及时列出它。清理脚本现以 Latest 接口的完整对象补齐列表，并在同 tag 出现不同 Release ID 时安全中止。该修复的 GitHub Actions [Validation `46936551654`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46936551654) 三个 job 均通过。dry-run 计划保留 0.1.78 和 0.1.62、删除 0.1.77；执行后仅删除 0.1.77 Release object，Git tag `v0.1.77-upstream-v0.1.5336-67751f5a` 仍存在。0.1.78 和 0.1.62 的公开 APK 均重新下载核验，分别为 114,875,644 bytes／SHA-256 `ccf544faa437d1d2918521694a311810ee79bbf1e269e65a30a820305455046a` 与 103,617,204 bytes／SHA-256 `af2e84bf4ad8dea641f35f3bac82491baa382108c26155f4403ad2ef42483d8a`，均与各自的公开 checksum 一致。

最近一次旧版清理后，Release 页面保留了当时的 0.1.77 Latest 与 0.1.62 长期版本；旧 Git tags 保留。0.1.77 APK 为 114,572,548 bytes，SHA-256 `1a62f4c78efda7e50f2ed28ab2cb3cb55aa330472c5e88f60bb4dc82a32891db`。0.1.76 APK 为 114,500,404 bytes，SHA-256 `c409c3986f484efc5f9fee57e4cec9f59079b5969188babf7f403b6d401215f8`。两版公开 checksum 均与对应 APK 匹配。

以后需要清理时，先运行 dry-run 核对计划，再使用：

```sh
GH_TOKEN=... python3 scripts/cleanup-releases.py \
  --repository fplj-fplj/magpie-mobile \
  --keep v0.1.79-upstream-v0.1.5643-f9aba035 \
  --keep v0.1.62-chat-session-clipboard-fixes-90971632 \
  --apply --confirm 'DELETE RELEASE OBJECTS'
```

如果当前 Latest 不在保留列表、任一保留 tag 不存在、存在未保护的草稿，或清理期间 Latest 发生变化，脚本在删除前失败。脚本只调用 Release object 的 `DELETE /releases/{id}`，不调用 Git ref／tag 删除接口，因此不删除任何 Git tag。中途失败后重新运行默认 dry-run 核对剩余对象。
