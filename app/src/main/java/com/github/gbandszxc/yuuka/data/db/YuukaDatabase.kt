package com.github.gbandszxc.yuuka.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.concurrent.ConcurrentHashMap

@Database(
    entities = [
        SettingEntity::class,
        SessionTabEntity::class,
        BookmarkEntity::class,
        HistoryEntity::class,
        QuickDialEntity::class,
        UserscriptEntity::class,
        UserscriptValueEntity::class,
        UserscriptResourceEntity::class,
        DownloadEntity::class,
        PluginStateEntity::class,
        WebDavConfigEntity::class,
        UserProfileEntity::class,
        TranslationCacheEntity::class,
        TranslationGlossaryEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class YuukaDatabase : RoomDatabase() {
    abstract fun settingDao(): SettingDao
    abstract fun sessionTabDao(): SessionTabDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao
    abstract fun quickDialDao(): QuickDialDao
    abstract fun userscriptDao(): UserscriptDao
    abstract fun userscriptValueDao(): UserscriptValueDao
    abstract fun userscriptResourceDao(): UserscriptResourceDao
    abstract fun downloadDao(): DownloadDao
    abstract fun pluginStateDao(): PluginStateDao
    abstract fun webDavConfigDao(): WebDavConfigDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun translationCacheDao(): TranslationCacheDao
    abstract fun translationGlossaryDao(): TranslationGlossaryDao

    companion object {
        private val instances = ConcurrentHashMap<String, YuukaDatabase>()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE quick_dials ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE quick_dials ADD COLUMN deletedAt INTEGER")
                db.execSQL("ALTER TABLE webdav_config ADD COLUMN syncHome INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE webdav_config ADD COLUMN syncHistory INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE quick_dials ADD COLUMN favicon TEXT")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE session_tabs (
                        id TEXT NOT NULL PRIMARY KEY, position INTEGER NOT NULL, groupName TEXT NOT NULL,
                        url TEXT NOT NULL, title TEXT NOT NULL, desktop INTEGER NOT NULL,
                        openerId TEXT, selected INTEGER NOT NULL
                    )""",
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE session_tabs ADD COLUMN homeEntryUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE session_tabs ADD COLUMN homeEntryTitle TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE session_tabs ADD COLUMN homeEntryCanGoBack INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE session_tabs ADD COLUMN homeEntryCanGoForward INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE session_tabs ADD COLUMN homeBackTarget INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE session_tabs ADD COLUMN homeForwardTarget INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE session_tabs_new (
                        id TEXT NOT NULL PRIMARY KEY, position INTEGER NOT NULL, groupName TEXT NOT NULL,
                        url TEXT NOT NULL, title TEXT NOT NULL, desktop INTEGER NOT NULL,
                        openerId TEXT, selected INTEGER NOT NULL,
                        historyJson TEXT NOT NULL, historyIndex INTEGER NOT NULL
                    )""",
                )
                db.execSQL(
                    """INSERT INTO session_tabs_new (
                        id, position, groupName, url, title, desktop, openerId, selected, historyJson, historyIndex
                    ) SELECT id, position, groupName, url, title, desktop, openerId, selected, '', 0 FROM session_tabs""",
                )
                db.execSQL("DROP TABLE session_tabs")
                db.execSQL("ALTER TABLE session_tabs_new RENAME TO session_tabs")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN encryptedResumeData TEXT")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE webdav_config ADD COLUMN syncAiVault INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS translation_cache (cacheKey TEXT NOT NULL, sourceLang TEXT NOT NULL, targetLang TEXT NOT NULL, translatedText TEXT NOT NULL, updatedAt INTEGER NOT NULL, lastAccessedAt INTEGER NOT NULL, PRIMARY KEY(cacheKey))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_translation_cache_lastAccessedAt ON translation_cache (lastAccessedAt)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS translation_glossary (id TEXT NOT NULL, domain TEXT NOT NULL, sourceTerm TEXT NOT NULL, targetTerm TEXT NOT NULL, caseSensitive INTEGER NOT NULL, updatedAt INTEGER NOT NULL, deletedAt INTEGER, PRIMARY KEY(id))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_translation_glossary_domain_deletedAt ON translation_glossary (domain, deletedAt)",
                )
                db.execSQL("ALTER TABLE webdav_config ADD COLUMN syncProfileVault INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun forAccount(context: Context, accountId: String): YuukaDatabase {
            require(AccountIds.isValid(accountId)) { "Invalid accountId: $accountId" }
            instances[accountId]?.let { return it }
            return synchronized(this) {
                instances.getOrPut(accountId) {
                    Room.databaseBuilder(
                        context.applicationContext,
                        YuukaDatabase::class.java,
                        databaseFileName(accountId),
                    )
                        .addMigrations(
                            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                            MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                            MIGRATION_9_10,
                        )
                        .fallbackToDestructiveMigration(false)
                        .build()
                }
            }
        }

        fun closeAndDeleteAccount(context: Context, accountId: String) {
            if (accountId == AccountIds.DEFAULT || !AccountIds.isValid(accountId)) return
            synchronized(this) {
                instances.remove(accountId)?.close()
                context.applicationContext.deleteDatabase(databaseFileName(accountId))
            }
        }

        private fun databaseFileName(accountId: String): String =
            if (accountId == AccountIds.DEFAULT) "yuuka.db" else "yuuka_acc_$accountId.db"
    }
}
