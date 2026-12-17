package com.github.gbandszxc.yuuka.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

object AccountIds {
    const val DEFAULT = "default"
    private val SAFE_PATTERN = Regex("^[a-z0-9_]{1,40}$")

    fun isValid(id: String): Boolean = id == DEFAULT || SAFE_PATTERN.matches(id)
}

@Entity(
    tableName = "accounts",
    indices = [Index(value = ["deletedAt"])],
)
data class AccountEntity(
    @PrimaryKey val id: String,
    val nickname: String,
    val bio: String,
    val avatarFileName: String?,
    val position: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

@Entity(tableName = "registry_meta")
data class RegistryMetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL ORDER BY position ASC, createdAt ASC, id ASC")
    fun observeActive(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts WHERE deletedAt IS NULL ORDER BY position ASC, createdAt ASC, id ASC")
    suspend fun getActive(): List<AccountEntity>

    @Query("SELECT * FROM accounts ORDER BY position ASC, createdAt ASC, id ASC")
    suspend fun getAll(): List<AccountEntity>

    @Query("SELECT * FROM accounts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AccountEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AccountEntity>)

    @Query("UPDATE accounts SET deletedAt = :deletedAt, updatedAt = :updatedAt WHERE id = :id")
    suspend fun markDeleted(id: String, deletedAt: Long, updatedAt: Long)

    @Transaction
    suspend fun replaceAll(entities: List<AccountEntity>) {
        if (entities.isNotEmpty()) {
            upsertAll(entities)
        }
    }
}

@Dao
interface RegistryMetaDao {
    @Query("SELECT value FROM registry_meta WHERE `key` = :key LIMIT 1")
    fun observeValue(key: String): Flow<String?>

    @Query("SELECT value FROM registry_meta WHERE `key` = :key LIMIT 1")
    suspend fun getValue(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RegistryMetaEntity)
}

@Database(
    entities = [
        AccountEntity::class,
        RegistryMetaEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AccountRegistryDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun metaDao(): RegistryMetaDao

    companion object {
        @Volatile
        private var INSTANCE: AccountRegistryDatabase? = null

        fun getInstance(context: Context): AccountRegistryDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AccountRegistryDatabase::class.java,
                    "yuuka_registry.db",
                )
                    .fallbackToDestructiveMigration(false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
