package com.example.core.data.local

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "offline_downloads")
data class OfflineDownloadEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val mediaId: String,
    val mediaType: String,
    val title: String,
    val episodeTitle: String,
    val posterUrl: String,
    val streamUrl: String,
    val localFilePath: String,
    val status: String, // "QUEUED", "DOWNLOADING", "COMPLETED", "FAILED"
    val progressPercent: Int,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val autoDeleteAtMs: Long, // 0L means never auto-delete
    val headersJson: String = "",
    @ColumnInfo(defaultValue = "") val errorMessage: String = "",
    @ColumnInfo(defaultValue = "0") val totalBytes: Long = 0L
)

@Entity(tableName = "guest_profiles")
data class LocalProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val avatarKey: String,
    val kidsMode: Boolean,
    val pinCode: String?,
    val preferredAudioLang: String,
    val preferredSubLang: String,
    val autoDeleteHours: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "guest_watchlist")
data class LocalWatchlistEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val mediaId: String,
    val mediaType: String,
    val title: String,
    val posterUrl: String,
    val backdropUrl: String,
    val year: String,
    val rating: Double,
    val trackingStatus: String,
    val favorite: Boolean,
    val episodesWatched: Long,
    val totalEpisodes: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "guest_progress")
data class LocalProgressEntity(
    @PrimaryKey val id: String,
    val profileId: String,
    val mediaId: String,
    val mediaType: String,
    val title: String,
    val episodeTitle: String,
    val posterUrl: String,
    val backdropUrl: String,
    val seasonNumber: Long,
    val episodeNumber: Long,
    val positionMs: Long,
    val durationMs: Long,
    val streamUrl: String,
    val sourceLabel: String,
    val completed: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "guest_sources")
data class LocalSourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sourceType: String,
    val url: String,
    val description: String,
    val enabled: Boolean,
    val priority: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

@Dao
interface OfflineDownloadDao {
    @Query("SELECT * FROM offline_downloads ORDER BY createdAtMs DESC")
    fun observeAll(): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads WHERE profileId = :profileId ORDER BY createdAtMs DESC")
    fun observeForProfile(profileId: String): Flow<List<OfflineDownloadEntity>>

    @Query("SELECT * FROM offline_downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): OfflineDownloadEntity?

    @Query("SELECT * FROM offline_downloads WHERE status IN ('QUEUED', 'DOWNLOADING')")
    suspend fun getActiveDownloads(): List<OfflineDownloadEntity>

    @Query("SELECT * FROM offline_downloads WHERE autoDeleteAtMs > 0 AND autoDeleteAtMs <= :nowMs")
    suspend fun getExpired(nowMs: Long): List<OfflineDownloadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: OfflineDownloadEntity)

    @Query("UPDATE offline_downloads SET status = :status, progressPercent = :progress, sizeBytes = :sizeBytes, localFilePath = :localPath WHERE id = :id")
    suspend fun updateProgress(
        id: String,
        status: String,
        progress: Int,
        sizeBytes: Long,
        localPath: String
    )

    @Query("UPDATE offline_downloads SET status = :status, progressPercent = :progress, sizeBytes = :sizeBytes, totalBytes = :totalBytes, localFilePath = :localPath, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateProgressFull(
        id: String,
        status: String,
        progress: Int,
        sizeBytes: Long,
        totalBytes: Long,
        localPath: String,
        errorMessage: String
    )

    @Query("UPDATE offline_downloads SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateStatusAndError(
        id: String,
        status: String,
        errorMessage: String
    )

    @Query("DELETE FROM offline_downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM offline_downloads")
    suspend fun deleteAll()
}

@Dao
interface GuestVaultDao {
    @Query("SELECT * FROM guest_profiles ORDER BY createdAtMs ASC")
    fun observeProfiles(): Flow<List<LocalProfileEntity>>

    @Query("SELECT * FROM guest_profiles WHERE id = :id LIMIT 1")
    suspend fun getProfile(id: String): LocalProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(entity: LocalProfileEntity)

    @Query("UPDATE guest_profiles SET autoDeleteHours = :hours, updatedAtMs = :nowMs WHERE id = :id")
    suspend fun updateProfileAutoDelete(id: String, hours: Long, nowMs: Long)

    @Query("DELETE FROM guest_profiles WHERE id = :id")
    suspend fun deleteProfile(id: String)

    @Query("SELECT * FROM guest_watchlist ORDER BY updatedAtMs DESC")
    fun observeWatchlist(): Flow<List<LocalWatchlistEntity>>

