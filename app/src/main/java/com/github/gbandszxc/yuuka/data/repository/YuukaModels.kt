package com.github.gbandszxc.yuuka.data.repository

import java.net.URLEncoder

enum class ThemeMode {
    System,
    Light,
    Dark,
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

    fun buildSearchUrl(query: String, customSearchUrl: String): String {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        if (this != Custom) {
            return searchUrlTemplate.replace("%s", encoded)
        }
        val custom = customSearchUrl.trim()
        if (custom.isEmpty()) {
            return Bing.searchUrlTemplate.replace("%s", encoded)
        }
        return when {
            "%s" in custom -> custom.replace("%s", encoded)
            "{searchTerms}" in custom -> custom.replace("{searchTerms}", encoded)
            else -> "$custom$encoded"
        }
    }
}

enum class UserAgentMode {
    Mobile,
    Desktop,
    Custom,
}

data class BrowserSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val motionPreset: MotionSpeedPreset = MotionSpeedPreset.Balanced,
    val searchEngine: SearchEngine = SearchEngine.Bing,
    val customSearchUrl: String = "",
    val defaultUaMode: UserAgentMode = UserAgentMode.Mobile,
    val customUa: String = "",
    val autoHideToolbar: Boolean = true,
    val textZoomPercent: Int = 100,
    val javaScriptEnabled: Boolean = true,
    val acceptCookies: Boolean = true,
    val doNotTrack: Boolean = false,
    val blockThirdPartyCookies: Boolean = false,
    val updatedAt: Long = 0L,
)

data class SyncResult(
    val success: Boolean,
    val message: String,
    val syncedAt: Long = System.currentTimeMillis(),
    val uploadedCount: Int = 0,
    val downloadedCount: Int = 0,
)

data class UserProfile(
    val nickname: String = "Yuuka",
    val bio: String = "",
    val avatarFileName: String? = null,
    val avatarPath: String? = null,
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
    val lastSyncAt: Long?,
    val lastSyncStatus: String?,
)

data class WebDavConfigEditable(
    val presetId: String,
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val password: String,
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val lastSyncAt: Long?,
    val lastSyncStatus: String?,
)
