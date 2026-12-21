# Yuuka Agents Guide

## 核心规约

1. Git 提交信息格式：`<类型>([<范围>]): <中文改动说明>`。英文前缀（`feat`、`fix`、`refactor`、`docs`、`style`、`chore`、`perf`、`test`）表示改动大类，范围可选，中文部分写明改动内容与原因。示例：`feat(userscript): 新增油猴元数据解析与异步下载桥接`。
2. **AI-Native 代码风格（零冗余注释）**：
   - 本项目面向 AI 阅读与演进，保持逻辑清晰、函数短小、命名准确自解释，代码本身即文档。
   - 严禁编写解释某行或某段逻辑功能的注释。
   - 仅在涉及外部调用或无法从源码观测的外部契约（如 Chromium WebView 行为差异、Tampermonkey/GreasyFork 规范、WebDAV 服务端兼容性、Android MediaStore 限制）时保留简洁备注。
3. **UI 零冗余小字**：
   - 严禁在页面标题、设置项、插件名、开关下堆砌解释性小字副标题。
   - 用清晰的图标、状态芯片和交互本身引导用户；所有功能说明、技巧与排查统一归档到应用内「帮助与常见问题」页面。
4. 临时截图、测试脚本、验证输出一律写入根目录 `tmp/`（已 gitignore）。

## 业务建模与缺陷修复

1. 将用户给出的复现路径视为业务规则的一个实例。修复前先明确每一步的预期状态、允许的操作，以及在不同路径下都应成立的规则。
2. 检查现有模型能否表达所有合法状态，尤其是界面相同但后续行为不同的情况。模型表达不足时，优先修正模型，禁止用额外的布尔标记、局部快照或逐场景特判掩盖缺陷。
3. 每项业务状态应有唯一权威来源。可推导的状态由该来源计算，避免多处独立维护。复杂的状态转换尽量抽成可独立验证的纯逻辑。
4. 同一模块反复出现关联缺陷时，必须重新审视原有设计假设，沿调用链检查共享组件、状态来源及受影响的入口。在根因所在层修复，必要时可替换原方案。优先保证正确性和长期可维护性，再精简改动范围。

## 统一持久化与安全

1. 所有需要跨进程、重启保存的业务状态统一归入 `data/` 下的 Room / SQLite 存储层（`YuukaDatabase` + `YuukaRepository`）。
2. UI、ViewModel、Browser 层禁止直接操作 Room DAO、`SharedPreferences`、`DataStore` 或私有配置文件；一律通过 `YuukaRepository` 读写。
3. WebDAV 密码等敏感凭证必须经过 Android Keystore (`SecretCrypto`) 加密后再写入 SQLite，禁止明文存储或打印到日志。

## 导航与动效约束

所有页面转场、返回手势与悬浮层必须遵循 [DESIGN.md](DESIGN.md) §3（由 `:app:lintMotionDesign` 与单元测试强制校验）：

1. 全屏页面统一归入 `RouteNavigator` 单一路由栈，在 `MainActivity.kt` 中通过 `rememberRouteNavigator` + `RouteLayerHost` 按 `key(entry.id)` 渲染；禁止使用 `AnimatedContent` 切换顶层路由或引入 `ProfileSync` 等路由特判。
2. 每个 `RouteStackEntry` 压栈时绑定不可变 `RouteTransitionStyle`（工具菜单入口用 `Menu`，设置与子页入口用 `Settings`），共享子页必须按调用方样式进入并原路退回上一级栈帧。
3. 禁止在 `ui/screens/*.kt` 中编写 `PredictiveBackHandler` 或无条件的 `BackHandler`（必须带 `enabled =` 且受 `isInteractiveTop` 约束）；每个顶层 `*Screen` 必须自带 `yuukaCanvasBackdrop()` 与 `GlassTopBar(...)`。
4. 锚定悬浮面板统一使用 `GlassAnchoredSheet` 的单一 `Animatable<Float>` 进度与 `rememberGraphicsLayer()` 快照收起方案，禁止 `AnimatedVisibility` 拆离缩放/透明度、禁止 `clickable(enabled = false)` 与关闭 `delay(...)`；`BrowserWorkspace` 中 `chromeModalOpen` 不得包含工具菜单显示状态。
5. 影响页面纵向高度与行数的仓库状态（如 `PasswordStore.states`）必须以 `StateFlow` + `SharingStarted.Eagerly` 共享，禁止 UI 层使用会导致首帧塌陷的默认兜底参数。

## 开发与验证脚本

- `.\dev.ps1 devices`：列出连接的设备与模拟器
- `.\dev.ps1 start [-Serial <序列号>] [-MuMu]`：编译 Debug APK 并覆盖安装启动（`-MuMu` 默认目标 `127.0.0.1:16448`）
- `.\dev.ps1 build <debug|release>`：打包 `arm64-v8a` 与 `universal` APK
- `.\dev.ps1 lint`：运行动效与导航规范静态检查（`:app:lintMotionDesign`）
- `.\dev.ps1 test`：运行动效规范静态检查与 JVM 单元测试
- `.\dev.ps1 logs [-Serial <序列号>] [-MuMu] [-Follow]`：查看运行日志

## 交付要求

- 除非明确进行 Release 发版打包，日常调试与验证统一使用 Debug 构建覆盖安装（`adb install -r`），避免破坏本机数据与 Keystore。
- 涉及多个设备时务必指定 `-s <序列号>`，防止误操作物理测试机。
- 每个独立阶段完成后分批提交，禁止把全部改动攒到最后一次性提交。

## 测试规约

1. 验证用户给出的复现路径，并按相关性扩展到逆向操作、重复操作、分支切换及生命周期恢复。涉及动效时，检查进入、退出、中断及手势取消后的画面与交互状态。
2. 通过实际操作或行为测试验证状态转换及业务规则。源码匹配可用于检查架构约束，不能替代功能或动效验证。
3. 不采用 TDD，不设测试数量或覆盖率指标。仅当测试必要、可复用、覆盖非平凡逻辑，且能防范后续合理改动中很可能出现的回归时，才提交该测试。其余验证临时执行，不提交。
