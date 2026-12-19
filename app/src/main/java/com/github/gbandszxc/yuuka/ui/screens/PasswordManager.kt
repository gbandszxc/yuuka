package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.gbandszxc.yuuka.YuukaApp
import com.github.gbandszxc.yuuka.browser.PasswordPrompt
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.displayLoginOrigin
import com.github.gbandszxc.yuuka.data.crypto.lanPermission
import com.github.gbandszxc.yuuka.data.crypto.manualLoginOrigin
import com.github.gbandszxc.yuuka.data.crypto.privateLanIp
import com.github.gbandszxc.yuuka.data.repository.PasswordState
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.launch

private enum class Panel { Choose, Create, Unlock, Saved, Add, Lan, Details, Verify, Edit, Delete }

@Composable
internal fun PasswordPromptDialog(request: PasswordPrompt, dismiss: () -> Unit, save: (SiteLogin) -> Unit) {
    val colors = LocalYuukaColors.current
    val login = request.proposed
    val action = when {
        login == null -> "填充"
        request.choices.any { it.id == login.id } -> "更新"
        else -> "保存"
    }
    GlassDialog(true, dismiss, secure = true) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            Text("Yuuka · ${action}网站密码？", color = colors.textPrimary, style = YuukaType.headline)
            Text(displayLoginOrigin(request.origin), color = colors.textPrimary, style = YuukaType.bodyMedium)
            if (request.origin.startsWith("http://")) {
                Text("HTTP 未加密，请确认当前网络和设备可信。", color = colors.danger, style = YuukaType.bodyMedium)
            }
            if (login == null) {
                for (item in request.choices) {
                    GlassButton(item.username.ifBlank { "填充密码" }, {
                        request.fill(item)
                        dismiss()
                    }, Modifier.fillMaxWidth())
                }
            } else {
                if (login.username.isNotEmpty()) Text(login.username, color = colors.textSecondary)
                GlassButton("${action}并同步", {
                    dismiss()
                    save(login)
                }, Modifier.fillMaxWidth())
            }
            GlassButton("取消", dismiss, Modifier.fillMaxWidth(), GlassButtonTone.Tonal)
        }
    }
}

