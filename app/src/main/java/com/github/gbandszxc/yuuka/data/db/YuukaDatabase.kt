package com.github.gbandszxc.yuuka.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    version = 1,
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

        fun getInstance(context: Context): YuukaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    YuukaDatabase::class.java,
                    "yuuka.db",
                )
                    .fallbackToDestructiveMigration(false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
