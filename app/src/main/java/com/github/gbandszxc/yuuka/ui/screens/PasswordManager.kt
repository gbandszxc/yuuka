package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.gbandszxc.yuuka.YuukaApp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.PasswordPrompt
import com.github.gbandszxc.yuuka.data.crypto.SiteLogin
import com.github.gbandszxc.yuuka.data.crypto.displayLoginOrigin
import com.github.gbandszxc.yuuka.data.crypto.lanPermission
import com.github.gbandszxc.yuuka.data.crypto.manualLoginOrigin
import com.github.gbandszxc.yuuka.data.crypto.privateLanIp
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
    val fillAction = stringResource(R.string.password_action_fill)
    val updateAction = stringResource(R.string.password_action_update)
    val saveAction = stringResource(R.string.common_save)
    val action = when {
        login == null -> fillAction
        request.choices.any { it.id == login.id } -> updateAction
        else -> saveAction
    }
    val title = stringResource(R.string.password_prompt_title, action)
    val fillPassword = stringResource(R.string.password_fill_password)
    val actionSync = stringResource(R.string.password_prompt_action_sync, action)
    val cancel = stringResource(R.string.common_cancel)
    GlassDialog(true, dismiss, secure = true) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            Text(title, color = colors.textPrimary, style = YuukaType.headline)
            Text(displayLoginOrigin(request.origin), color = colors.textPrimary, style = YuukaType.bodyMedium)
            if (request.origin.startsWith("http://")) {
                Text(
                    stringResource(R.string.password_prompt_http_warning),
                    color = colors.danger,
                    style = YuukaType.bodyMedium,
                )
            }
            if (login == null) {
                for (item in request.choices) {
                    GlassButton(item.username.ifBlank { fillPassword }, {
                        request.fill(item)
                        dismiss()
                    }, Modifier.fillMaxWidth())
                }
            } else {
                if (login.username.isNotEmpty()) Text(login.username, color = colors.textSecondary)
                GlassButton(actionSync, {
                    dismiss()
                    save(login)
                }, Modifier.fillMaxWidth())
            }
            GlassButton(cancel, dismiss, Modifier.fillMaxWidth(), GlassButtonTone.Tonal)
        }
    }
}

