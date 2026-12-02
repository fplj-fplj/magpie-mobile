# 0.1.76 上游适配与验收

## 当前候选

- 上游：Magpie `v0.1.5326`，revision `cae4eb711f156cc4d1f87bde52a21ac25c1559c9`。
- Android 核心：`0.1.5326-androidhost.4`；应用候选 `0.1.76-upstream-v0.1.5326`，versionCode 77。
- 上游新增 ZCode 对话 transcript 导入以供记忆学习；同时包含 5320 群组互审、回合排名和图片数量路由，5322 技能组同步、5324 项目同步忽略规则修复、5325 管理员运行状态提示。
- 上游适配 PR #29 已合并为 `6a4134d80559a95ba1bd462ccbc1fcc76aa3977f`；升版候选建立在其上。

## 已完成的上游候选验证

- Validation run `46776124737`：regression、runtime-emulator、runtime-arm64-capabilities 全部成功。
- JVM core 668 项、app 487 项，共 1,155 项通过；Android API 35 x86_64 模拟器 32 项通过，失败、错误、跳过均为 0。
- Go mobile／AndroidHost、TLS、官方和社区插件、race 回归通过。真实 Android Go/Bun 插件结果为 PASS，Runtime 错误日志为空，x86_64 载荷探测正常。
- 签名候选 build run `46776129657` 成功。最终版本提交仍须单独完成完整 Actions 验证与签名产物检查。

## 修复记录

- Actions 曾因 Maven Central 持续返回 HTTP 429 导致 OkHttp 依赖解析失败。Gradle plugin 和依赖仓库优先加入 Google Cloud Maven Central 镜像，并增加对暂时性 429/5xx、依赖缺失表象和网络超时的最多三次重试。
- 5325 签名构建在镜像配置下成功，Gradle 输出 `BUILD SUCCESSFUL`；未再触发 Maven Central 429。
- `AppShellViewModel` 将 ready 偏好、恢复页面和主题合并为单次状态更新，消除初始化时短暂暴露默认页面的竞态。
- 5322 最终候选 Validation 曾发现此状态竞态，修复后 5325 和 5326 的 JVM 回归均通过。

## 最终提交发布记录

待最终版本提交的完整 Validation、签名产物核验和 Release 发布完成后补入精确 SHA、run、tag、Latest 状态及 APK SHA-256。

本地不运行编译、构建或测试；所有验证与签名构建均由 GitHub Actions 执行。
