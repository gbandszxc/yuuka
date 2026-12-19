package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop

private data class FaqEntry(
    val id: String,
    val category: String,
    val question: String,
    val answer: String,
)

private val FAQ_CATEGORIES = listOf(
    "全部",
    "WebView 内核",
    "油猴脚本",
    "WebDAV 同步",
    "书签与隐私",
    "插件与动效",
    "版本更新",
)

private val FAQ_ENTRIES = listOf(
    FaqEntry(
        id = "exit_app",
        category = "书签与隐私",
        question = "如何彻底退出浏览器？",
        answer = "打开工具菜单，点击底部的「退出应用」。退出会关闭所有标签页、停止下载并暂停脚本更新检查。重新打开应用后，脚本会按原来的设置检查更新。",
    ),
    FaqEntry(
        id = "webview_no_play",
        category = "WebView 内核",
        question = "无 Google Play 设备如何手动升级系统 WebView？",
        answer = "1. 打开「设置 -> WebView 内核」查看当前包名、主版本号、ABI 架构与签名 SHA-256。\n" +
            "2. 点击底部的下载源卡片（APKMirror / Mulch / Vanadium）下载对应设备 ABI（通常为 arm64-v8a）的最新版 WebView。\n" +
            "3. 若当前为 Google WebView 且安装「Android System WebView」新版，注意 Google WebView 依赖同版本「Trichrome Library」，需先安装对应版本 Trichrome Library，再安装 WebView。\n" +
            "4. 若系统内置 WebView 签名与官方包不一致，无法直接覆盖同包名安装，可安装不同包名的独立内核（如 Mulch WebView 或 Vanadium WebView），并在本页面点击「切换系统 WebView 实现」前往系统开发者选项切换内核。",
    ),
    FaqEntry(
        id = "webview_bundles",
        category = "WebView 内核",
        question = "下载的是 .apks 或 .xapk 分包文件怎么安装？",
        answer = "Yuuka 内置分包解析与 PackageInstaller 会话安装器：\n" +
            "1. 在「WebView 内核」页面点击「选择安装包升级 (.apk/.apks/.xapk)」。\n" +
            "2. 选中下载的 .apk、.apks 或 .xapk 文件后，Yuuka 会自动匹配当前设备的 ABI、屏幕密度与语言分包，并在安装前校验包名、版本号、CPU 架构及签名 SHA-256 是否兼容。\n" +
            "3. 首次安装需按系统提示授予 Yuuka「允许安装未知应用」权限，确认系统安装弹窗即可完成升级。",
    ),
    FaqEntry(
        id = "userscript_install",
        category = "油猴脚本",
        question = "如何从 GreasyFork 或本地安装油猴脚本？",
        answer = "1. 在 GreasyFork 或 SleazyFork 点击「安装此脚本」，或在地址栏输入脚本详情页地址或 .user.js 直链。核对匹配域名和权限后再点「安装」。\n" +
            "2. 你也可以在「设置 -> 脚本与插件 -> 油猴脚本」右上角点击「+」，输入脚本链接 / GreasyFork 脚本页地址，或选择本地 .user.js 文件导入。\n" +
            "3. 默认每天联网检查当前账号的脚本，可在脚本页改为手动、每 6 小时或每周。菜单中的脚本数字表示有新版的脚本数，确认后才会安装。\n" +
            "4. 点「编辑」修改脚本源码。点「来源」可打开 GreasyFork 介绍页、GitHub 仓库或作者声明的主页。无法识别链接的本地脚本不显示此入口。",
    ),
    FaqEntry(
        id = "userscript_gm_api",
        category = "油猴脚本",
        question = "支持哪些油猴 GM_* 接口与脚本菜单命令？",
        answer = "Yuuka 通过 WebMessageListener 原生桥接与 DOCUMENT_START_SCRIPT 实现完整油猴沙箱：\n" +
            "• 存储接口：GM_getValue / GM_setValue / GM_deleteValue / GM_listValues 及 GM_addValueChangeListener。\n" +
            "• 跨域与下载：GM_xmlhttpRequest（含进度、Cookie 同步、二进制 ArrayBuffer/Blob）与 GM_download。\n" +
            "• 界面与样式：GM_addStyle、GM_addElement、GM_setClipboard、GM_openInTab、GM_notification。\n" +
            "• 在网页工具栏打开「脚本菜单」即可执行脚本通过 GM_registerMenuCommand 注册的命令。多个脚本提供命令时，先选择脚本名。",
    ),
    FaqEntry(
        id = "webdav_passwords",
        category = "WebDAV 同步",
        question = "如何保存网站密码，换机或重装后怎么恢复？",
        answer = "默认使用系统密码管理器。先保存 WebDAV 配置，再到「账号与同步 → 密码管理器」选择 Yuuka。请单独保管主密码，遗失后无法找回。\n" +
            "在普通标签页的 HTTPS 登录页，提交表单、点击登录或在密码框按回车时确认保存。点击密码框可选择账号填充。同一站点的内嵌登录框会显示登录框自己的域名，保存和填充时请核对。无痕页、跨站登录框和部分自定义登录页不支持。\n" +
            "在「账号与同步 → 局域网 HTTP 授权」输入私网 IPv4 可允许该 IP 的全部端口，也可输入 IP:端口 只允许一个服务。密码按端口隔离，仍加密同步。授权仅当前设备的当前账号生效。HTTP 不加密传输，每次确认前请核对网络和地址。撤销授权会停止提示，保留已存密码。\n" +
            "没有出现保存提示时，可在「账号与同步 → 添加密码」手动录入。在「已保存的密码」中选中账号，点「显示密码」并验证主密码后即可查看或编辑。\n" +
            "密码和管理器选择按账号自动同步，独立于浏览器设置。离线修改可稍后点「立即同步」重试。切回系统会保留加密密码库。\n" +
            "重装后重新配置同一 WebDAV 目录，点「立即同步」或「从云端恢复」，用原主密码解锁一次。本机解锁密钥由 Android Keystore 保护。系统密码和网站登录状态不会迁移。",
    ),
    FaqEntry(
        id = "webdav_jianguoyun",
        category = "WebDAV 同步",
        question = "如何配置坚果云 WebDAV 并获取「应用专用密码」？",
        answer = "坚果云开启二次验证后不支持使用账号登录密码直接连接 WebDAV，必须创建应用专用密码：\n" +
            "1. 使用浏览器登录坚果云网页版，进入右上角「账户信息 -> 安全选项」。\n" +
            "2. 在「第三方应用管理」中点击「添加应用密码」，名称填写 Yuuka，生成一段随机应用密码。\n" +
            "3. 回到 Yuuka「账号与同步」，选择「坚果云」预设（服务器地址会自动填充为 https://dav.jianguoyun.com/dav/），用户名填坚果云注册邮箱，密码填刚刚生成的应用专用密码。\n" +
            "4. 点击「测试连接」验证通过后，即可使用双向同步、上传备份或从云端恢复。WebDAV 连接密码由 Android Keystore 保护，仅保存在本机。",
    ),
    FaqEntry(
        id = "webdav_custom",
        category = "WebDAV 同步",
        question = "自定义 WebDAV 的同步策略是什么？",
        answer = "• 在「账号与同步」选择对应预设或「自定义 WebDAV」，输入完整的 WebDAV 根地址与远程目录名称（默认 Yuuka）。\n" +
            "• 双向同步基于各条记录的时间戳与墓碑删除标记（LWW）自动合并设置、书签树、个人资料头像与油猴脚本，不会因单端删除而误复活旧书签。\n" +
            "• 你也可以勾选需要参与同步的数据类型，或按需执行单向「上传备份」与「从云端恢复」。",
    ),
    FaqEntry(
        id = "home_editor",
        category = "书签与隐私",
        question = "如何重新调整主页壁纸和搜索框？",
        answer = "长按主页空白处，拖动预览移动壁纸，双指缩放。点「壁纸」可以微调水平、垂直位置和不透明度，点缩放旁的重置按钮可重新取景。\n" +
            "点「搜索框」可调整圆角、底色不透明度、高度、宽度和描边。文字颜色和字号在「文字」里。再点一次当前分类可收起面板，点「应用」保存。\n" +
            "本机会保留一份未裁切的壁纸，移除壁纸后一起删除。WebDAV 只同步裁切结果。旧版或从云端恢复的壁纸如需显示裁切范围外的内容，请重新选择原图。",
    ),
    FaqEntry(
        id = "image_picker",
        category = "书签与隐私",
        question = "如何用图片网址或文件管理器更换首页图标？",
        answer = "在首页添加或编辑快捷方式，点「自定义图标」或「更换图片」。选择「图片网址」，输入不超过 16 MB 的图片直链，加载后裁切并保存。图标只保存裁切结果，不会跟随原网址更新。\n" +
            "更换图标、头像和壁纸时，可以从系统相册或文件管理器选图。点「其他应用」可选择支持选图的第三方文件管理器。",
    ),
    FaqEntry(
        id = "bookmarks_import",
        category = "书签与隐私",
        question = "如何导入 Chrome / Firefox / Safari 书签并管理多级目录？",
        answer = "1. 在桌面端 Chrome / Edge / Firefox / Safari 中将书签导出为标准 Netscape HTML 文件（.html）。\n" +
            "2. 在「书签」右上角的更多菜单中选择「导入 HTML 书签」，文件夹层级会保留在当前目录中。同一菜单可导出全部书签。\n" +
            "3. 点条目右侧的更多按钮可编辑或移动。长按条目进入多选，用底部复选框全选或取消全选，也可在右上角菜单中选择「全部文件夹」。\n" +
            "4. 要将子文件夹移到与父文件夹同级，选中后点顶部文件夹按钮，在路径中点上一级，再点「移到此处」。\n" +
            "5. 浏览网页时点「收藏网页」，可选择保存到书签目录或主页。",
    ),
    FaqEntry(
        id = "site_controls",
        category = "书签与隐私",
        question = "如何单独管理一个网站或退出登录？",
        answer = "点击地址栏右侧的三个点，可查看当前页面的证书、调整文字大小、图片加载与第三方 Cookie。普通标签按账号和主机名保存，无痕标签只在本标签生效。\n" +
            "在「清除网站数据」中勾选任意项或全选。浏览历史和已结束的下载记录按主机名匹配，无痕标签不清除这些记录。下载文件和保存的密码会保留。表单选项仅关闭当前表单的自动填充提示。\n" +
            "单独清理时，Cookie 限当前网址可访问的条目，可能影响共享登录的子域。网页离线缓存指当前来源的 Cache Storage，站点存储包括本地存储、会话存储和 IndexedDB。\n" +
            "同时选择缓存、Cookie 和站点存储时，支持的内核还会清除 HTTP 缓存，范围包括确认框显示的域名及其子域。清除历史时页面不会自动刷新。",
    ),
    FaqEntry(
        id = "image_actions",
        category = "插件与动效",
        question = "如何复制、分享图片或标记广告？",
        answer = "长按网页图片或单独打开的大图。复制和分享会读取图片内容，复制图片链接仅复制网址。以图搜图会在确认后把图片网址发给 Google Lens。\n" +
            "标记广告只在当前网站屏蔽匹配的图片地址。点地址栏右侧的三个点，选择「取消图片屏蔽」后刷新即可恢复。",
    ),
    FaqEntry(
        id = "incognito_privacy",
        category = "书签与隐私",
        question = "无痕模式与隐私隔离是如何实现的？",
        answer = "1. 无痕标签使用 WebView Multi-Profile 独立配置文件（yuuka-incognito），与普通标签的 Cookie、LocalStorage、IndexedDB 与缓存完全隔离。\n" +
            "2. 无痕标签页的访问记录不会写入本地历史记录，关闭标签时也不会加入「恢复最近关闭标签」队列。\n" +
            "3. 当最后一个无痕标签被关闭时，Yuuka 会立即清空无痕配置下的全部 Cookie 与站点存储并销毁独立配置文件。",
    ),
    FaqEntry(
        id = "plugins_mechanism",
        category = "插件与动效",
        question = "模块化插件机制与自定义广告拦截规则如何使用？",
        answer = "Yuuka 内置 7 个独立浏览器插件（广告拦截、阅读模式、网页调试、媒体嗅探、强制深色增强、解除复制与缩放限制、外链唤醒拦截），为保证纯净体验默认全部关闭，可在「插件中心」按需开启：\n" +
            "• 广告拦截：点右侧齿轮勾选规则源或填写域名。每次保存时下载所选源的整域名拦截规则，放行名单优先。带条件和页面元素隐藏规则不会导入。\n" +
            "• 外链唤醒拦截：阻止网页自动拉起第三方 App（如淘宝、知乎、抖音等），可在设置中添加允许唤醒的协议名。\n" +
            "• 阅读模式 / 网页调试 / 媒体嗅探：启用后将在浏览器工具栏菜单中提供正文提取、Console 日志与视频音频嗅探下载。",
    ),
    FaqEntry(
        id = "motion_and_dark",
        category = "插件与动效",
        question = "三档物理动效档位与深色石墨灰模式有什么区别？",
        answer = "• 动效速度预设提供「迅捷」、「均衡」、「舒缓」三档弹簧物理参数（分别调整 Spring 刚度与 ExpoOut 时长缩放），可在「设置 -> 外观与主页」点击「测试动效」实时体验回弹手感；若系统关闭了动画缩放，应用会自动切换为即时切换。\n" +
            "• 深色模式采用柔和石墨灰背景（#181A1F）与分层液态玻璃卡片，避免纯黑高对比刺眼，并同步启用 WebView 算法暗化适配网页内容。",
    ),
    FaqEntry(
        id = "github_web_auto_update",
        category = "版本更新",
        question = "如何通过 GitHub 网页源自动检查与安装应用更新？",
        answer = "1. Yuuka 在冷启动时及点击「设置 -> 检查更新」时，会直接解析 GitHub Releases 网页发布页，不依赖 GitHub API 配额。\n" +
            "2. 检测到更高版本后，会优先匹配当前设备 CPU 架构（如 arm64-v8a）的官方签名安装包，缺省时回退到 universal 包。\n" +
            "3. 下载完成后会自动校验包名、版本号与递增的 versionCode，通过系统安装器覆盖升级；若需手动授权，按系统提示允许「安装未知应用」即可。",
    ),
)

