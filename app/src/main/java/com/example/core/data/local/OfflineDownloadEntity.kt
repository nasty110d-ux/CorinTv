package com.example.core.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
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
    val headersJson: String = ""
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
    version = 3,
    exportSchema = false
)
abstract class CorinDatabase : RoomDatabase() {
    abstract fun offlineDownloadDao(): OfflineDownloadDao
    abstract fun guestVaultDao(): GuestVaultDao

    companion object {
        @Volatile
        private var INSTANCE: CorinDatabase? = null

        fun getInstance(context: Context): CorinDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CorinDatabase::class.java,
                    "corintv_local.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