    @Query("SELECT * FROM guest_watchlist WHERE id = :id LIMIT 1")
    suspend fun getWatchlistItem(id: String): LocalWatchlistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchlistItem(entity: LocalWatchlistEntity)

    @Query("DELETE FROM guest_watchlist WHERE id = :id")
    suspend fun deleteWatchlistItem(id: String)

    @Query("SELECT * FROM guest_progress ORDER BY updatedAtMs DESC")
    fun observeProgress(): Flow<List<LocalProgressEntity>>

    @Query("SELECT * FROM guest_progress WHERE id = :id LIMIT 1")
    suspend fun getProgress(id: String): LocalProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(entity: LocalProgressEntity)

    @Query("DELETE FROM guest_progress WHERE id = :id")
    suspend fun deleteProgress(id: String)

    @Query("SELECT * FROM guest_sources ORDER BY priority ASC, createdAtMs ASC")
    fun observeSources(): Flow<List<LocalSourceEntity>>

    @Query("SELECT * FROM guest_sources WHERE id = :id LIMIT 1")
    suspend fun getSource(id: String): LocalSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSource(entity: LocalSourceEntity)

    @Query("UPDATE guest_sources SET enabled = :enabled, updatedAtMs = :nowMs WHERE id = :id")
    suspend fun toggleSource(id: String, enabled: Boolean, nowMs: Long)

    @Query("DELETE FROM guest_sources WHERE id = :id")
    suspend fun deleteSource(id: String)
}

@Database(
    entities = [
        OfflineDownloadEntity::class,
        LocalProfileEntity::class,
        LocalWatchlistEntity::class,
        LocalProgressEntity::class,
        LocalSourceEntity::class
    ],
    version = 4,
    exportSchema = true
)
abstract class CorinDatabase : RoomDatabase() {
    abstract fun offlineDownloadDao(): OfflineDownloadDao
    abstract fun guestVaultDao(): GuestVaultDao

    companion object {
        @Volatile
        private var INSTANCE: CorinDatabase? = null

        private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
            db.query("PRAGMA table_info($table)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0 && cursor.getString(nameIdx).equals(column, ignoreCase = true)) {
                        return true
                    }
                }
            }
            return false
        }

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_profiles` (
                        `id` TEXT NOT NULL, `name` TEXT NOT NULL, `avatarKey` TEXT NOT NULL,
                        `kidsMode` INTEGER NOT NULL, `pinCode` TEXT, `preferredAudioLang` TEXT NOT NULL,
                        `preferredSubLang` TEXT NOT NULL, `autoDeleteHours` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_watchlist` (
                        `id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `mediaId` TEXT NOT NULL,
                        `mediaType` TEXT NOT NULL, `title` TEXT NOT NULL, `posterUrl` TEXT NOT NULL,
                        `backdropUrl` TEXT NOT NULL, `year` TEXT NOT NULL, `rating` REAL NOT NULL,
                        `trackingStatus` TEXT NOT NULL, `favorite` INTEGER NOT NULL,
                        `episodesWatched` INTEGER NOT NULL, `totalEpisodes` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_progress` (
                        `id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `mediaId` TEXT NOT NULL,
                        `mediaType` TEXT NOT NULL, `title` TEXT NOT NULL, `episodeTitle` TEXT NOT NULL,
                        `posterUrl` TEXT NOT NULL, `backdropUrl` TEXT NOT NULL, `seasonNumber` INTEGER NOT NULL,
                        `episodeNumber` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL, `streamUrl` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL,
                        `completed` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `guest_sources` (
                        `id` TEXT NOT NULL, `name` TEXT NOT NULL, `sourceType` TEXT NOT NULL,
                        `url` TEXT NOT NULL, `description` TEXT NOT NULL, `enabled` INTEGER NOT NULL,
                        `priority` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                if (!hasColumn(db, "offline_downloads", "headersJson")) {
                    db.execSQL(
                        "ALTER TABLE `offline_downloads` ADD COLUMN `headersJson` TEXT NOT NULL DEFAULT ''"
                    )
                }
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                if (!hasColumn(db, "offline_downloads", "errorMessage")) {
                    db.execSQL(
                        "ALTER TABLE `offline_downloads` ADD COLUMN `errorMessage` TEXT NOT NULL DEFAULT ''"
                    )
                }
                if (!hasColumn(db, "offline_downloads", "totalBytes")) {
                    db.execSQL(
                        "ALTER TABLE `offline_downloads` ADD COLUMN `totalBytes` INTEGER NOT NULL DEFAULT 0"
                    )
                }
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4
        )

        fun getInstance(context: Context): CorinDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CorinDatabase::class.java,
                    "corintv_local.db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

