package com.github.gbandszxc.yuuka.ui.screens

import androidx.compose.runtime.Composable
import com.github.gbandszxc.yuuka.browser.WebViewDiagnostics
import com.github.gbandszxc.yuuka.browser.WebViewHealth
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.repository.BackupManager
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.ClearDataSelection
import com.github.gbandszxc.yuuka.data.repository.SyncResult
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.data.repository.UserProfile
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigInput
import com.github.gbandszxc.yuuka.data.repository.WebDavConfigSummary
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials

data class SettingsHostState(
    val settings: BrowserSettings,
    val accounts: List<UserAccount>,
    val activeAccount: UserAccount,
    val profile: UserProfile,
    val webDavSummary: WebDavConfigSummary?,
    val webViewDiagnostics: WebViewDiagnostics,
    val scriptUpdates: Int,
    val enabledPluginsCount: Int,
    val aiModelBadge: String? = null,
    val autofillProfileCount: Int = 0,
    val autofillPluginEnabled: Boolean = false,
    val anyAiCachePluginEnabled: Boolean = false,
    val backups: BackupManager,
    val notificationSettings: @Composable () -> Unit,
)

data class SettingsHostActions(
    val onEditHome: () -> Unit,
    val onSwitchAccount: (String) -> Unit,
    val onCreateAccount: suspend (String, ByteArray?) -> Unit,
    val onDeleteAccount: suspend (String) -> Unit,
    val onUpdateSettings: suspend ((BrowserSettings) -> BrowserSettings) -> Unit,
    val onClearBrowsingData: (ClearDataSelection) -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onRefreshWebViewDiagnostics: () -> Unit,
    val onSaveProfile: suspend (String) -> Unit,
    val onSaveAvatarBytes: suspend (ByteArray, String) -> Unit,
    val onClearAvatar: suspend () -> Unit,
    val onSaveWebDavConfig: suspend (WebDavConfigInput) -> Unit,
    val onClearWebDavConfig: suspend () -> Unit,
    val onTestWebDav: suspend (ResolvedWebDavCredentials) -> SyncResult,
    val onCheckAppUpdate: () -> Unit,
    val onShowToast: (String) -> Unit,
)

internal fun WebViewHealth.labelRes(): Int = when (this) {
    WebViewHealth.Modern -> R.string.webview_health_modern
    WebViewHealth.Aging -> R.string.webview_health_aging
    WebViewHealth.Outdated -> R.string.webview_health_outdated
    WebViewHealth.Missing -> R.string.webview_health_missing
}
