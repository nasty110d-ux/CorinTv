package com.example.core.data

import com.example.core.model.CanonicalMedia
import com.example.core.model.MediaSourceDoc
import com.example.core.model.MediaType
import com.example.core.model.SourceType
import com.example.core.model.TrackingStatus
import com.example.core.model.UserProfileDoc
import com.example.core.model.WatchProgressDoc
import com.example.core.model.WatchlistItemDoc
import kotlinx.coroutines.flow.Flow

/**
 * Unified user workspace repository contract implemented by:
 * - [com.example.core.data.firebase.CorinCloudRepository] (Firebase Firestore for Google Sign-In)
 * - [com.example.core.data.local.LocalGuestStore] (Room on-device persistence for Guest Mode)
 */
interface CorinUserStore {
    fun observeProfiles(userId: String): Flow<List<UserProfileDoc>>
    fun observeWatchlist(userId: String): Flow<List<WatchlistItemDoc>>
    fun observeProgress(userId: String): Flow<List<WatchProgressDoc>>
    fun observeSources(userId: String): Flow<List<MediaSourceDoc>>

    suspend fun ensureDefaultData(userId: String, seedDefaultCatalog: Boolean = true): Result<Unit>

    suspend fun createProfile(
        name: String,
        avatarKey: String,
        kidsMode: Boolean,
        pinCode: String?,
        autoDeleteHours: Long
    ): Result<String>

    suspend fun updateProfileAutoDelete(profileId: String, autoDeleteHours: Long): Result<Unit>
    suspend fun deleteProfile(profileId: String): Result<Unit>

    suspend fun upsertWatchlistItem(
        profileId: String,
        media: CanonicalMedia,
        status: TrackingStatus,
        favorite: Boolean = false,
        episodesWatched: Int = 0
    ): Result<Unit>

    suspend fun removeWatchlistItem(itemId: String): Result<Unit>

    suspend fun saveWatchProgress(
        profileId: String,
        mediaId: String,
        mediaType: MediaType,
        title: String,
        episodeTitle: String,
        posterUrl: String,
        backdropUrl: String,
        seasonNumber: Int,
        episodeNumber: Int,
        positionMs: Long,
        durationMs: Long,
        streamUrl: String,
        sourceLabel: String
    ): Result<Unit>

    suspend fun removeProgress(progressId: String): Result<Unit>

    suspend fun addSource(
        name: String,
        sourceType: SourceType,
        url: String,
        description: String,
        priority: Int = 20
    ): Result<Unit>

    suspend fun toggleSourceEnabled(sourceId: String, enabled: Boolean): Result<Unit>
    suspend fun removeSource(sourceId: String): Result<Unit>
}
