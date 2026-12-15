# 页面设计与应用图标

本轮按 `anthropic-style-frontend-cn` 的工具优先模式，以“暖纸网关工作台”为方向：暖米色页面、浅纸色内容面、陶土橙主操作，配合清楚分组和紧凑的管理信息层级。聊天继续采用编辑式阅读排版；提供商编辑、聊天输入和短屏页面保留紧凑布局。

## 原生设计映射

应用使用 Jetpack Compose。skill 的 `assets/base.css` 与 `assets/fonts/fonts.css` 作为设计依据，分别映射到 `theme/UiTheme.kt`、`theme/UiSpacing.kt` 和已有的 Android 字体资源，无需引入 WebView 或联网字体。

- 管理标题、导航和控件使用 Poppins；聊天正文与长文本使用 Lora；中文使用霞鹜文楷 Lite。文楷以流式方式解压到应用缓存，再通过文件描述符加载，避免把整份字体复制进应用堆；字体及许可随应用离线分发。
- 文楷来源固定为 [LxgwWenKai-Lite](https://github.com/lxgw/LxgwWenKai-Lite/tree/00cf13cfcee84d9ed51d02b52d479362d419b30d)，原始文件 13,949,472 字节，SHA-256 `f799a538a3355877e597a0ae04050e897932c9ae7689eb9227c2953c5dd549ea`；OFL 许可在 `app/src/main/assets/licenses/ofl-lxgw-wenkai.txt`。
- 区块间距采用 24–32dp，短屏和输入法弹出时继续收紧；按钮保持至少 48dp 的触摸目标。
- 网关卡片保留单一启停开关，端点与模型数量在宽屏使用非对称分栏，窄屏或字体放大后纵向排列；故障区提供明确的“查看诊断”入口。
- 管理入口按用途分组，提供商名称与状态分行显示，编辑页签使用橙色底线。聊天使用独立消息滚动区与固定输入区，思考内容即时展开、收起。
- 页面进退场采用横向层叠过渡；预测返回跟随左右手势边缘推进，底层页面同步显露，取消时回弹，提交后以约 680ms 的标准缓入缓出完成，避免快速缓出造成尾段过短。弹窗退场按屏幕高度移动，避免小尺寸窗口动画结束后仍留在视口内。

## 顶栏与桌面图标

页内 `AppSymbol`、`AppIcon` 的图形定义以及顶栏图标调用保持原样。桌面图标逐字复用顶栏 `GATEWAY` 的矢量路径，沿用圆头、圆角与原始描边比例，以暖米色为背景、深墨色为前景。

`AndroidManifest.xml` 的 `icon` 和 `roundIcon` 引用 `mipmap/ic_launcher` 及 `mipmap/ic_launcher_round`。API 26 资源提供自适应图标；API 33 版本增加 `monochrome` 图层，供系统主题图标着色。前景的关键内容位于自适应图标安全区域内。

## 验证状态

页面动效有进度预览、取消回弹、单次提交、IME/忙碌拦截、草稿保留和弹窗窗口退场的仪器用例。本地只进行源码阅读与静态差异审阅，不编译、构建或执行测试；GitHub Actions `Validation` 负责最终自动化回归。
