# Release 发布规则

`main` 上的每次应用或核心改动都会运行 `Build signed APK (manual release)`。构建 job 完成固定源码、ARM64 核心、APK 编译、固定签名、载荷哈希和运行时探测后，会把签名 APK 与证据保留在对应 Actions run。

普通 push 不创建 GitHub Release。准备发布一个确认可用的版本时，手动运行该工作流并勾选 `publish_release`：

1. 目标提交的最新可信 `Validation` attempt 必须完成并成功，其中 `regression` 与 `runtime-emulator` 均实际执行成功；不同提交、旧成功、缺失或跳过的必需 job 均不满足条件；
2. 用目标提交运行签名构建，确认全部签名与载荷检查通过，核对候选产物及完整运行报告；
3. 勾选 `publish_release` 手动触发正式构建与发布；人工授权和同提交运行验收须同时满足；
4. publish job 只使用本轮构建并校验过的产物，先创建 `v<versionName>-<sha8>` 草稿，上传并核对全部四项附件的名称、大小与 SHA-256。附件完成后再次检查同一提交的最新 Validation run／attempt，只有它仍与 build-info 记录的已通过 attempt 一致，才会立即公开。草稿可显式重试补传；既有公开 Release 不覆盖附件或移动 tag。
5. `latest_mode=auto` 只在新版本号严格高于当前 Latest 时提升 Latest；恢复旧版本或同版本不同提交时保留当前 Latest。`latest_mode=latest` 与 `keep-current` 可显式覆盖；`keep-current` 在不存在 Latest 时失败。公开前和公开后均读取 `/releases/latest` 核对实际状态；已有公开版本还必须不是 prerelease，状态不符时失败而不是报告虚假成功。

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
