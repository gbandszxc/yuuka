package com.github.gbandszxc.yuuka.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SettingEntity::class,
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
    ],
    version = 2,
    exportSchema = true,
)
abstract class YuukaDatabase : RoomDatabase() {
    abstract fun settingDao(): SettingDao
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

    companion object {
        @Volatile
        private var INSTANCE: YuukaDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE quick_dials ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE quick_dials ADD COLUMN deletedAt INTEGER")
                db.execSQL("ALTER TABLE webdav_config ADD COLUMN syncHome INTEGER NOT NULL DEFAULT 1")
            }
        }

        fun getInstance(context: Context): YuukaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    YuukaDatabase::class.java,
                    "yuuka.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration(false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
