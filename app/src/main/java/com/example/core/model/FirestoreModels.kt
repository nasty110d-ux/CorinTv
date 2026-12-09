package com.example.core.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class UserProfileDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "Main",
    val avatarKey: String = "coral_cinema",
    val kidsMode: Boolean = false,
    val pinCode: String? = null,
    val preferredAudioLang: String = "original",
    val preferredSubLang: String = "en",
    val autoDeleteHours: Long = 48L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WatchlistItemDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val profileId: String = "",
    val mediaId: String = "",
    val mediaType: String = MediaType.MOVIE.name,
    val title: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val rating: Double = 0.0,
    val trackingStatus: String = TrackingStatus.PLANNING.name,
    val favorite: Boolean = false,
    val episodesWatched: Long = 0L,
    val totalEpisodes: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WatchProgressDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val profileId: String = "",
    val mediaId: String = "",
    val mediaType: String = MediaType.MOVIE.name,
    val title: String = "",
    val episodeTitle: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val seasonNumber: Long = 1L,
    val episodeNumber: Long = 1L,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val streamUrl: String = "",
    val sourceLabel: String = "",
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

@Keep
@IgnoreExtraProperties
data class MediaSourceDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val sourceType: String = SourceType.STREMIO_ADDON.name,
    val url: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val priority: Long = 10L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
