package com.github.gbandszxc.yuuka.data.repository

import androidx.annotation.StringRes
import com.github.gbandszxc.yuuka.R
import java.net.URLEncoder

enum class AppLanguage(val localeTag: String?) {
    Auto(null),
    Chinese("zh-CN"),
    English("en"),
}

enum class ThemeMode {
    System,
    Light,
    Dark,
}

enum class HomeTextColor {
    Auto, Light, Dark,
}

enum class MotionSpeedPreset(val durationScale: Float) {
    Snappy(0.75f),
    Balanced(1.0f),
    Gentle(1.25f),
}

enum class SearchEngine(val displayName: String, val searchUrlTemplate: String) {
    Bing("Bing", "https://www.bing.com/search?q=%s"),
    Google("Google", "https://www.google.com/search?q=%s"),
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    Baidu("Baidu", "https://www.baidu.com/s?wd=%s"),
    Custom("Custom", "");

    fun buildSearchUrl(query: String, customSearchUrl: String): String =
        java.net.URLEncoder.encode(query, Charsets.UTF_8.name()).let { resolveTemplate(customSearchUrl).replace("%s", it) }

    fun resolveTemplate(customSearchUrl: String): String {
        if (this != Custom) return searchUrlTemplate
        val custom = customSearchUrl.trim()
        return when {
            custom.isEmpty() -> Google.searchUrlTemplate
            "%s" in custom -> custom
            "{searchTerms}" in custom -> custom.replace("{searchTerms}", "%s")
            else -> "$custom%s"
        }
    }
}

enum class UserAgentMode {
    Mobile,
    Desktop,
    Custom,
}

object MenuActionCatalog {
    const val NEW_TAB = "new_tab"
    const val INCOGNITO = "incognito"
    const val BOOKMARK_PAGE = "bookmark_page"
    const val DESKTOP_UA = "desktop_ua"
    const val FIND_IN_PAGE = "find_in_page"
    const val RELOAD = "reload"
    const val SHARE = "share"
    const val COPY_URL = "copy_url"
    const val HOME_CUSTOMIZE = "home_customize"
    const val CLEAR_DATA = "clear_data"

    val defaultIds: List<String> = listOf(
        NEW_TAB,
        INCOGNITO,
        BOOKMARK_PAGE,
        DESKTOP_UA,
        FIND_IN_PAGE,
        RELOAD,
        SHARE,
        COPY_URL,
    )

    val allIds: List<String> = listOf(
        NEW_TAB,
        INCOGNITO,
        BOOKMARK_PAGE,
        DESKTOP_UA,
        FIND_IN_PAGE,
        RELOAD,
        SHARE,
        COPY_URL,
        HOME_CUSTOMIZE,
        CLEAR_DATA,
    )

    private val validSet = allIds.toSet()

    fun sanitize(rawCsv: String): List<String> {
        if (rawCsv.isBlank()) return emptyList()
        return rawCsv.split(',')
            .map { it.trim() }
            .filter { it in validSet }
            .distinct()
    }
}

data class ClearDataSelection(
    val clearHistory: Boolean = true,
    val clearCache: Boolean = true,
    val clearCookies: Boolean = false,
    val clearSiteStorage: Boolean = false,
    val clearFormData: Boolean = false,
    val clearDownloadRecords: Boolean = false,
    val clearAiCache: Boolean = false,
) {
    val clearsAllSiteContent: Boolean
        get() = clearCache && clearCookies && clearSiteStorage

    val hasAnySelected: Boolean
        get() = clearHistory ||
            clearCache ||
            clearCookies ||
            clearSiteStorage ||
            clearFormData ||
            clearDownloadRecords ||
            clearAiCache
}

data class HomeQuickDialPreset(
    val id: String,
    @param:StringRes val titleRes: Int,
    val url: String,
    val colorArgb: Long,
)

