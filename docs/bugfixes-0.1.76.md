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

最终提交为 `932095b7730d84e06023b483a771a331d01f42bd`，应用版本 `0.1.76-upstream-v0.1.5326`、versionCode 77。

- 最终 Validation [`46780516493`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46780516493) 与正式签名构建/发布 [`46783105538`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46783105538) 均成功。
- JVM core 668 + app 487 = 1,155 项；Android API 35 x86_64 32 项，失败、错误、跳过均为 0。Go mobile／AndroidHost、真实核心 smoke、TLS pin 边界、官方/社区插件和 race 回归全部通过；Android Go/Bun 登录、工具执行、中间件、异步 Hook、非流式与 SSE 通过，Android Runtime 错误日志为空。
- 正式 Release [`v0.1.76-upstream-v0.1.5326-932095b7`](https://github.com/fplj-fplj/magpie-mobile/releases/tag/v0.1.76-upstream-v0.1.5326-932095b7) 已为 Latest，含四项预期附件。
- 公开 APK 大小 114,500,404 bytes，SHA-256 `c409c3986f484efc5f9fee57e4cec9f59079b5969188babf7f403b6d401215f8`；与正式签名 Actions artifact 和公开下载文件一致。GitHub asset digest 为 `sha256:c409c3986f484efc5f9fee57e4cec9f59079b5969188babf7f403b6d401215f8`，公开 `.apk.sha256` 内容匹配。包名 `cc.fplj.magpiemobile`、versionName/versionCode、固定签名证书 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6` 和 APK 内 ARM64 核心/Bun 载荷均已核验。

本地不运行编译、构建或测试；所有验证与签名构建均由 GitHub Actions 执行。