@Composable
internal fun PasswordManagerSetting(account: String, configured: Boolean, onShowToast: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as YuukaApp
    val store = app.repository.passwords
    val state by store.states.collectAsStateWithLifecycle(PasswordState(account))
    if (state.account != account) return
    val items = state.vault?.logins.orEmpty()
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf<Panel?>(null) }
    var selected by remember { mutableStateOf<SiteLogin?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var requestedMode by remember { mutableStateOf<Boolean?>(null) }
    fun open(next: Panel?) {
        panel = next
        error = ""
        if (next == null) {
            selected = null
            requestedMode = null
        }
    }
    fun execute(preparing: Boolean = false, action: suspend () -> SyncResult) {
        if (busy) return
        val from = panel
        busy = true
        error = ""
        scope.launch {
            val result = action()
            busy = false
            if (panel != from) return@launch
            if (!result.success) error = result.message
            else if (preparing) open(if (result.downloadedCount == 0) Panel.Create else Panel.Unlock)
            else if (from == Panel.Verify) open(Panel.Edit)
            else {
                open(null)
                onShowToast(result.message)
            }
        }
    }

    LaunchedEffect(state.locked, state.enabled) {
        if (state.enabled && state.locked && panel == null) open(Panel.Unlock)
    }
    SettingActionRow(
        YuukaIcons.Lock, "密码管理器", { open(Panel.Choose) },
        valueBadge = when {
            state.pending -> "待同步"
            !state.enabled -> "系统"
            state.locked -> "待解锁"
            else -> "Yuuka · WebDAV"
        },
    )
    if (state.enabled) {
        SettingActionRow(YuukaIcons.TabList, "已保存的密码", {
            open(if (state.locked) Panel.Unlock else Panel.Saved)
        }, valueBadge = if (state.locked) "待解锁" else items.size.toString())
        if (!state.locked) {
            SettingActionRow(YuukaIcons.Plus, "添加密码", { open(Panel.Add) })
            SettingActionRow(YuukaIcons.Shield, "局域网 HTTP 授权", { open(Panel.Lan) },
                valueBadge = state.allowedLan.size.toString())
        }
    }
    val current = panel ?: return
    val dismiss = {
        if (!busy) open(when (current) {
            Panel.Verify, Panel.Delete, Panel.Edit -> Panel.Details
            Panel.Details -> Panel.Saved
            else -> null
        })
    }
    LifecycleResumeEffect(Unit) {
        onPauseOrDispose {
            if (panel == Panel.Edit || panel == Panel.Verify) open(Panel.Details)
        }
    }
    GlassDialog(true, dismiss, secure = true) {
        val dialog = LocalView.current
        androidx.compose.runtime.SideEffect {
            dialog.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Text(
                when (current) {
                    Panel.Choose -> "密码管理器"
                    Panel.Create -> "创建主密码"
                    Panel.Unlock -> "解锁 Yuuka 密码库"
                    Panel.Saved -> "已保存的密码"
                    Panel.Add -> "添加密码"
                    Panel.Lan -> "局域网 HTTP 授权"
                    Panel.Details -> "网站密码"
                    Panel.Verify -> "验证主密码"
                    Panel.Edit -> "编辑网站密码"
                    Panel.Delete -> "删除网站密码？"
                },
                color = colors.textPrimary, style = YuukaType.headline,
            )
            when (current) {
                Panel.Choose -> {
                    GlassButton(
                        if (!state.enabled) "✓ 系统密码管理器" else "系统密码管理器",
                        {
                            if (!state.enabled) open(null)
                            else if (state.locked) {
                                requestedMode = false
                                open(Panel.Unlock)
                            }
                            else execute { store.select(account, false) }
                        },
                        Modifier.fillMaxWidth(),
                        tone = if (!state.enabled) GlassButtonTone.Primary else GlassButtonTone.Tonal,
                        enabled = !busy,
                    )
                    GlassButton(
                        if (state.enabled) "✓ Yuuka · WebDAV 自动同步" else "Yuuka · WebDAV 自动同步",
                        {
                            when {
                                state.locked -> {
                                    requestedMode = true
                                    open(Panel.Unlock)
                                }
                                !configured -> error = "请先保存 WebDAV 配置"
                                !state.exists -> {
                                    requestedMode = true
                                    execute(preparing = true) { store.prepare(account) }
                                }
                                !state.enabled -> execute { store.select(account, true) }
                                else -> open(null)
                            }
                        },
                        Modifier.fillMaxWidth(),
                        tone = if (state.enabled) GlassButtonTone.Primary else GlassButtonTone.Tonal,
                        enabled = !busy,
                    )
                }
                Panel.Saved -> {
                    GlassButton("添加密码", { open(Panel.Add) }, Modifier.fillMaxWidth(), leadingIcon = YuukaIcons.Plus)
                    if (items.isEmpty()) Text("还没有保存密码", color = colors.textSecondary)
                    for (item in items) {
                        Column(Modifier.fillMaxWidth().clickable {
                            selected = item
                            open(Panel.Details)
                        }.padding(vertical = 8.dp)) {
                            Text(displayLoginOrigin(item.origin), color = colors.textPrimary, style = YuukaType.bodyMedium)
                            Text(item.username.ifBlank { "未填写用户名" }, color = colors.textSecondary)
                        }
                    }
                }
                Panel.Lan -> {
                    var address by remember {
                        val tab = app.tabManager.activeTab?.takeUnless { it.isIncognito || it.isHome }
                        mutableStateOf(privateLanIp(tab?.url)?.takeUnless { it in state.allowedLan }.orEmpty())
                    }
                    val grant = lanPermission(address)
                    Text("HTTP 未加密。不同网络可能使用相同的 IP，请只允许可信设备。", color = colors.danger,
                        style = YuukaType.bodyMedium)
                    GlassTextField(address, { address = it; error = "" }, "私网 IPv4（端口可选）", Modifier.fillMaxWidth())
                    GlassButton(if (grant != null && ':' !in grant) "允许此 IP 的全部端口" else "允许此地址", {
                        when {
                            grant == null -> error = "请输入私网 IPv4，例如 192.168.1.10"
                            grant in state.allowedLan -> error = "此地址已授权"
                            else -> execute { store.setLanPermission(account, displayLoginOrigin(grant), true) }
                        }
                    }, Modifier.fillMaxWidth(), enabled = !busy && address.isNotBlank())
                    for (allowed in state.allowedLan) {
                        val target = displayLoginOrigin(allowed)
                        val label = if (':' in allowed) target else "$target · 全部端口"
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                            Text(label, Modifier.weight(1f), color = colors.textPrimary, style = YuukaType.bodyMedium)
                            GlassButton("撤销", { execute { store.setLanPermission(account, target, false) } },
                                tone = GlassButtonTone.Danger, enabled = !busy)
                        }
                    }
                }
                Panel.Add -> {
                    var website by remember { mutableStateOf("") }
                    var user by remember { mutableStateOf("") }
                    var secret by remember { mutableStateOf("") }
                    GlassTextField(website, { website = it }, "网站（如 example.com）", Modifier.fillMaxWidth())
                    GlassTextField(user, { user = it }, "用户名", Modifier.fillMaxWidth())
                    SecretField(secret, { secret = it }, "网站密码")
                    GlassButton("保存并同步", {
                        val origin = manualLoginOrigin(website, state.allowedLan)
                        if (origin == null) error = "请输入有效的 HTTPS 网址，或先授权局域网 HTTP 地址"
                        else execute { store.save(account, SiteLogin(origin, user, secret)) }
                    }, Modifier.fillMaxWidth(), enabled = !busy && website.isNotBlank() && secret.isNotEmpty())
                }
                Panel.Create, Panel.Unlock, Panel.Verify -> {
                    val create = current == Panel.Create
                    val verify = current == Panel.Verify
                    var master by remember { mutableStateOf("") }
                    var repeat by remember { mutableStateOf("") }
                    var saved by remember { mutableStateOf(false) }
                    if (create) {
                        Text(
                            "请单独妥善保存主密码！\n换机或重装时必须输入，遗失后无法找回，Yuuka 也无法解密云端密码。",
                            Modifier.fillMaxWidth().background(colors.dangerSoft, YuukaShapes.control).padding(14.dp),
                            color = colors.danger, style = YuukaType.bodyMedium,
                        )
                    }
                    SecretField(master, {
                        master = it
                        saved = false
                    }, if (create) "主密码（至少 12 位）" else "输入原主密码")
                    if (create) {
                        SecretField(repeat, { repeat = it }, "再次输入主密码")
                        Row(Modifier.clickable { saved = !saved }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(saved, { saved = it })
                            Text("我已妥善保存主密码", color = colors.textPrimary, style = YuukaType.body)
                        }
                    }
                    GlassButton(
                        if (create) "开启并同步" else if (verify) "验证并显示" else "解锁",
                        {
                            if (create && master != repeat) error = "两次输入的主密码不一致"
                            else if (verify) execute { store.verifyMaster(account, master, checkNotNull(selected)) }
                            else execute {
                                val target = requestedMode
                                val unlock = store.unlock(account, master, create)
                                if (unlock.success && !create && target != null && target != state.enabled) {
                                    store.select(account, target)
                                } else unlock
                            }
                        },
                        Modifier.fillMaxWidth(),
                        enabled = !busy && master.isNotBlank() && (!create || saved && repeat.isNotEmpty()),
                    )
                }
                Panel.Details, Panel.Edit, Panel.Delete -> {
                    val item = checkNotNull(selected)
                    Text(displayLoginOrigin(item.origin), color = colors.textPrimary, style = YuukaType.bodyMedium)
                    if (current == Panel.Details) {
                        Text(item.username.ifBlank { "未填写用户名" }, color = colors.textSecondary)
                        Text("••••••••", color = colors.textPrimary, style = YuukaType.title)
                        GlassButton("显示密码", { open(Panel.Verify) }, Modifier.fillMaxWidth())
                        GlassButton("删除", { open(Panel.Delete) }, Modifier.fillMaxWidth(), GlassButtonTone.Danger)
                    } else if (current == Panel.Edit) {
                        var user by remember { mutableStateOf(item.username) }
                        var secret by remember { mutableStateOf(item.password) }
                        GlassTextField(user, { user = it }, "用户名", Modifier.fillMaxWidth())
                        PasswordGlassField(secret, { secret = it }, "网站密码", true, dismiss, Modifier.fillMaxWidth())
                        GlassButton("保存并同步", { execute { store.save(account, item.edit(user, secret)) } },
                            Modifier.fillMaxWidth(), enabled = !busy && secret.isNotEmpty() &&
                                (user != item.username || secret != item.password))
                    } else {
                        Text(item.username, color = colors.textSecondary)
                        GlassButton("确认删除并同步", { execute { store.save(account, item.delete()) } },
                            Modifier.fillMaxWidth(), GlassButtonTone.Danger, !busy)
                    }
                }
            }
            if (error.isNotBlank()) Text(error, color = colors.danger, style = YuukaType.bodyMedium)
            val back = current == Panel.Details || current == Panel.Saved
            GlassButton(if (busy) "处理中…" else if (back) "返回" else "取消",
                dismiss, Modifier.fillMaxWidth(), GlassButtonTone.Tonal, !busy)
        }
    }
}

@Composable
private fun SecretField(value: String, change: (String) -> Unit, hint: String) {
    var show by remember { mutableStateOf(false) }
    PasswordGlassField(value, change, hint, show, { show = !show }, Modifier.fillMaxWidth())
}
