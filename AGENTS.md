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

## 统一持久化与安全

1. 所有需要跨进程、重启保存的业务状态统一归入 `data/` 下的 Room / SQLite 存储层（`YuukaDatabase` + `YuukaRepository`）。
2. UI、ViewModel、Browser 层禁止直接操作 Room DAO、`SharedPreferences`、`DataStore` 或私有配置文件；一律通过 `YuukaRepository` 读写。
3. WebDAV 密码等敏感凭证必须经过 Android Keystore (`SecretCrypto`) 加密后再写入 SQLite，禁止明文存储或打印到日志。

## 开发与验证脚本

- `.\dev.ps1 devices`：列出连接的设备与模拟器
- `.\dev.ps1 start [-Serial <序列号>] [-MuMu]`：编译 Debug APK 并覆盖安装启动（`-MuMu` 默认目标 `127.0.0.1:16448`）
- `.\dev.ps1 build <debug|release>`：打包 `arm64-v8a` 与 `universal` APK
- `.\dev.ps1 test`：运行 JVM 单元测试
- `.\dev.ps1 logs [-Serial <序列号>] [-MuMu] [-Follow]`：查看运行日志

## 交付要求

- 除非明确进行 Release 发版打包，日常调试与验证统一使用 Debug 构建覆盖安装（`adb install -r`），避免破坏本机数据与 Keystore。
- 涉及多个设备时务必指定 `-s <序列号>`，防止误操作物理测试机。
- 每个独立阶段完成后分批提交，禁止把全部改动攒到最后一次性提交。

## 测试规约

Tests are evidence, not process: no TDD, quotas, or coverage targets. A committed test is admitted only when it is necessary, reusable, very likely to break under a plausible future change, and non-trivial as defined above. Verification that does not meet the bar is run once inline and never committed.
