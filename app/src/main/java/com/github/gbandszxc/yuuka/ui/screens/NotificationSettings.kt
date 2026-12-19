package com.github.gbandszxc.yuuka.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.DOWNLOADS
import com.github.gbandszxc.yuuka.data.repository.NotificationAccess
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.components.SettingSwitchRow
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons

@Composable
fun NotificationSettings(
    access: NotificationAccess,
    scripts: Map<String, String>,
    currentOrigin: String?,
    update: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    fun settings(channel: String? = null) {
        val action = if (channel == null) Settings.ACTION_APP_NOTIFICATION_SETTINGS else Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
        context.startActivity(Intent(action).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            putExtra(Settings.EXTRA_CHANNEL_ID, channel)
        })
    }

    GlassCard {
        SettingActionRow(YuukaIcons.Download, stringResource(R.string.notify_downloads), { settings(DOWNLOADS) })
        SettingActionRow(YuukaIcons.Bell, stringResource(R.string.notify_android), { settings() })
    }
    GlassCard {
        val enabled = NotificationAccess.SCRIPTS in access.grants
        SettingSwitchRow(YuukaIcons.Script, stringResource(R.string.notify_scripts), enabled, {
            update(NotificationAccess.SCRIPTS, it)
        })
        if (enabled) scripts.forEach { (id, name) ->
            val key = NotificationAccess.script(id)
            SettingSwitchRow(YuukaIcons.Script, name, key in access.grants, { update(key, it) })
        }
    }
    GlassCard {
        val enabled = NotificationAccess.WEB in access.grants
        SettingSwitchRow(YuukaIcons.Globe, stringResource(R.string.notify_pages), enabled, {
            update(NotificationAccess.WEB, it)
        })
        if (enabled) (listOfNotNull(currentOrigin) + access.origins).distinct().forEach { origin ->
            SettingSwitchRow(YuukaIcons.Globe, origin.removePrefix("https://"), origin in access.grants, {
                update(origin, it)
            })
        }
    }
}
