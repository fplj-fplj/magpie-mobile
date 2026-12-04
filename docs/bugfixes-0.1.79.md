# 0.1.79 发布验收记录

应用版本 `0.1.79-upstream-v0.1.5641` / versionCode `80`。上游固定在 `v0.1.5641`，revision `eb0d6868033bde3d10fb2dd3225b013c9eedb48d`；宿主核心 `0.1.5641-androidhost.4`。

从 0.1.78 的 `v0.1.5418` 三方合并到上游最新稳定版。人工解决 `api.go` 的 boot 参数冲突，同时保留 artifactWebBase 与 Android 宿主标识；解决 `syncfiles.js` 的导出冲突，使用上游的全局 syncBar，并保留 Android 加密下载、错误反馈与重试路径。技能和 MCP 的选择传递到 Android 备份请求；浏览器回归同时检查两个选项的关闭场景。

本地仅进行源码适配、静态审阅与 Git 操作。发布验证、运行报告和签名产物证据将在 GitHub Actions 完成后记录；在全部门禁通过前不发布 Release。
