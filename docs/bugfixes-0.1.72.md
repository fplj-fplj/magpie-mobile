# 0.1.72 上游核心同步至 v0.1.5315（正式发布）

应用版本 `0.1.72-upstream-v0.1.5315`（versionCode 73），Android 核心 `0.1.5315-androidhost.4`，上游 revision `caa2a82cdcc054b507d75458dedf092b913f940f`。

- 同步 v0.1.5315 的 OpenCode/Zen 模型可见性与请求校验，以及保留账户单次 5xx 不转移到备用账户的路由修复。
- 修复 Android 原生浏览器编辑器注入 bootstrap 时对 `boot.js` 的严格匹配；上游现在把页面脚本写成 `boot.js?v=<版本>`，旧逻辑造成 Android 管理页面 HTTP 500。现在识别裸路径和带 query 的安全脚本 URL，并拒绝意外路径形式。
- 官方备份桥的 host 回归适配 `agentFiles` 选项：上游可能发送 `false`，旧版核心则可能省略该字段。
- 完整上游 PR Validation `46725387261` 与同提交签名候选构建 `46725393148` 通过。升版候选提交 `75bae2a0fad7aab52dc1034dcebdf5a5c2c5d1d2` 的 Validation `46729168211` 与签名候选构建 `46729173716` 通过：JVM core＋app 1,155 项、Android API 35 模拟器 32 项，均零失败/错误/跳过；Go mobile 57 项、AndroidHost 66 项，官方与社区插件、race 和真实 Android Go+Bun 插件测试均通过。
- 签名候选 APK 114,437,520 bytes，SHA-256 `6613ec2dba394e4701b040897504dc784fda36b2d6c23ecb83b36643610e03f2`。包名 `cc.fplj.magpiemobile`、versionName/code 正确；固定签名证书指纹为 `dee1d3f485ee17a6184178eaab318d6333fb8b67e7276146a30a03e1f9ee09d6`，APK 内 ARM64 核心哈希与 Actions 重建核心一致。正式 Release [`v0.1.72-upstream-v0.1.5315-57cb1fdf`](https://github.com/fplj-fplj/magpie-mobile/releases/tag/v0.1.72-upstream-v0.1.5315-57cb1fdf) 已成为 Latest。公开 APK SHA-256 为 `680fdbcc2455144eacbc5a33addbd138096a51b1e70c4d7b30a8c5df4fc91e7c`，与公开 checksum 和 GitHub asset digest 相符。

- Release build `46736366050` 成功，目标 SHA 与通过 Validation 的最终提交相同；Release 有 APK、checksum、build-info 和核心 build-info 四项附件，均已确认。

本地未运行编译或测试。
