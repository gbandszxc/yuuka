# Yuuka

Yuuka (`com.github.gbandszxc.yuuka`) 是一款面向现代 Android 设备的轻量化原生浏览器，基于 Kotlin 与 Jetpack Compose 构建，以**桌面端一致的油猴脚本兼容性**、**光学液态玻璃视觉体系**、**系统 WebView 核显与离线升级**以及**万物皆插件的轻量化架构**为核心目标。

## 核心特性

- **系统 WebView 与手动升级管理**
  - 直接复用系统 WebView 内核（`androidx.webkit`），内置实时包名、版本号、ABI、签名摘要与能力健康检测。
  - 支持选取本地 `.apk`、`.apks`、`.apkm`、`.xapk` 分包文件解析内嵌 WebView 信息并发起手动升级，同时支持一键跳转系统 WebView 实现切换（适配无 Google Play 的国产系统）。
- **桌面级 Tampermonkey 油猴脚本引擎**
  - 支持 `@run-at document-start / document-body / document-end / document-idle` 与 SPA 路由变更跟踪。
  - 完整暴露 `GM_info`、`GM_addStyle`、预加载同步 `GM_getValue / GM_setValue / GM_deleteValue / GM_listValues` 与异步 `GM.*`、`GM_registerMenuCommand / GM_unregisterMenuCommand`、`GM_xmlhttpRequest`、`GM_setClipboard`、`GM_openInTab` 及 `@require / @resource` 离线缓存。
  - 通过 `WebMessageListener` 异步桥接 `GM_download`（支持直链与 `Blob`），下载过程在 IO 协程执行，不阻塞网页主线程 WAAPI 按钮动画。
- **光学液态玻璃 UI 与物理动效**
  - 采用高通透光学玻璃浮层与双主题配色：浅色柔和雾感，深色采用低眩光柔灰石板色系（非纯黑）。
  - 遵循“从哪来回哪去”的非线性弹性动效，内置 **迅捷 (Snappy) / 均衡 (Balanced) / 舒缓 (Gentle)** 三档物理阻尼速度。
  - 同时适配手机端单手底栏布局（`< 600dp`）与平板端悬浮顶栏 / 双栏设置布局（`>= 600dp`）。
  - 坚持“零冗余小字”界面设计，所有使用说明与排查集中收录于内置「帮助与常见问题」页面。
- **多级书签与 WebDAV 同步**
  - 支持无限层级书签目录与 Netscape HTML 格式一键导入/导出（兼容 Chrome、Firefox、Safari）。
  - 支持个人主页（头像、昵称、签名）以及书签、设置、油猴脚本的 WebDAV 双向合并与备份；内置坚果云、Nextcloud、OwnCloud、Koofr、InfiniCLOUD 与自定义服务器预设，凭证经 Android Keystore (`SecretCrypto`) 加密存储于本地 SQLite。
- **可插拔 Harness 插件系统**
  - 扩展能力全部以可插拔模块解耦，**默认全部禁用**，按需启用：
    - `adblock`：广告与跟踪拦截
    - `reader`：沉浸阅读模式
    - `devtools`：网页调试控制台
    - `media_sniffer`：媒体资源嗅探
    - `web_dark`：网页智能深色
    - `unlock_copy_zoom`：解除复制与缩放限制
    - `applink_guard`：外链唤醒拦截

## 运行环境

- `minSdk = 35`（Android 15+ Edge-to-Edge / Predictive Back / 现代 ART 基线）
- `targetSdk = 36` / `compileSdk = 37`
- ABI：`arm64-v8a`、`universal`（含 R8 Full Mode 与优化资源裁剪，`v0.1.0` Release APK 体积约 2.9–3.0 MiB）

## 构建与开发

项目根目录提供开发脚本 `dev.ps1`：

```powershell
# 查看连接的 ADB 设备与模拟器
.\dev.ps1 devices

# 运行 JVM 单元测试
.\dev.ps1 test

# 编译 Debug APK 并安装启动到 MuMu 模拟器（默认目标 127.0.0.1:16448）
.\dev.ps1 start -MuMu

# 查看运行日志
.\dev.ps1 logs -MuMu -Follow

# 打包 arm64-v8a 与 universal APK
.\dev.ps1 build debug
.\dev.ps1 build release
```

Release 打包需在本地根目录放置未入库的 `key.properties`（包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），产物输出至 `app/build/outputs/apk/<debug|release>/Yuuka-<version>-<debug|release>-<arm64-v8a|universal>.apk`。
