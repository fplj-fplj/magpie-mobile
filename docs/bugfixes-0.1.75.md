# 0.1.75 上游适配与验收

## 当前候选

- 上游目标：Magpie `v0.1.5321`；revision 与 Android 核心版本在 PR #25 完成后记录。
- Android 应用候选 `0.1.75-upstream-v0.1.5321`，versionCode 76。
- 5320 引入的群组成员互审、组内回合排名显示、按图片数量路由、更长初始任务上下文及压缩模型保持行为一并包含于该适配。
- 上游适配 PR #25 正在验证，合并提交与实际清单待确认。

## 已完成的上游候选验证

- 5320 前一候选的验证结果留在 Actions；最终 5321 PR 和升版提交须重新完成三项验证后再记录。

## GitHub Actions 依赖限流修复

- Validation 的 Android 测试 APK 曾因 Maven Central 对 OkHttp 返回 HTTP 429，在 `:core:compileKotlin` 依赖解析阶段失败；对应源码和测试未报告错误。
- 增加 `scripts/gradle-with-retries.sh`，仅对 HTTP 429/5xx、Gradle 的暂时性 `Could not find group:artifact:version` 表现和明确网络暂态错误重试，最多三次，其余失败保留原退出码；Validation JVM、模拟器 APK 与签名 Release 构建统一调用它。
- 对三个仓库的 Gradle plugin 与 dependency resolution repositories 增加 `maven-central.storage-download.googleapis.com` 镜像，优先于 Maven Central；本地只读 HEAD 请求确认 OkHttp 4.12.0 POM 返回 HTTP 200。
- Action 首版修复提交 `72851e03ed8dd8df68d2a2cc8f705628ac81bb4a` 的 Validation run `46756886592` 全部成功，JVM regression 与 Android 模拟器通过。后续 Actions 证实连续 429 仍需镜像 fallback；最终结果待 5321 验收。

## 启动偏好状态顺序

- 最终 SHA 首轮验证中，`AppShellViewModelTest.restoresPreferencesButDoesNotReadCatalogOrStartGatewayOnItsOwn` 暴露出初始化时先写入 `preferences.ready=true`、再恢复页面和主题的状态竞态，短暂状态把已保存的 CHAT 错报为默认 GATEWAY。
- 将 ready 偏好、保存页面和主题合并到同一次 `StateFlow` 更新；页面或主题已被用户触碰时仍保留用户当前选择。用现有回归断言再次验证这一原子状态。
- 修复提交与 Actions run 将在完成后记录；本地不运行该测试。
- Android 依赖被仓库限流时，Gradle 也可能只输出 `Could not find group:artifact:version` 而不暴露 HTTP 状态。重试识别规则已覆盖该日志形式；最终 Action 运行将验证修复。

## 最终提交发布记录

待版本候选提交完成同 SHA 的完整 GitHub Actions Validation、签名候选核验与正式 Release 后补入实际 run、tag、Latest 状态和 APK SHA-256。

本地不运行编译、构建或测试；以上运行全部由 GitHub Actions 执行。
