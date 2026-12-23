package com.github.gbandszxc.yuuka.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.github.gbandszxc.yuuka.data.bookmark.bookmarkSubtree
import com.github.gbandszxc.yuuka.data.bookmark.planBookmarkMove
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionTabDao {
    @Query("SELECT COUNT(*) FROM session_tabs")
    suspend fun count(): Int

    @Query("SELECT * FROM session_tabs ORDER BY position")
    suspend fun load(): List<SessionTabEntity>

    @Query("DELETE FROM session_tabs")
    suspend fun clear()

    @Insert
    suspend fun insert(tabs: List<SessionTabEntity>)

    @Transaction
    suspend fun replace(tabs: List<SessionTabEntity>) {
        clear()
        insert(tabs)
    }
}

@Dao
interface SettingDao {
    @Query("SELECT * FROM settings WHERE `key` NOT IN ('password_vault_v1', 'password_lan_permissions', 'ai_config_local_v1', 'ai_vault_v1', 'profile_vault_local_v1', 'profile_vault_v1')")
    fun observeNonVault(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings WHERE `key` = :key LIMIT 1")
    fun observeByKey(key: String): Flow<SettingEntity?>

    @Query("SELECT * FROM settings WHERE `key` IN (:keys)")
    fun observeByKeys(keys: List<String>): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings WHERE `key` LIKE :prefix || '%'")
    fun observeByPrefix(prefix: String): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings")
    fun observeAll(): Flow<List<SettingEntity>>

    @Query("SELECT * FROM settings")
    suspend fun getAll(): List<SettingEntity>

    @Query("SELECT * FROM settings WHERE `key` = :key LIMIT 1")
    suspend fun getByKey(key: String): SettingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SettingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SettingEntity>)

    @Query("DELETE FROM settings WHERE `key` = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE deletedAt IS NULL ORDER BY position ASC, createdAt ASC")
    fun observeActive(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE deletedAt IS NULL ORDER BY position ASC, createdAt ASC")
    suspend fun getActive(): List<BookmarkEntity>

    @Query("SELECT COUNT(*) FROM bookmarks WHERE deletedAt IS NULL")
    suspend fun countActive(): Int

    @Query("SELECT * FROM bookmarks ORDER BY position ASC, createdAt ASC")
    suspend fun getAll(): List<BookmarkEntity>

    @Query(
        "SELECT * FROM bookmarks WHERE deletedAt IS NULL AND ((:parentId IS NULL AND parentId IS NULL) OR parentId = :parentId) ORDER BY position ASC, createdAt ASC",
    )
    suspend fun getActiveByParent(parentId: String?): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BookmarkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<BookmarkEntity>)

    @Transaction
    suspend fun updateBookmarks(ids: Set<String>, parentId: String?, title: String?, url: String?): Boolean {
        val moved = getActive().planBookmarkMove(ids, parentId, System.currentTimeMillis()) ?: return false
        if (title == null) {
            upsertAll(moved)
        } else {
            val item = moved.singleOrNull() ?: return false
            upsert(item.copy(
                title = title.trim().ifEmpty { item.title },
                url = if (item.isFolder) null else url?.trim()?.ifBlank { item.url } ?: item.url,
            ))
        }
        return true
    }

    @Transaction
    suspend fun deleteBookmarks(ids: Set<String>) {
        val all = getActive()
        val subtree = all.bookmarkSubtree(ids)
        val now = System.currentTimeMillis()
        upsertAll(all.filter { it.id in subtree }.map { it.copy(deletedAt = now, updatedAt = now) })
    }

    @Query("""
        UPDATE bookmarks SET deletedAt = NULL, updatedAt = :now
        WHERE id = :id AND deletedAt = :removedAt AND isFolder = 0
        AND (parentId IS NULL OR parentId IN (SELECT id FROM bookmarks WHERE isFolder = 1 AND deletedAt IS NULL))
    """)
    suspend fun restoreBookmark(id: String, removedAt: Long, now: Long): Int

