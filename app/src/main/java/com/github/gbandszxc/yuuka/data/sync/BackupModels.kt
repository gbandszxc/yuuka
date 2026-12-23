package com.github.gbandszxc.yuuka.data.sync

import com.github.gbandszxc.yuuka.data.db.SessionTabEntity

enum class BackupPart { Settings, Bookmarks, Profile, Userscripts, Home, History, Tabs, Vault, AiVault, ProfileVault }

data class BackupAccount(
    val record: AccountSyncRecord,
    val parts: Set<BackupPart>,
    val data: WebDavSyncSnapshot,
    val tabs: List<SessionTabEntity> = emptyList(),
    val vault: String? = null,
    val aiVault: String? = null,
    val profileVault: String? = null,
) {
    fun counts() = parts.associateWith { part ->
        when (part) {
            BackupPart.Settings -> data.settings.size
            BackupPart.Bookmarks -> data.bookmarks.count { it.deletedAt == null }
            BackupPart.Profile -> 1
            BackupPart.Userscripts -> data.userscripts.size
            BackupPart.Home -> data.quickDials.count { it.deletedAt == null } + data.wallpapers.count { it.value.meta.fileName != null }
            BackupPart.History -> data.history.size
            BackupPart.Tabs -> tabs.size
            BackupPart.Vault -> if (vault == null) 0 else 1
            BackupPart.AiVault -> if (aiVault == null) 0 else 1
            BackupPart.ProfileVault -> if (profileVault == null) 0 else 1
        }
    }
}

data class BackupBundle(
    val createdAt: Long,
    val device: String,
    val accounts: List<BackupAccount>,
) {
    val active get() = accounts.filter { it.record.deletedAt == null }

    fun counts(): Map<BackupPart, Int> = buildMap {
        for (account in active) {
            for ((part, count) in account.counts()) put(part, getOrDefault(part, 0) + count)
        }
    }
}

data class BackupSummary(
    val id: String,
    val createdAt: Long,
    val device: String,
    val size: Long,
    val sha256: String,
    val encrypted: Boolean,
    val accounts: Int,
    val counts: Map<BackupPart, Int>,
    val manual: Boolean,
)

data class BackupAccountPreview(
    val id: String,
    val name: String,
    val counts: Map<BackupPart, Int>,
    val localCounts: Map<BackupPart, Int>,
)

data class BackupPreview(val summary: BackupSummary, val accounts: List<BackupAccountPreview>)

class BackupPasswordException : Exception()
class BackupConflictException : Exception()
class GenerationChangedException(
    val current: BackupSummary,
    val localCounts: Map<BackupPart, Int>,
    val restoredLocally: Boolean,
) : Exception()
