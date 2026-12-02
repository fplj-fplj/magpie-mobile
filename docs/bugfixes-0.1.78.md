# 0.1.78 发布验收记录

## 版本内容

- 应用版本：`0.1.78-upstream-v0.1.5418`，versionCode `79`。
- 上游：Magpie `v0.1.5418`，revision `70330232f85adf02fb6ee427e5b5eb57ebdcd83b`，Android 宿主核心 `0.1.5418-androidhost.4`。
- 上游修复机构自有登录成员被错误关闭，以及挂起请求在读取模型后使用错误路由模型的问题。同步保留 Android 宿主策略与上游容器网关模式。
- 聊天空状态提供可编辑的提问起点，点击仅填入草稿；窄屏与 IME 显示时隐藏建议。新 Android 仪器用例验证点选建议不会自动执行发送。
- CI 修复：Gradle 重试匹配规则遗漏 Robolectric/Maven 返回的 `HTTP response code: 429`。现在识别 429/5xx 并在有限次数内重试，`scripts/test_gradle_with_retries.py` 覆盖首次 429、再次成功的流程；验证与签名构建工作流都会执行该回归检查。
- CI 修复：GitHub Actions workflow-runs API 对 `head_sha` 的筛选偶发返回空列表，即使同提交手动 Validation 已成功。Release 门禁现检查有界的近期 run 列表并在本地按完整 SHA 匹配，仍校验仓库、workflow、attempt 和必需 job；对应回归覆盖不相关 SHA。
- Release 清理修复：GitHub `/releases` 集合接口在新版本已是 Latest 时仍可能暂时漏列新 Release。清理器现在以 `/releases/latest` 返回的对象补齐保护列表；如果列表中同 tag 指向不同 Release ID 则中止。Actions Validation `46936551654` 覆盖列表暂时漏列 Latest 的场景并通过。

## 最终验证与签名产物

最终提交 `e17c7b5a1955053eca8c9f447c2f751eaabfa9c3` 的 GitHub Actions [Validation `46932976927`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46932976927) 与[正式构建／发布 `46934129823`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46934129823) 均成功。JVM 1,155 项及 Android API 35 x86_64 模拟器 34 项零失败、错误、跳过；Go mobile、AndroidHost、发现/TLS、官方和社区插件及 race 检查通过。Android Go+Bun 运行验收通过，`android-errors.txt` 为空。发布门禁按完整提交 SHA 找到同提交 Validation，并在上传附件后再次核验。

正式 Release [`v0.1.78-upstream-v0.1.5418-e17c7b5a`](https://github.com/fplj-fplj/magpie-mobile/releases/tag/v0.1.78-upstream-v0.1.5418-e17c7b5a) 已公开并成为 Latest，包含 APK、SHA-256 校验文件和两份构建信息。APK 为 114,875,644 bytes，SHA-256 `ccf544faa437d1d2918521694a311810ee79bbf1e269e65a30a820305455046a`。从公开 Release 下载的 APK 与 checksum 文件内容和 GitHub asset digest 一致，也与正式签名构建 artifact 完全一致。应用包名 `cc.fplj.magpiemobile`，versionCode `79`；固定签名证书 SHA-256 为 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6`。APK 中 ARM64 Magpie 核心 SHA-256 `7e358343d1e80eb9c1c1d447a0a0cf045e18477b69121837f13b28a5a32e4ae6` 与正式构建核心文件摘要一致，Bun 载荷匹配固定摘要。

Release 页面按策略保留 Latest 0.1.78 与长期版本 0.1.62；0.1.77 仅删除 Release object，Git tag 继续保留。公开下载的 0.1.62 APK（103,617,204 bytes，SHA-256 `af2e84bf4ad8dea641f35f3bac82491baa382108c26155f4403ad2ef42483d8a`）及校验文件匹配。