@Composable
internal fun PasswordManagerSetting(account: String, configured: Boolean, onShowToast: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as YuukaApp
    val store = app.repository.passwords
    val state by store.states.collectAsStateWithLifecycle()
    if (state.account != account) return
    val items = state.vault?.logins.orEmpty()
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val systemManagerLabel = stringResource(R.string.password_manager_system)
    val yuukaManagerLabel = stringResource(R.string.password_manager_yuuka_webdav)
    val noUsernameLabel = stringResource(R.string.password_no_username)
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
        YuukaIcons.Lock, stringResource(R.string.password_manager_title), { open(Panel.Choose) },
        valueBadge = when {
            state.pending -> stringResource(R.string.password_state_pending)
            !state.enabled -> stringResource(R.string.password_state_system)
            state.locked -> stringResource(R.string.password_state_locked)
            else -> "Yuuka · WebDAV"
        },
    )
    if (state.enabled) {
        SettingActionRow(YuukaIcons.TabList, stringResource(R.string.password_saved_passwords), {
            open(if (state.locked) Panel.Unlock else Panel.Saved)
        }, valueBadge = if (state.locked) stringResource(R.string.password_state_locked) else items.size.toString())
        if (!state.locked) {
            SettingActionRow(YuukaIcons.Plus, stringResource(R.string.password_add), { open(Panel.Add) })
            SettingActionRow(YuukaIcons.Shield, stringResource(R.string.password_lan_http), { open(Panel.Lan) },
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
                    Panel.Choose -> stringResource(R.string.password_manager_title)
                    Panel.Create -> stringResource(R.string.password_create_master)
                    Panel.Unlock -> stringResource(R.string.password_unlock_vault)
                    Panel.Saved -> stringResource(R.string.password_saved_passwords)
                    Panel.Add -> stringResource(R.string.password_add)
                    Panel.Lan -> stringResource(R.string.password_lan_http)
                    Panel.Details -> stringResource(R.string.password_site_password)
                    Panel.Verify -> stringResource(R.string.password_verify_master)
                    Panel.Edit -> stringResource(R.string.password_edit_site_password)
                    Panel.Delete -> stringResource(R.string.password_delete_site_password)
                },
                color = colors.textPrimary, style = YuukaType.headline,
            )
            when (current) {
                Panel.Choose -> {
                    GlassButton(
                        if (!state.enabled) "✓ $systemManagerLabel" else systemManagerLabel,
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
                        if (state.enabled) "✓ $yuukaManagerLabel" else yuukaManagerLabel,
                        {
                            when {
                                state.locked -> {
                                    requestedMode = true
                                    open(Panel.Unlock)
                                }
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
                        enabled = !busy && (configured || state.locked || state.enabled),
                    )
                }
                Panel.Saved -> {
                    GlassButton(stringResource(R.string.password_add), { open(Panel.Add) }, Modifier.fillMaxWidth(), leadingIcon = YuukaIcons.Plus)
                    if (items.isEmpty()) {
                        Text(stringResource(R.string.password_no_saved), color = colors.textSecondary)
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        ) {
                            items(items.size) { idx ->
                                val item = items[idx]
                                Column(Modifier.fillMaxWidth().clickable {
                                    selected = item
                                    open(Panel.Details)
                                }.padding(vertical = 8.dp)) {
                                    Text(displayLoginOrigin(item.origin), color = colors.textPrimary, style = YuukaType.bodyMedium)
                                    Text(item.username.ifBlank { noUsernameLabel }, color = colors.textSecondary)
                                }
                            }
                        }
                    }
                }
                Panel.Lan -> {
                    var address by remember {
                        val tab = app.tabManager.activeTab?.takeUnless { it.isIncognito || it.isHome }
                        mutableStateOf(privateLanIp(tab?.url)?.takeUnless { it in state.allowedLan }.orEmpty())
                    }
                    val grant = lanPermission(address)
                    Text(
                        stringResource(R.string.password_lan_warning),
                        color = colors.danger,
                        style = YuukaType.bodyMedium,
                    )
                    GlassTextField(
                        address,
                        { address = it; error = "" },
                        stringResource(R.string.password_lan_address_placeholder),
                        Modifier.fillMaxWidth(),
                    )
                    GlassButton(
                        if (grant != null && ':' !in grant) {
                            stringResource(R.string.password_lan_allow_all_ports)
                        } else {
                            stringResource(R.string.password_lan_allow_address)
                        },
                        {
                            when {
                                grant == null -> error = context.getString(R.string.password_lan_invalid_address)
                                grant in state.allowedLan -> error = context.getString(R.string.password_lan_already_allowed)
                                else -> execute { store.setLanPermission(account, displayLoginOrigin(grant), true) }
                            }
                        },
                        Modifier.fillMaxWidth(),
                        enabled = !busy && address.isNotBlank(),
                    )
                    for (allowed in state.allowedLan) {
                        val target = displayLoginOrigin(allowed)
                        val label = if (':' in allowed) {
                            target
                        } else {
                            stringResource(R.string.password_lan_all_ports_suffix, target)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                            Text(label, Modifier.weight(1f), color = colors.textPrimary, style = YuukaType.bodyMedium)
                            GlassButton(stringResource(R.string.password_revoke), { execute { store.setLanPermission(account, target, false) } },
                                tone = GlassButtonTone.Danger, enabled = !busy)
                        }
                    }
                }
                Panel.Add -> {
                    var website by remember { mutableStateOf("") }
                    var user by remember { mutableStateOf("") }
                    var secret by remember { mutableStateOf("") }
                    GlassTextField(
                        website,
                        { website = it },
                        stringResource(R.string.password_site_placeholder),
                        Modifier.fillMaxWidth(),
                    )
                    GlassTextField(
                        user,
                        { user = it },
                        stringResource(R.string.sync_username_placeholder),
                        Modifier.fillMaxWidth(),
                    )
                    SecretField(secret, { secret = it }, stringResource(R.string.password_site_password))
                    GlassButton(stringResource(R.string.password_save_and_sync), {
                        val origin = manualLoginOrigin(website, state.allowedLan)
                        if (origin == null) error = context.getString(R.string.password_invalid_https_or_lan)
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
                            stringResource(R.string.password_master_warning),
                            Modifier.fillMaxWidth().background(colors.dangerSoft, YuukaShapes.control).padding(14.dp),
                            color = colors.danger, style = YuukaType.bodyMedium,
                        )
                    }
                    SecretField(master, {
                        master = it
                        saved = false
                    }, if (create) {
                        stringResource(R.string.password_master_create_placeholder)
                    } else {
                        stringResource(R.string.password_master_existing_placeholder)
                    })
                    if (create) {
                        SecretField(repeat, { repeat = it }, stringResource(R.string.password_master_repeat_placeholder))
                        Row(Modifier.clickable { saved = !saved }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(saved, { saved = it })
                            Text(
                                stringResource(R.string.password_master_saved_confirm),
                                color = colors.textPrimary,
                                style = YuukaType.body,
                            )
                        }
                    }
                    GlassButton(
                        if (create) {
                            stringResource(R.string.password_enable_and_sync)
                        } else if (verify) {
                            stringResource(R.string.password_verify_and_show)
                        } else {
                            stringResource(R.string.password_unlock)
                        },
                        {
                            if (create && master != repeat) error = context.getString(R.string.password_master_mismatch)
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
                        Text(item.username.ifBlank { noUsernameLabel }, color = colors.textSecondary)
                        Text("••••••••", color = colors.textPrimary, style = YuukaType.title)
                        GlassButton(stringResource(R.string.password_show_password), { open(Panel.Verify) }, Modifier.fillMaxWidth())
                        GlassButton(
                            stringResource(R.string.common_delete),
                            { open(Panel.Delete) },
                            Modifier.fillMaxWidth(),
                            GlassButtonTone.Danger,
                        )
                    } else if (current == Panel.Edit) {
                        var user by remember { mutableStateOf(item.username) }
                        var secret by remember { mutableStateOf(item.password) }
                        GlassTextField(
                            user,
                            { user = it },
                            stringResource(R.string.sync_username_placeholder),
                            Modifier.fillMaxWidth(),
                        )
                        PasswordGlassField(
                            secret,
                            { secret = it },
                            stringResource(R.string.password_site_password),
                            true,
                            dismiss,
                            Modifier.fillMaxWidth(),
                        )
                        GlassButton(stringResource(R.string.password_save_and_sync), { execute { store.save(account, item.edit(user, secret)) } },
                            Modifier.fillMaxWidth(), enabled = !busy && secret.isNotEmpty() &&
                                (user != item.username || secret != item.password))
                    } else {
                        Text(item.username, color = colors.textSecondary)
                        GlassButton(stringResource(R.string.password_confirm_delete_and_sync), { execute { store.save(account, item.delete()) } },
                            Modifier.fillMaxWidth(), GlassButtonTone.Danger, !busy)
                    }
                }
            }
            if (error.isNotBlank()) Text(error, color = colors.danger, style = YuukaType.bodyMedium)
            val back = current == Panel.Details || current == Panel.Saved
            GlassButton(
                if (busy) {
                    stringResource(R.string.password_processing)
                } else if (back) {
                    stringResource(R.string.common_back)
                } else {
                    stringResource(R.string.common_cancel)
                },
                dismiss, Modifier.fillMaxWidth(), GlassButtonTone.Tonal, !busy)
        }
    }
}

@Composable
private fun SecretField(value: String, change: (String) -> Unit, hint: String) {
    var show by remember { mutableStateOf(false) }
    PasswordGlassField(value, change, hint, show, { show = !show }, Modifier.fillMaxWidth())
}
