# 0.1.78 验收记录

## 候选内容

- 应用版本：`0.1.78-upstream-v0.1.5418`，versionCode `79`。
- 上游：Magpie `v0.1.5418`，revision `70330232f85adf02fb6ee427e5b5eb57ebdcd83b`，Android 宿主核心 `0.1.5418-androidhost.4`。
- 上游修复机构自有登录成员被错误关闭，以及挂起请求在读取模型后使用错误路由模型的问题。同步保留 Android 宿主策略与上游容器网关模式。
- 聊天空状态提供可编辑的提问起点，点击仅填入草稿；窄屏与 IME 显示时隐藏建议。新 Android 仪器用例验证点选建议不会自动执行发送。
- CI 修复：Gradle 重试匹配规则遗漏 Robolectric/Maven 返回的 `HTTP response code: 429`。现在识别 429/5xx 并在有限次数内重试，`scripts/test_gradle_with_retries.py` 覆盖首次 429、再次成功的流程；验证与签名构建工作流都会执行该回归检查。

## 最终验证与签名产物

待最终版本提交的 GitHub Actions 完整 Validation 和签名构建通过后补录，包括准确提交 SHA、run 链接、JVM/Android/Go 报告统计、APK 签名证书、载荷摘要和公开 Release 校验。
