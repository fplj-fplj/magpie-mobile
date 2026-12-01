# 0.1.72 上游核心同步至 v0.1.5315（发布候选）

应用版本 `0.1.72-upstream-v0.1.5315`（versionCode 73），Android 核心 `0.1.5315-androidhost.4`，上游 revision `caa2a82cdcc054b507d75458dedf092b913f940f`。

- 同步 v0.1.5315 的 OpenCode/Zen 模型可见性与请求校验，以及保留账户单次 5xx 不转移到备用账户的路由修复。
- 修复 Android 原生浏览器编辑器注入 bootstrap 时对 `boot.js` 的严格匹配；上游现在把页面脚本写成 `boot.js?v=<版本>`，旧逻辑造成 Android 管理页面 HTTP 500。现在识别裸路径和带 query 的安全脚本 URL，并拒绝意外路径形式。
- 官方备份桥的 host 回归适配 `agentFiles` 选项：上游可能发送 `false`，旧版核心则可能省略该字段。
- 完整上游 PR Validation `46725387261` 与同提交签名候选构建 `46725393148` 通过。此为合并前适配分支证据；升版后的最终提交需重新执行全套 Actions 并核对产物后，才能正式发布。

本地未运行编译或测试。
