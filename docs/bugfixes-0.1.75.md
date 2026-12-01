# 0.1.75 上游适配与验收

## 当前候选

- 上游：Magpie `v0.1.5320`，revision `5bcdf706d570be72779595acfb51965497741b12`。
- Android 核心：`0.1.5320-androidhost.4`；应用候选 `0.1.75-upstream-v0.1.5320`，versionCode 76。
- 上游新增群组成员互审、组内回合排名显示、按图片数量路由，以及更长的初始任务上下文；会话压缩在满足缓存和费用条件时保持原模型。
- 适配 PR #24 已合并为 `55db13c36661b327c9ad0411891e7e54f55e2f32`。变更只更新上游锁和经过审阅的移动端补丁清单。

## 已完成的上游候选验证

- Validation run `46759345878`：regression、runtime-emulator、runtime-arm64-capabilities 全部成功。
- JVM core 668 项、app 487 项，共 1,155 项通过，失败、错误和跳过均为 0。
- Android API 35 x86_64 模拟器 32 项通过，失败、错误和跳过均为 0。Go/Bun 插件运行结果为 PASS，Android Runtime 错误日志为空，运行时载荷探测正常。
- 上游 Go mobile、AndroidHost、TLS、官方与社区插件、race 回归均通过；签名候选 build run `46759351311` 成功。

## GitHub Actions 依赖限流修复

- Validation 的 Android 测试 APK 曾因 Maven Central 对 OkHttp 返回 HTTP 429，在 `:core:compileKotlin` 依赖解析阶段失败；对应源码和测试未报告错误。
- 增加 `scripts/gradle-with-retries.sh`，仅对 HTTP 429/5xx、Gradle 的暂时性 `Could not find group:artifact:version` 表现和明确网络暂态错误重试，最多三次，其余失败保留原退出码；Validation JVM、模拟器 APK 与签名 Release 构建统一调用它。
- Action 修复提交 `72851e03ed8dd8df68d2a2cc8f705628ac81bb4a` 的 Validation run `46756886592` 全部成功，JVM regression 与 Android 模拟器通过。

## 启动偏好状态顺序

- 最终 SHA 首轮验证中，`AppShellViewModelTest.restoresPreferencesButDoesNotReadCatalogOrStartGatewayOnItsOwn` 暴露出初始化时先写入 `preferences.ready=true`、再恢复页面和主题的状态竞态，短暂状态把已保存的 CHAT 错报为默认 GATEWAY。
- 将 ready 偏好、保存页面和主题合并到同一次 `StateFlow` 更新；页面或主题已被用户触碰时仍保留用户当前选择。用现有回归断言再次验证这一原子状态。
- 修复提交与 Actions run 将在完成后记录；本地不运行该测试。
- Android 依赖被仓库限流时，Gradle 也可能只输出 `Could not find group:artifact:version` 而不暴露 HTTP 状态。重试识别规则已覆盖该日志形式；最终 Action 运行将验证修复。

## 最终提交发布记录

待版本候选提交完成同 SHA 的完整 GitHub Actions Validation、签名候选核验与正式 Release 后补入实际 run、tag、Latest 状态和 APK SHA-256。

本地不运行编译、构建或测试；以上运行全部由 GitHub Actions 执行。
