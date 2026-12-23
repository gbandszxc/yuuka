package com.github.gbandszxc.yuuka.data.sync

import com.github.gbandszxc.yuuka.data.db.WebDavConfigEntity
import com.github.gbandszxc.yuuka.data.sync.BackupPart.*

internal val standardParts = setOf(Settings, Bookmarks, Profile, Userscripts, Home, History)

internal fun WebDavConfigEntity.syncParts() = buildSet {
    if (syncSettings) add(Settings)
    if (syncBookmarks) add(Bookmarks)
    if (syncProfile) add(Profile)
    if (syncUserscripts) add(Userscripts)
    if (syncHome) add(Home)
    if (syncHistory) add(History)
}

internal fun BackupAccount.select(parts: Set<BackupPart>): BackupAccount {
    val selected = this.parts intersect parts
    val empty = WebDavSyncSnapshot()
    return copy(
        parts = selected,
        data = WebDavSyncSnapshot(
            settings = if (Settings in selected) data.settings else emptyMap(),
            bookmarks = if (Bookmarks in selected) data.bookmarks else emptyList(),
            profile = if (Profile in selected) data.profile else empty.profile,
            avatarBytes = data.avatarBytes.takeIf { Profile in selected },
            userscripts = if (Userscripts in selected) data.userscripts else emptyList(),
            quickDials = if (Home in selected) data.quickDials else emptyList(),
            wallpapers = if (Home in selected) data.wallpapers else emptyMap(),
            history = if (History in selected) data.history else emptyList(),
        ),
        tabs = if (Tabs in selected) tabs else emptyList(),
        vault = vault.takeIf { Vault in selected },
        aiVault = aiVault.takeIf { AiVault in selected },
        profileVault = profileVault.takeIf { ProfileVault in selected },
    )
}

internal fun BackupAccount.receive(
    source: BackupAccount,
    replace: Boolean,
    uploading: Boolean = false,
): BackupAccount {
    require(record.id == source.record.id)
    val local = if (uploading) source.data else data
    val remote = if (uploading) data else source.data
    val engine = WebDavSyncEngine
    fun <T> pick(part: BackupPart, old: T, incoming: T, merge: () -> T): T = when {
        part !in source.parts -> old
        replace || part !in parts -> incoming
        else -> merge()
    }
    val profile = pick(Profile, data.profile, source.data.profile) { engine.mergeProfile(local.profile, remote.profile) }
    val avatar = if (profile === source.data.profile) source.data.avatarBytes else data.avatarBytes
    val result = WebDavSyncSnapshot(
        profile = profile,
        avatarBytes = avatar,
        settings = pick(Settings, data.settings, source.data.settings) {
            engine.mergeSettings(local.settings, remote.settings)
        },
        bookmarks = pick(Bookmarks, data.bookmarks, source.data.bookmarks) {
            engine.mergeBookmarks(local.bookmarks, remote.bookmarks)
        },
        userscripts = pick(Userscripts, data.userscripts, source.data.userscripts) {
            engine.mergeUserscripts(local.userscripts, remote.userscripts)
        },
        history = pick(History, data.history, source.data.history) {
            engine.mergeHistory(local.history, remote.history)
        },
        quickDials = pick(Home, data.quickDials, source.data.quickDials) {
            engine.mergeQuickDials(local.quickDials, remote.quickDials)
        },
        wallpapers = pick(Home, data.wallpapers, source.data.wallpapers) {
            (local.wallpapers.keys + remote.wallpapers.keys).associateWith { slot ->
                val here = local.wallpapers[slot]
                val there = remote.wallpapers[slot]
                when {
                    here == null -> requireNotNull(there)
                    there == null -> here
                    here.meta.fileName != null && here.bytes == null -> there
                    there.meta.updatedAt > here.meta.updatedAt -> there
                    else -> here
                }
            }
        },
    )
    val nextTabs = pick(Tabs, tabs, source.tabs) {
        if (uploading) return@pick source.tabs
        val all = (tabs + source.tabs).distinctBy { it.id }
        val active = all.firstOrNull { it.selected }?.id
        all.mapIndexed { index, tab -> tab.copy(position = index, selected = tab.id == active) }
    }
    val nextRecord = if (Profile in source.parts) {
        record.copy(
            nickname = profile.nickname,
            bio = profile.bio,
            avatarFileName = profile.avatarFileName,
            updatedAt = profile.updatedAt,
        )
    } else record
    return BackupAccount(
        nextRecord, parts + source.parts, result, nextTabs,
        if (Vault in source.parts) source.vault else vault,
        if (AiVault in source.parts) source.aiVault else aiVault,
        if (ProfileVault in source.parts) source.profileVault else profileVault,
    )
}

internal fun syncAccounts(
    local: List<BackupAccount>,
    remote: List<BackupAccount>,
    overwrite: Boolean,
): List<BackupAccount> {
    val here = local.associateBy { it.record.id }
    val there = remote.associateBy { it.record.id }
    val records = WebDavSyncEngine.mergeAccounts(local.map { it.record }, remote.map { it.record })
    return records.map { merged ->
        val device = here[merged.id]
        val cloud = there[merged.id]
        val record = when {
            device != null && cloud != null && Profile !in device.parts && device.record.deletedAt == null &&
                cloud.record.deletedAt == null -> cloud.record
            overwrite && device != null -> device.record
            else -> merged
        }
        when {
            record.deletedAt != null -> BackupAccount(record, emptySet(), WebDavSyncSnapshot())
            device == null || device.record.deletedAt != null -> requireNotNull(cloud)
            cloud == null || cloud.record.deletedAt != null -> device
            else -> cloud.copy(record = record).receive(device, overwrite, uploading = true)
        }
    }
}