    @Query("UPDATE bookmarks SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(id: String, deletedAt: Long, updatedAt: Long)

    @Query("DELETE FROM bookmarks")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(entities: List<BookmarkEntity>) {
        clearAll()
        upsertAll(entities)
    }
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visitedAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntity>>

    @Query("DELETE FROM history WHERE visitedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query("SELECT COUNT(*) FROM history")
    suspend fun count(): Int

    @Query("DELETE FROM history WHERE id IN (SELECT id FROM history ORDER BY visitedAt DESC, id DESC LIMIT -1 OFFSET :limit)")
    suspend fun trimExcess(limit: Int)

    @Transaction
    suspend fun prune(cutoff: Long = HistoryEntity.cutoff(), limit: Int = HistoryEntity.LIMIT) {
        deleteOlderThan(cutoff)
        if (count() > limit) trimExcess(limit)
    }

    @Query("SELECT * FROM history ORDER BY visitedAt DESC, id DESC LIMIT 1")
    suspend fun getLatest(): HistoryEntity?

    @Query("SELECT * FROM history ORDER BY visitedAt DESC, id DESC")
    suspend fun getAll(): List<HistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: HistoryEntity): Long

    @Transaction
    suspend fun record(entity: HistoryEntity) {
        insert(entity)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<HistoryEntity>)

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT DISTINCT url FROM history")
    suspend fun getUrls(): List<String>

    @Query("DELETE FROM history WHERE url IN (:urls)")
    suspend fun deleteUrls(urls: List<String>)

    @Query("DELETE FROM history")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(entities: List<HistoryEntity>) {
        clearAll()
        if (entities.isNotEmpty()) {
            insertAll(entities)
            prune()
        }
    }
}

@Dao
interface QuickDialDao {
    @Query("SELECT * FROM quick_dials WHERE deletedAt IS NULL ORDER BY position ASC")
    fun observeActive(): Flow<List<QuickDialEntity>>

    @Query("SELECT * FROM quick_dials WHERE deletedAt IS NULL ORDER BY position ASC")
    suspend fun getActive(): List<QuickDialEntity>

    @Query("SELECT * FROM quick_dials ORDER BY position ASC")
    suspend fun getAll(): List<QuickDialEntity>

    @Query("SELECT * FROM quick_dials WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): QuickDialEntity?

    @Query("SELECT COUNT(*) FROM quick_dials WHERE deletedAt IS NULL")
    suspend fun countActive(): Int

    @Query("SELECT COUNT(*) FROM quick_dials")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: QuickDialEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<QuickDialEntity>)

    @Query("""
        UPDATE quick_dials SET title = :title, favicon = COALESCE(favicon, :favicon), updatedAt = :now
        WHERE id = :id AND url = :url AND title = :oldTitle AND deletedAt IS NULL
    """)
    suspend fun applySiteInfo(id: String, url: String, oldTitle: String, title: String, favicon: String?, now: Long)

    @Query("UPDATE quick_dials SET deletedAt = :deletedAt, updatedAt = :updatedAt, favicon = NULL WHERE id = :id")
    suspend fun markDeleted(id: String, deletedAt: Long, updatedAt: Long)

    @Query("DELETE FROM quick_dials")
    suspend fun clearAll()

    @Transaction
    suspend fun applySync(previous: List<QuickDialEntity>, synced: List<QuickDialEntity>) {
        if (previous == synced) return
        val before = previous.associateBy { it.id }
        val edits = getAll().filter { it != before[it.id] }
        clearAll()
        if (synced.isNotEmpty()) upsertAll(synced)
        if (edits.isNotEmpty()) upsertAll(edits)
    }
}

@Dao
interface UserscriptDao {
    @Query(
        """
        SELECT id, name, namespace, version, description, author, iconUrl, homepageUrl, supportUrl,
               updateUrl, downloadUrl, matchesJson, includesJson, excludesJson, excludeMatchesJson,
               grantsJson, connectsJson, requiresJson, resourcesJson, runAt, noFrames, enabled,
               installedAt, updatedAt,
               CASE WHEN instr(sourceCode, '==/UserScript==') > 0
                    THEN substr(sourceCode, 1, instr(sourceCode, '==/UserScript==') + 20)
                    ELSE substr(sourceCode, 1, 4096) END AS headerSnippet
        FROM userscripts ORDER BY installedAt DESC
        """,
    )
    fun observeSummaries(): Flow<List<UserscriptSummaryRow>>

    @Query("SELECT * FROM userscripts ORDER BY installedAt DESC")
    fun observeAll(): Flow<List<UserscriptEntity>>

    @Query("SELECT COUNT(*) FROM userscripts")
    suspend fun count(): Int

    @Query("SELECT * FROM userscripts ORDER BY installedAt DESC")
    suspend fun getAll(): List<UserscriptEntity>

    @Query("SELECT * FROM userscripts WHERE enabled = 1 ORDER BY installedAt ASC")
    suspend fun getEnabled(): List<UserscriptEntity>