object HomeQuickDialPresets {
    const val SCHEME_PREFIX = "yuuka://action/"
    const val URL_BOOKMARKS = "${SCHEME_PREFIX}bookmarks"
    const val URL_HISTORY = "${SCHEME_PREFIX}history"
    const val URL_DOWNLOADS = "${SCHEME_PREFIX}downloads"
    const val URL_USERSCRIPTS = "${SCHEME_PREFIX}userscripts"
    const val URL_PLUGINS = "${SCHEME_PREFIX}plugins"
    const val URL_INCOGNITO = "${SCHEME_PREFIX}incognito"
    const val URL_SETTINGS = "${SCHEME_PREFIX}settings"
    const val URL_ACCOUNTS = "${SCHEME_PREFIX}accounts"

    val all: List<HomeQuickDialPreset> = listOf(
        HomeQuickDialPreset("bookmarks", R.string.common_bookmarks, URL_BOOKMARKS, 0xFFF59E0B),
        HomeQuickDialPreset("history", R.string.quick_dial_history, URL_HISTORY, 0xFF6366F1),
        HomeQuickDialPreset("downloads", R.string.common_downloads, URL_DOWNLOADS, 0xFF10B981),
        HomeQuickDialPreset("userscripts", R.string.quick_dial_userscripts, URL_USERSCRIPTS, 0xFFEC4899),
        HomeQuickDialPreset("plugins", R.string.quick_dial_plugins, URL_PLUGINS, 0xFF8B5CF6),
        HomeQuickDialPreset("incognito", R.string.quick_dial_incognito, URL_INCOGNITO, 0xFF475569),
        HomeQuickDialPreset("settings", R.string.common_settings, URL_SETTINGS, 0xFF0EA5E9),
        HomeQuickDialPreset("accounts", R.string.common_account_sync, URL_ACCOUNTS, 0xFF3B82F6),
    )

    private val byUrlMap = all.associateBy { it.url }
    val initial = listOf(byUrlMap.getValue(URL_BOOKMARKS), byUrlMap.getValue(URL_HISTORY))

    fun byUrl(url: String): HomeQuickDialPreset? = byUrlMap[url.trim()]
}

enum class ScriptCheckInterval(val hours: Long) {
    Manual(0), SixHours(6), Daily(24), Weekly(168),
}

enum class SearchPreview(val bookmarks: Boolean, val history: Boolean) {
    None(false, false), Bookmarks(true, false), History(false, true), Both(true, true);

    fun withSources(bookmarks: Boolean = this.bookmarks, history: Boolean = this.history) =
        entries.first { it.bookmarks == bookmarks && it.history == history }
}

data class WallpaperFrame(val zoom: Float, val x: Float, val y: Float) {
    fun encode(timestamp: Long) = "$timestamp,$zoom,$x,$y"

    companion object {
        fun decode(raw: String?, timestamp: Long): WallpaperFrame? {
            val values = raw?.split(',') ?: return null
            if (values.size != 4 || values[0].toLongOrNull() != timestamp) return null
            val zoom = values[1].toFloatOrNull() ?: return null
            val x = values[2].toFloatOrNull() ?: return null
            val y = values[3].toFloatOrNull() ?: return null
            return WallpaperFrame(zoom, x, y).takeIf { zoom in 1f..8f && x in 0f..1f && y in 0f..1f }
        }
    }
}

class WallpaperEdit(val cropped: ByteArray, val source: ByteArray?, val frame: WallpaperFrame)

enum class WallpaperSlot(val id: String) {
    PhonePortrait("phone_portrait"),
    PhoneLandscape("phone_landscape"),
    TabletPortrait("tablet_portrait"),
    TabletLandscape("tablet_landscape");

    val suffix get() = if (this == PhonePortrait) "" else "_$id"
    val fileName get() = "home_wallpaper$suffix.jpg"
    val metaName get() = "home_wallpaper$suffix.json"

    companion object {
        fun forScreen(smallestWidthDp: Int, landscape: Boolean) = when {
            smallestWidthDp >= 600 -> if (landscape) TabletLandscape else TabletPortrait
            landscape -> PhoneLandscape
            else -> PhonePortrait
        }
    }
}

data class HomeWallpaper(
    val fileName: String? = null,
    val updatedAt: Long = 0,
    val opacity: Int = 100,
    val frame: WallpaperFrame? = null,
)

