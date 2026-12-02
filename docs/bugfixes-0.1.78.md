# 0.1.78 验收记录

## 候选内容

- 应用版本：`0.1.78-upstream-v0.1.5418`，versionCode `79`。
- 上游：Magpie `v0.1.5418`，revision `70330232f85adf02fb6ee427e5b5eb57ebdcd83b`，Android 宿主核心 `0.1.5418-androidhost.4`。
- 上游修复机构自有登录成员被错误关闭，以及挂起请求在读取模型后使用错误路由模型的问题。同步保留 Android 宿主策略与上游容器网关模式。
- 聊天空状态提供可编辑的提问起点，点击仅填入草稿；窄屏与 IME 显示时隐藏建议。新 Android 仪器用例验证点选建议不会自动执行发送。
- CI 修复：Gradle 重试匹配规则遗漏 Robolectric/Maven 返回的 `HTTP response code: 429`。现在识别 429/5xx 并在有限次数内重试，`scripts/test_gradle_with_retries.py` 覆盖首次 429、再次成功的流程；验证与签名构建工作流都会执行该回归检查。
- CI 修复：GitHub Actions workflow-runs API 对 `head_sha` 的筛选偶发返回空列表，即使同提交手动 Validation 已成功。Release 门禁现检查有界的近期 run 列表并在本地按完整 SHA 匹配，仍校验仓库、workflow、attempt 和必需 job；对应回归覆盖不相关 SHA。

## 最终验证与签名产物

实现提交 `aad5505cedd9539623dd6af9397a33788908c5d8` 的 GitHub Actions [Validation `46924358364`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46924358364) 和[签名候选构建 `46924371245`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46924371245) 均成功。JVM 1,155 项及 Android API 35 x86_64 模拟器 34 项零失败、错误、跳过；Go mobile、AndroidHost、发现/TLS、官方和社区插件及 race 检查通过。Android Go+Bun 运行验收通过，`android-errors.txt` 为空。后续发布尝试发现 Actions `head_sha` 列表筛选会漏报手动 Validation；修复已加入最终版本 Actions 回归流程，失败的发布尝试没有创建 Release。

签名候选版本为 `0.1.78-upstream-v0.1.5418` / versionCode 79；固定签名证书 SHA-256 为 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6`。APK 中 ARM64 Magpie 核心 SHA-256 `7e358343d1e80eb9c1c1d447a0a0cf045e18477b69121837f13b28a5a32e4ae6` 与 Actions 核心文件摘要一致，Bun 载荷存在且匹配固定摘要。此为实现提交的候选包；正式发布须对最终发布提交重新运行 Validation 和签名构建，并核验公开 Release 附件。