@Composable
fun HelpFaqScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = "帮助与常见问题",
            onBack = onBack,
        )
        HelpFaqContent(
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun HelpFaqContent(
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("全部") }
    var expandedIds by remember { mutableStateOf(setOf(FAQ_ENTRIES.first().id)) }

    val filtered = remember(query, selectedCategory) {
        val q = query.trim().lowercase()
        FAQ_ENTRIES.filter { entry ->
            val matchCategory = selectedCategory == "全部" || entry.category == selectedCategory
            val matchQuery = q.isEmpty() ||
                entry.question.lowercase().contains(q) ||
                entry.answer.lowercase().contains(q) ||
                entry.category.lowercase().contains(q)
            matchCategory && matchQuery
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        GlassTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = "搜索问题、WebView、WebDAV、油猴...",
            leadingIcon = YuukaIcons.Search,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg),
            trailing = if (query.isNotEmpty()) {
                {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = "清空",
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(YuukaShapes.pill)
                            .clickable { query = "" },
                    )
                }
            } else {
                null
            },
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = YuukaSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            FAQ_CATEGORIES.forEach { cat ->
                val selected = cat == selectedCategory
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(if (selected) colors.accent else colors.surface)
                        .clickable { selectedCategory = cat }
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs + 2.dp),
                ) {
                    Text(
                        text = cat,
                        color = if (selected) colors.onAccent else colors.textSecondary,
                        style = YuukaType.label,
                    )
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = YuukaSpacing.lg,
                end = YuukaSpacing.lg,
                bottom = YuukaSpacing.xxl,
            ),
        ) {
            itemsIndexed(filtered, key = { _, item -> item.id }) { index, entry ->
                val isExpanded = entry.id in expandedIds
                GroupedListRow(index, filtered.size,
                    onClick = {
                        expandedIds = if (isExpanded) expandedIds - entry.id else expandedIds + entry.id
                    },
                    contentPadding = PaddingValues(YuukaSpacing.lg),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        ) {
                            ValueChip(
                                text = entry.category,
                                tint = colors.accentSoft,
                                textColor = colors.accent,
                            )
                            Text(
                                text = entry.question,
                                color = colors.textPrimary,
                                style = YuukaType.title,
                            )
                        }
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        Icon(
                            imageVector = YuukaIcons.ChevronRight,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (isExpanded) 90f else 0f),
                        )
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = fadeIn(motion.effectsTween(180)) + expandVertically(motion.spatialSpring()),
                        exit = fadeOut(motion.effectsTween(140)) + shrinkVertically(motion.spatialSpring()),
                    ) {
                        Column {
                            Spacer(Modifier.height(YuukaSpacing.md))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.divider),
                            )
                            Spacer(Modifier.height(YuukaSpacing.md))
                            Text(
                                text = entry.answer,
                                color = colors.textSecondary,
                                style = YuukaType.body,
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}
