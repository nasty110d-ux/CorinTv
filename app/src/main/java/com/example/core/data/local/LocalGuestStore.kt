package com.example.core.data.local

import com.example.core.data.CorinUserStore
import com.example.core.model.CanonicalMedia
import com.example.core.model.MediaSourceDoc
import com.example.core.model.MediaType
import com.example.core.model.SourceType
import com.example.core.model.TrackingStatus
import com.example.core.model.UserProfileDoc
import com.example.core.model.WatchProgressDoc
import com.example.core.model.WatchlistItemDoc
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date

/**
 * Fully functional on-device Room store for Guest Mode.
 * Never touches Firebase Firestore or anonymous auth; persists all profiles,
 * watchlists, watch history, and connected sources cleanly on-device.
 */
class LocalGuestStore(
    private val dao: GuestVaultDao
) : CorinUserStore {

    private fun sanitizeId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "local_${System.currentTimeMillis()}" }
    }

    override fun observeProfiles(userId: String): Flow<List<UserProfileDoc>> =
        dao.observeProfiles().map { list ->
            list.map {
                UserProfileDoc(
                    id = it.id,
                    userId = userId,
                    name = it.name,
                    avatarKey = it.avatarKey,
                    kidsMode = it.kidsMode,
                    pinCode = it.pinCode,
                    preferredAudioLang = it.preferredAudioLang,
                    preferredSubLang = it.preferredSubLang,
                    autoDeleteHours = it.autoDeleteHours,
                    createdAt = Timestamp(Date(it.createdAtMs)),
                    updatedAt = Timestamp(Date(it.updatedAtMs))
                )
            }
        }

    override fun observeWatchlist(userId: String): Flow<List<WatchlistItemDoc>> =
        dao.observeWatchlist().map { list ->
            list.map {
                WatchlistItemDoc(
                    id = it.id,
                    userId = userId,
                    profileId = it.profileId,
                    mediaId = it.mediaId,
                    mediaType = it.mediaType,
                    title = it.title,
                    posterUrl = it.posterUrl,
                    backdropUrl = it.backdropUrl,
                    year = it.year,
                    rating = it.rating,
                    trackingStatus = it.trackingStatus,
                    favorite = it.favorite,
                    episodesWatched = it.episodesWatched,
                    totalEpisodes = it.totalEpisodes,
                    createdAt = Timestamp(Date(it.createdAtMs)),
                    updatedAt = Timestamp(Date(it.updatedAtMs))
                )
            }
        }

    override fun observeProgress(userId: String): Flow<List<WatchProgressDoc>> =
        dao.observeProgress().map { list ->
            list.map {
                WatchProgressDoc(
                    id = it.id,
                    userId = userId,
                    profileId = it.profileId,
                    mediaId = it.mediaId,
                    mediaType = it.mediaType,
                    title = it.title,
                    episodeTitle = it.episodeTitle,
                    posterUrl = it.posterUrl,
                    backdropUrl = it.backdropUrl,
                    seasonNumber = it.seasonNumber,
                    episodeNumber = it.episodeNumber,
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    streamUrl = it.streamUrl,
                    sourceLabel = it.sourceLabel,
                    completed = it.completed,
                    createdAt = Timestamp(Date(it.createdAtMs)),
                    updatedAt = Timestamp(Date(it.updatedAtMs))
                )
            }
        }

    override fun observeSources(userId: String): Flow<List<MediaSourceDoc>> =
        dao.observeSources().map { list ->
            list.map {
                MediaSourceDoc(
                    id = it.id,
                    userId = userId,
                    name = it.name,
                    sourceType = it.sourceType,
                    url = it.url,
                    description = it.description,
                    enabled = it.enabled,
                    priority = it.priority,
                    createdAt = Timestamp(Date(it.createdAtMs)),
                    updatedAt = Timestamp(Date(it.updatedAtMs))
                )
            }
        }

    override suspend fun ensureDefaultData(userId: String, seedDefaultCatalog: Boolean): Result<Unit> = runCatching {
        val now = System.currentTimeMillis()
        if (dao.getProfile("main_profile") == null) {
            dao.upsertProfile(
                LocalProfileEntity(
                    id = "main_profile",
                    name = "Guest",
                    avatarKey = "coral_cinema",
                    kidsMode = false,
                    pinCode = null,
                    preferredAudioLang = "hi",
                    preferredSubLang = "en",
                    autoDeleteHours = 48L,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            )
        }
        val starterMovieBoxUrl = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json#moviebox?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fmoviebox.js"
        val starterCastleUrl = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json#castle?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fcastle.js"
        val starterStreamPlayUrl = "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json#streamplay?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fvidsrc.js"
        val starterAniVortexUrl = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json#hianime?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fhianime.js"

        if (seedDefaultCatalog) {
            val defaultEntities = listOf(
                LocalSourceEntity(
                    id = "cinemeta_official",
                    name = "Cinemeta Catalog",
                    sourceType = SourceType.STREMIO_ADDON.name,
                    url = "https://v3-cinemeta.strem.io/manifest.json",
                    description = "Movies & series metadata catalog",
                    enabled = true,
                    priority = 10L,
                    createdAtMs = now,
                    updatedAtMs = now
                ),
                LocalSourceEntity(
                    id = "starter_nuvio_moviebox",
                    name = "MovieBox (Web)",
                    sourceType = SourceType.REPO_PREVIEW.name,
                    url = starterMovieBoxUrl,
                    description = "Nuvio • Real-time multi-audio movies, series, anime & Asian dramas",
                    enabled = true,
                    priority = 11L,
                    createdAtMs = now,
                    updatedAtMs = now
                ),
                LocalSourceEntity(
                    id = "starter_nuvio_castletv",
                    name = "Castle TV",
                    sourceType = SourceType.REPO_PREVIEW.name,
                    url = starterCastleUrl,
                    description = "Nuvio • Real-time HD movies, series & multi-audio streams",
                    enabled = true,
                    priority = 12L,
                    createdAtMs = now,
                    updatedAtMs = now
                ),
                LocalSourceEntity(
                    id = "starter_cs_streamplay",
                    name = "StreamPlay",
                    sourceType = SourceType.REPO_PREVIEW.name,
                    url = starterStreamPlayUrl,
                    description = "CloudStream • Multi-server 4K/1080p movies, series & anime",
                    enabled = true,
                    priority = 14L,
                    createdAtMs = now,
                    updatedAtMs = now
                ),
                LocalSourceEntity(
                    id = "starter_nuvio_anivortex",
                    name = "AniVortex",
                    sourceType = SourceType.REPO_PREVIEW.name,
                    url = starterAniVortexUrl,
                    description = "Nuvio • Fast sub & dub anime streaming & downloads",
                    enabled = true,
                    priority = 16L,
                    createdAtMs = now,
                    updatedAtMs = now
                ),
                LocalSourceEntity(
                    id = "nuvioplugin_repo",
                    name = "NuvioPlugin (nuvioplugin.com)",
                    sourceType = SourceType.REPO_PREVIEW.name,
                    url = "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json",
                    description = "Nuvio Repository • Browse & install Nuvio JS providers",
                    enabled = true,
                    priority = 95L,
                    createdAtMs = now,
                    updatedAtMs = now
                ),
                LocalSourceEntity(
                    id = "cloudstream_phisher_repo",
                    name = "CloudStreamRepo (cloudstreamrepo.com)",
                    sourceType = SourceType.REPO_PREVIEW.name,
                    url = "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json",
                    description = "CloudStream Repository • Browse & install CloudStream sub-providers",
                    enabled = true,
                    priority = 96L,
                    createdAtMs = now,
                    updatedAtMs = now
                )
            )
            defaultEntities.forEach { entity ->
                val existing = dao.getSource(entity.id)
                if (existing == null) {
                    dao.upsertSource(entity)
                }
            }
        }
    }

    override suspend fun createProfile(
        name: String,
        avatarKey: String,
        kidsMode: Boolean,
        pinCode: String?,
        autoDeleteHours: Long
    ): Result<String> = runCatching {
        val cleanName = name.trim().take(30)
        require(cleanName.isNotEmpty()) { "Profile name is required" }
        val id = sanitizeId("profile_${cleanName.lowercase()}_${System.currentTimeMillis() % 10000}")
        val now = System.currentTimeMillis()
        val hashedPin = com.example.core.security.ProfilePinHasher.hashPin(pinCode)
        dao.upsertProfile(
            LocalProfileEntity(
                id = id,
                name = cleanName,
                avatarKey = avatarKey.take(40).ifBlank { "coral_cinema" },
                kidsMode = kidsMode,
                pinCode = hashedPin,
                preferredAudioLang = "hi",
                preferredSubLang = "en",
                autoDeleteHours = autoDeleteHours.coerceIn(0L, 720L),
                createdAtMs = now,
                updatedAtMs = now
            )
        )
        id
    }

    override suspend fun updateProfileAutoDelete(profileId: String, autoDeleteHours: Long): Result<Unit> = runCatching {
        dao.updateProfileAutoDelete(sanitizeId(profileId), autoDeleteHours.coerceIn(0L, 720L), System.currentTimeMillis())
    }

    override suspend fun deleteProfile(profileId: String): Result<Unit> = runCatching {
        dao.deleteProfile(sanitizeId(profileId))
    }

    override suspend fun upsertWatchlistItem(
        profileId: String,
        media: CanonicalMedia,
        status: TrackingStatus,
        favorite: Boolean,
        episodesWatched: Int
    ): Result<Unit> = runCatching {
        val docId = sanitizeId("${profileId}_${media.id}")
        val now = System.currentTimeMillis()
        val existing = dao.getWatchlistItem(docId)
        dao.upsertWatchlistItem(
            LocalWatchlistEntity(
                id = docId,
                profileId = profileId.ifBlank { "main_profile" },
                mediaId = media.id,
                mediaType = media.type.name,
                title = media.title.take(200).ifBlank { "Untitled" },
                posterUrl = media.posterUrl.take(1000),
                backdropUrl = media.backdropUrl.take(1000),
                year = media.year.take(16),
                rating = media.rating.coerceIn(0.0, 10.0),
                trackingStatus = status.name,
                favorite = favorite,
                episodesWatched = episodesWatched.coerceIn(0, 10000).toLong(),
                totalEpisodes = media.totalEpisodes.coerceIn(0, 10000).toLong(),
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now
            )
        )
    }

    override suspend fun removeWatchlistItem(itemId: String): Result<Unit> = runCatching {
        dao.deleteWatchlistItem(itemId)
    }

    override suspend fun saveWatchProgress(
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
    ): Result<Unit> = runCatching {
        val docId = sanitizeId("${profileId}_${mediaId}")
        val now = System.currentTimeMillis()
        val existing = dao.getProgress(docId)
        val safePos = positionMs.coerceIn(0L, 86400000L)
        val safeDur = durationMs.coerceIn(0L, 86400000L)
        val completed = safeDur > 0L && (safePos.toDouble() / safeDur.toDouble()) >= 0.88
        dao.upsertProgress(
            LocalProgressEntity(
                id = docId,
                profileId = profileId.ifBlank { "main_profile" },
                mediaId = mediaId,
                mediaType = mediaType.name,
                title = title.take(200).ifBlank { "Untitled" },
                episodeTitle = episodeTitle.take(200),
                posterUrl = posterUrl.take(1000),
                backdropUrl = backdropUrl.take(1000),
                seasonNumber = seasonNumber.coerceIn(0, 500).toLong(),
                episodeNumber = episodeNumber.coerceIn(0, 10000).toLong(),
                positionMs = safePos,
                durationMs = safeDur,
                streamUrl = streamUrl.take(2000),
                sourceLabel = sourceLabel.take(120),
                completed = completed,
                createdAtMs = existing?.createdAtMs ?: now,
                updatedAtMs = now
            )
        )
    }

    override suspend fun removeProgress(progressId: String): Result<Unit> = runCatching {
        dao.deleteProgress(progressId)
    }

    override suspend fun addSource(
        name: String,
        sourceType: SourceType,
        url: String,
        description: String,
        priority: Int
    ): Result<Unit> = runCatching {
        val cleanName = name.trim().take(120)
        val cleanUrl = url.trim().take(1000)
        require(cleanName.isNotEmpty() && cleanUrl.isNotEmpty()) { "Source name and URL are required" }
        val docId = sanitizeId("src_${cleanName.lowercase()}_${System.currentTimeMillis() % 100000}")
        val now = System.currentTimeMillis()
        dao.upsertSource(
            LocalSourceEntity(
                id = docId,
                name = cleanName,
                sourceType = sourceType.name,
                url = cleanUrl,
                description = description.trim().take(300),
                enabled = true,
                priority = priority.coerceIn(0, 100).toLong(),
                createdAtMs = now,
                updatedAtMs = now
            )
        )
    }

    override suspend fun toggleSourceEnabled(sourceId: String, enabled: Boolean): Result<Unit> = runCatching {
        dao.toggleSource(sourceId, enabled, System.currentTimeMillis())
    }

    override suspend fun removeSource(sourceId: String): Result<Unit> = runCatching {
        dao.deleteSource(sourceId)
    }
}
