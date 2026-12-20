# Yuuka 技术与开发

[返回首页](../README.md) · [构建配置](../app/build.gradle.kts) · [发布流程](../.github/workflows/release.yml)

## 运行环境

应用包名为 `com.github.gbandszxc.yuuka`，使用 Kotlin 和 Jetpack Compose。构建使用 JDK 17、Android SDK 37，最低支持 Android 15（API 35），目标 API 36。

界面在小于 600 dp 的窗口使用底栏，宽屏使用悬浮顶栏和双栏设置。浅色与深色主题共用玻璃浮层，动效提供迅捷、均衡、舒缓三档。

## 浏览器与扩展

- **系统 WebView**　通过 AndroidX WebKit 使用系统内核。内核管理页展示包名、版本、ABI、签名和能力检测结果，支持从本地 APK、APKS、APKM、XAPK 检查升级包。切换实现仍由系统开发者选项完成。
- **插件**　广告拦截、沉浸阅读、调试控制台、媒体嗅探、网页深色、解除复制与缩放限制、外链唤醒拦截均可独立启用。广告规则按域名匹配，放行名单优先，不处理元素隐藏规则。见[内置插件](../app/src/main/java/com/github/gbandszxc/yuuka/plugin/BuiltinPlugins.kt)。
- **数据与同步**　业务数据通过 `YuukaRepository` 存入 Room / SQLite，WebDAV 凭证经 Android Keystore 加密后保存。书签导入导出使用 Netscape HTML 格式。[备份管理](../app/src/main/java/com/github/gbandszxc/yuuka/data/repository/BackupManager.kt)负责合并与恢复，[云端清单](../app/src/main/java/com/github/gbandszxc/yuuka/data/sync/CloudBackups.kt)在 ZIP 校验通过后切换当前版本。每个远程目录的 `manifest.json` 最多引用 `backups/` 中三份快照。覆盖云端或发布历史恢复结果会更换代次，其他已同步设备需先确认。密码库独立存放在 `vaults/`，本机密钥不导出。

### 油猴脚本

支持 `@run-at` 的 `document-start`、`document-body`、`document-end` 和 `document-idle`，跟踪单页应用路由变化，并缓存 `@require` 和 `@resource` 资源。

| 能力 | 常用接口 |
| --- | --- |
| 信息与存储 | `GM_info`、`GM_getValue`、`GM_setValue`、`GM_deleteValue`、`GM_listValues`、`GM_addValueChangeListener` |
| 页面与菜单 | `GM_addStyle`、`GM_addElement`、`GM_registerMenuCommand`、`GM_unregisterMenuCommand` |
| 请求与下载 | `GM_xmlhttpRequest`、`GM_download`（直链与 Blob） |
| 系统交互 | `GM_setClipboard`、`GM_openInTab`、`GM_notification` |

同步存储接口使用预加载数据。异步 `GM.*` 接口和消息传递见[脚本注入代码](../app/src/main/assets/userscript_bootstrap.js)与[原生桥接](../app/src/main/java/com/github/gbandszxc/yuuka/userscript/UserscriptRuntimeBridge.kt)。

## 本地开发

在仓库根目录用 PowerShell 运行。连接多台设备时，用 `-Serial <序列号>` 指定目标。日常验证用 Debug 覆盖安装。

```powershell
.\dev.ps1 devices
.\dev.ps1 lint
.\dev.ps1 test
.\dev.ps1 start -MuMu
.\dev.ps1 logs -MuMu -Follow
.\dev.ps1 build debug
```

更换图标时，替换 [icon_raw.png](brand/icon_raw.png)，再运行 [生成脚本](brand/generate_icons.py)。README 直接引用生成的应用内图标。

```powershell
$env:PYTHONUTF8 = "1"
uv run docs/brand/generate_icons.py
```

## 签名与发布

本地打包前，在仓库根目录创建 `key.properties`，填写 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`。密钥与该文件均不要提交。运行 `.\dev.ps1 build release` 后，在 `app/build/outputs/apk/release/` 查看 `arm64-v8a` 和 `universal` 两份 APK。

在 GitHub Actions 的 **Release** 工作流中选择 `main` 手动发布。版本号留空时沿用 [gradle.properties](../gradle.properties) 的版本名和版本码。输入更高的 `x.y.z` 时，工作流自动更新两项配置，核对两份 APK 的版本后一起推送提交和标签。已有标签会从原标签重新构建，不能用同一版本发布后续代码。
