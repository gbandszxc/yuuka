package com.github.gbandszxc.yuuka.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.ZonedDateTime

@Entity(tableName = "session_tabs")
data class SessionTabEntity(
    @PrimaryKey val id: String,
    val position: Int,
    val groupName: String,
    val url: String,
    val title: String,
    val desktop: Boolean,
    val openerId: String?,
    val selected: Boolean,
    val historyJson: String = "",
    val historyIndex: Int = 0,
)

@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)

@Entity(
    tableName = "bookmarks",
    indices = [
        Index(value = ["parentId"]),
        Index(value = ["deletedAt"]),
    ],
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val parentId: String?,
    val title: String,
    val url: String?,
    val isFolder: Boolean,
    val position: Int,
    val faviconUrl: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?,
)

@Entity(
    tableName = "history",
    indices = [
        Index(value = ["visitedAt"]),
        Index(value = ["url"]),
    ],
)
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val visitedAt: Long,
) {
    companion object {
        const val LIMIT = 5_000
        fun cutoff() = ZonedDateTime.now().minusMonths(3).toInstant().toEpochMilli()
    }
}

@Entity(tableName = "quick_dials")
data class QuickDialEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val position: Int,
    val updatedAt: Long = 0L,
    val deletedAt: Long? = null,
    val favicon: String? = null,
)

data class UserscriptSummaryRow(
    val id: String,
    val name: String,
    val namespace: String,
    val version: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val homepageUrl: String?,
    val supportUrl: String?,
    val updateUrl: String?,
    val downloadUrl: String?,
    val matchesJson: String,
    val includesJson: String,
    val excludesJson: String,
    val excludeMatchesJson: String,
    val grantsJson: String,
    val connectsJson: String,
    val requiresJson: String,
    val resourcesJson: String,
    val runAt: String,
    val noFrames: Boolean,
    val enabled: Boolean,
    val installedAt: Long,
    val updatedAt: Long,
    val headerSnippet: String,
)

@Entity(tableName = "userscripts")
data class UserscriptEntity(
    @PrimaryKey val id: String,
    val name: String,
    val namespace: String,
    val version: String,
    val description: String,
    val author: String,
    val iconUrl: String?,
    val homepageUrl: String?,
    val supportUrl: String?,
    val updateUrl: String?,
    val downloadUrl: String?,
    val matchesJson: String,
    val includesJson: String,
    val excludesJson: String,
    val excludeMatchesJson: String,
    val grantsJson: String,
    val connectsJson: String,
    val requiresJson: String,
    val resourcesJson: String,
    val runAt: String,
    val noFrames: Boolean,
    val sourceCode: String,
    val enabled: Boolean,
    val installedAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "userscript_values",
    primaryKeys = ["scriptId", "key"],
)
data class UserscriptValueEntity(
    val scriptId: String,
    val key: String,
    val valueJson: String,
)

@Entity(
    tableName = "userscript_resources",
    primaryKeys = ["scriptId", "kind", "name"],
)
data class UserscriptResourceEntity(
    val scriptId: String,
    val name: String,
    val url: String,
    val kind: String,
    val contentText: String?,
    val dataUri: String?,
    val updatedAt: Long,
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val status: String,
    val contentUri: String?,
    val errorMessage: String?,
    val createdAt: Long,
    val encryptedResumeData: String? = null,
)

@Entity(tableName = "plugin_states")
data class PluginStateEntity(
    @PrimaryKey val pluginId: String,
    val enabled: Boolean,
    val configJson: String,
)

@Entity(tableName = "webdav_config")
data class WebDavConfigEntity(
    @PrimaryKey val id: Int = 1,
    val presetId: String,
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val encryptedPassword: String,
    val syncSettings: Boolean,
    val syncBookmarks: Boolean,
    val syncProfile: Boolean,
    val syncUserscripts: Boolean,
    val syncHome: Boolean = true,
    val syncHistory: Boolean = true,
    @ColumnInfo(defaultValue = "1") val syncAiVault: Boolean = true,
    @ColumnInfo(defaultValue = "1") val syncProfileVault: Boolean = true,
    val lastSyncAt: Long?,
    val lastSyncStatus: String?,
)

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val nickname: String,
    val bio: String,
    val avatarFileName: String?,
    val updatedAt: Long,
)

@Entity(
    tableName = "translation_cache",
    indices = [Index(value = ["lastAccessedAt"])],
)
data class TranslationCacheEntity(
    @PrimaryKey val cacheKey: String,
    val sourceLang: String,
    val targetLang: String,
    val translatedText: String,
    val updatedAt: Long,
    val lastAccessedAt: Long,
)

@Entity(
    tableName = "translation_glossary",
    indices = [Index(value = ["domain", "deletedAt"])],
)
data class TranslationGlossaryEntity(
    @PrimaryKey val id: String,
    val domain: String,
    val sourceTerm: String,
    val targetTerm: String,
    val caseSensitive: Boolean = false,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)