data class HomeStyle(
    val logoSize: Int = 64,
    val logoOpacity: Int = 100,
    val searchRadius: Int = 100,
    val searchOpacity: Int = 0,
    val searchHeight: Int = 50,
    val searchWidth: Int = 100,
    val searchRim: Int = 9,
    val searchFontSize: Int = 15,
    val iconSize: Int = 48,
    val iconRadius: Int = 100,
    val labelSize: Int = 11,
)

enum class StartupMode { Restore, Clear, Homepage }

data class DownloadSettings(
    val threads: Int = 3,
    val minSegmentMiB: Int = 2,
    val directoryUri: String = "",
) {
    companion object {
        val threadRange = 1..6
        val segmentSizes = listOf(1, 2, 4, 8, 16)
    }
}

data class BrowserSettings(
    val downloads: DownloadSettings = DownloadSettings(),
    val startupMode: StartupMode = StartupMode.Restore,
    val homeUrl: String = "",
    val scriptCheckInterval: ScriptCheckInterval = ScriptCheckInterval.Daily,
    val searchPreview: SearchPreview = SearchPreview.None,
    val sites: Map<String, SiteSettings> = emptyMap(),
    val appLanguage: AppLanguage = AppLanguage.Auto,
    val themeMode: ThemeMode = ThemeMode.System,
    val motionPreset: MotionSpeedPreset = MotionSpeedPreset.Balanced,
    val searchEngine: SearchEngine = SearchEngine.Google,
    val customSearchUrl: String = "",
    val defaultUaMode: UserAgentMode = UserAgentMode.Mobile,
    val customUa: String = "",
    val textZoomPercent: Int = 100,
    val javaScriptEnabled: Boolean = true,
    val acceptCookies: Boolean = true,
    val doNotTrack: Boolean = false,
    val blockThirdPartyCookies: Boolean = false,
    val homeStyle: HomeStyle = HomeStyle(),
    val homeShowLogo: Boolean = true,
    val homeSwipeToSearch: Boolean = true,
    val webPullToRefresh: Boolean = true,
    val homeGridColumns: Int = 5,
    val homeGridRows: Int = 3,
    val tabListMode: Boolean = false,
    val wallpapers: Map<WallpaperSlot, HomeWallpaper> = emptyMap(),
    val wallpaperSlot: WallpaperSlot = WallpaperSlot.PhonePortrait,
    val homeTextColor: HomeTextColor = HomeTextColor.Auto,
    val menuActionIds: List<String> = MenuActionCatalog.defaultIds,
    val updatedAt: Long = 0L,
) {
    val wallpaper get() = wallpapers[wallpaperSlot] ?: HomeWallpaper()

    fun withWallpaperOpacity(opacity: Int) =
        copy(wallpapers = wallpapers + (wallpaperSlot to wallpaper.copy(opacity = opacity)))
}

data class WebDavConfigInput(
    val presetId: String,
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val password: String?,
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val syncHome: Boolean = true,
    val syncHistory: Boolean = true,
    val syncAiVault: Boolean = true,
    val syncProfileVault: Boolean = true,
)

data class SyncResult(
    val success: Boolean,
    val message: String,
    val syncedAt: Long = System.currentTimeMillis(),
    val downloadedCount: Int = 0,
)

data class UserProfile(
    val nickname: String = "Yuuka",
    val bio: String = "",
    val avatarFileName: String? = null,
    val avatarPath: String? = null,
    val updatedAt: Long = 0L,
)

data class UserAccount(
    val id: String,
    val nickname: String,
    val bio: String = "",
    val avatarFileName: String? = null,
    val avatarPath: String? = null,
    val position: Int = 0,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

data class WebDavConfigSummary(
    val presetId: String,
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val hasPassword: Boolean,
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val syncHome: Boolean = true,
    val syncHistory: Boolean = true,
    val syncAiVault: Boolean = true,
    val syncProfileVault: Boolean = true,
    val lastSyncAt: Long?,
    val lastSyncStatus: String?,
)