    @Query("SELECT * FROM userscripts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): UserscriptEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserscriptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<UserscriptEntity>)

    @Query("UPDATE userscripts SET enabled = :enabled, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setEnabled(id: String, enabled: Boolean, updatedAt: Long)

    @Query("DELETE FROM userscripts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM userscripts")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(entities: List<UserscriptEntity>) {
        clearAll()
        upsertAll(entities)
    }
}

@Dao
interface UserscriptValueDao {
    @Query("SELECT * FROM userscript_values WHERE scriptId = :scriptId")
    suspend fun getByScript(scriptId: String): List<UserscriptValueEntity>

    @Query("SELECT * FROM userscript_values WHERE scriptId IN (:scriptIds)")
    suspend fun getByScripts(scriptIds: List<String>): List<UserscriptValueEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserscriptValueEntity)

    @Query("DELETE FROM userscript_values WHERE scriptId = :scriptId AND `key` = :key")
    suspend fun deleteValue(scriptId: String, key: String)

    @Query("DELETE FROM userscript_values WHERE scriptId = :scriptId")
    suspend fun deleteByScript(scriptId: String)
}

@Dao
interface UserscriptResourceDao {
    @Query("SELECT * FROM userscript_resources WHERE scriptId = :scriptId")
    suspend fun getByScript(scriptId: String): List<UserscriptResourceEntity>

    @Query("SELECT * FROM userscript_resources WHERE scriptId IN (:scriptIds)")
    suspend fun getByScripts(scriptIds: List<String>): List<UserscriptResourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<UserscriptResourceEntity>)

    @Query("DELETE FROM userscript_resources WHERE scriptId = :scriptId")
    suspend fun deleteByScript(scriptId: String)

    @Transaction
    suspend fun replaceByScript(scriptId: String, resources: List<UserscriptResourceEntity>) {
        deleteByScript(scriptId)
        if (resources.isNotEmpty()) {
            upsertAll(resources)
        }
    }
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    suspend fun getAll(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM downloads WHERE status NOT IN ('Pending', 'Running', 'Paused')")
    suspend fun getFinished(): List<DownloadEntity>

    @Query("DELETE FROM downloads WHERE id IN (:ids) AND status NOT IN ('Pending', 'Running', 'Paused')")
    suspend fun deleteFinished(ids: List<String>)
}

@Dao
interface PluginStateDao {
    @Query("SELECT * FROM plugin_states")
    fun observeAll(): Flow<List<PluginStateEntity>>

    @Query("SELECT * FROM plugin_states WHERE pluginId = :pluginId LIMIT 1")
    suspend fun getById(pluginId: String): PluginStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PluginStateEntity)
}

@Dao
interface WebDavConfigDao {
    @Query("SELECT * FROM webdav_config WHERE id = 1 LIMIT 1")
    fun observe(): Flow<WebDavConfigEntity?>

    @Query("SELECT * FROM webdav_config WHERE id = 1 LIMIT 1")
    suspend fun get(): WebDavConfigEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WebDavConfigEntity)

    @Query("DELETE FROM webdav_config")
    suspend fun clear()
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    fun observe(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1 LIMIT 1")
    suspend fun get(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: UserProfileEntity)

    @Query("DELETE FROM user_profile")
    suspend fun clear()
}

@Dao
interface TranslationCacheDao {
    @Query("SELECT * FROM translation_cache WHERE cacheKey IN (:keys)")
    suspend fun getByKeys(keys: List<String>): List<TranslationCacheEntity>

    @Query("UPDATE translation_cache SET lastAccessedAt = :now WHERE cacheKey IN (:keys)")
    suspend fun touchAccessed(keys: List<String>, now: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<TranslationCacheEntity>)

    @Query("DELETE FROM translation_cache")
    suspend fun clearAll()

    @Query("DELETE FROM translation_cache WHERE lastAccessedAt < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)

    @Query("DELETE FROM translation_cache WHERE cacheKey IN (SELECT cacheKey FROM translation_cache ORDER BY lastAccessedAt DESC, cacheKey DESC LIMIT -1 OFFSET :limit)")
    suspend fun deleteExcess(limit: Int)

    @Transaction
    suspend fun prune(cutoff: Long, limit: Int) {
        deleteOlderThan(cutoff)
        deleteExcess(limit)
    }
}

@Dao
interface TranslationGlossaryDao {
    @Query("SELECT * FROM translation_glossary WHERE deletedAt IS NULL ORDER BY domain ASC, sourceTerm ASC")
    fun observeActive(): Flow<List<TranslationGlossaryEntity>>

    @Query("SELECT * FROM translation_glossary WHERE deletedAt IS NULL AND (domain = :domain OR domain = '*') ORDER BY CASE WHEN domain = :domain THEN 0 ELSE 1 END, sourceTerm ASC")
    fun observeForDomain(domain: String): Flow<List<TranslationGlossaryEntity>>

    @Query("SELECT * FROM translation_glossary WHERE deletedAt IS NULL AND (domain = :domain OR domain = '*') ORDER BY CASE WHEN domain = :domain THEN 0 ELSE 1 END, sourceTerm ASC")
    suspend fun getActiveForDomain(domain: String): List<TranslationGlossaryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TranslationGlossaryEntity)

    @Query("UPDATE translation_glossary SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(id: String, deletedAt: Long, updatedAt: Long)

    @Query("DELETE FROM translation_glossary")
    suspend fun clearAll()
}
