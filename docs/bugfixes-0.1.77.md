# 0.1.77 上游适配、聊天可用性与验收

## 候选内容

- 上游 Magpie `v0.1.5336`，revision `8913c77330d1b4e9181e615f667774e6b81b2a24`，Android 核心 `0.1.5336-androidhost.4`。
- Android 应用版本 `0.1.77-upstream-v0.1.5336`，versionCode 78。
- 上游新增按模型配置专属代理的能力。适配 PR #30（head `37e39931386bd599b2252db055fed6d505b49011`）的 Validation `46808423039` 已通过：JVM、Go/TLS、插件与 race 回归、Android API 35 模拟器和 ARM64 能力检查全部成功；该 PR 的签名候选构建 `46808426181` 成功。

## 界面与 Action 改进

- 聊天回答改为铺开阅读，不再为正文套用第二层卡片；空白聊天页说明连接／模型选择状态，并提供网关和模型提供商的直达入口。
- 输入框与外层暖纸色容器融合，去掉重复的字段描边，保留霞鹜文楷屏幕阅读字体、选择复制、键盘适配和现有触控尺寸。
- Actions 的 Gradle 仓库镜像与暂时性依赖失败重试已纳入此次完整验证；最终提交仍需单独运行 Validation 和签名构建。

## 最终提交验收与发布

- 最终提交：`67751f5a7abff357f08743cbc53b0e5a7130f880`。
- Validation [`46812011771`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46812011771) 的 regression、runtime-emulator 全部成功；JVM core＋app 共 1,155 项、Android API 35 模拟器 33 项，失败／错误／跳过均为 0。Go mobile／AndroidHost、TLS、官方与社区插件、race、Android Go/Bun 能力检查通过，Android Runtime 错误日志为空。新增首次聊天引导用例通过。
- 签名候选 APK 与正式构建／发布 run [`46851288236`](https://github.com/fplj-fplj/magpie-mobile/actions/runs/46851288236) 成功。签名 APK 的包名 `cc.fplj.magpiemobile`、版本 `0.1.77-upstream-v0.1.5336`、versionCode 78 与固定签名证书 SHA-256 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6` 核验通过。
- Release [`v0.1.77-upstream-v0.1.5336-67751f5a`](https://github.com/fplj-fplj/magpie-mobile/releases/tag/v0.1.77-upstream-v0.1.5336-67751f5a) 已公开并成为 Latest，含四项预期附件。公开 APK 大小 114,572,548 bytes，SHA-256 `1a62f4c78efda7e50f2ed28ab2cb3cb55aa330472c5e88f60bb4dc82a32891db`；与正式构建 Actions artifact 逐字节一致，公开 checksum 和 GitHub asset digest 匹配。

本地不执行构建或测试；所有编译、测试与签名构建均由 GitHub Actions 完成。
