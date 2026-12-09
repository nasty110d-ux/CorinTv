package com.example.core.model

enum class MediaType(val label: String) {
    MOVIE("Movie"),
    SERIES("Series"),
    ANIME("Anime"),
    DRAMA("Drama"),
    LIVETV("Live TV"),
    LOCAL("Local");

    companion object {
        fun fromRaw(raw: String?): MediaType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MOVIE
    }
}

enum class TrackingStatus(val label: String) {
    PLANNING("Plan to Watch"),
    WATCHING("Watching"),
    COMPLETED("Completed"),
    ON_HOLD("On Hold"),
    DROPPED("Dropped");

    companion object {
        fun fromRaw(raw: String?): TrackingStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PLANNING
    }
}

enum class SourceType(val label: String) {
    STREMIO_ADDON("Stremio Add-on"),
    IPTV_M3U("IPTV M3U Playlist"),
    XTREAM_CODES("Xtream Codes IPTV"),
    JELLYFIN("Jellyfin / Emby"),
    PLEX("Plex Server"),
    WEBDAV("WebDAV / NAS"),
    RADIO_RSS("Radio & Podcasts"),
    DIRECT_STREAM("Direct Stream URL"),
    REPO_PREVIEW("Extension Repo");

    companion object {
        fun fromRaw(raw: String?): SourceType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STREMIO_ADDON
    }
}

data class CastMember(
    val name: String,
    val photoUrl: String = "",
    val role: String = ""
)

data class CanonicalMedia(
    val id: String,
    val type: MediaType,
    val title: String,
    val subtitle: String = "",
    val overview: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val rating: Double = 0.0,
    val genres: List<String> = emptyList(),
    val runtime: String = "",
    val imdbId: String? = null,
    val tmdbId: String? = null,
    val anilistId: Int? = null,
    val malId: Int? = null,
    val totalEpisodes: Int = 0,
    val status: String = "",
    val sourceOrigin: String = "CorinTv",
    val episodes: List<EpisodeItem> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val directStreamUrl: String? = null,
    val directSubtitleUrl: String? = null,
    val studioOrCountry: String = "",
    val availableSources: List<String> = emptyList()
)

data class EpisodeItem(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val overview: String = "",
    val thumbnailUrl: String = "",
    val released: String = "",
    val streamUrl: String? = null
)

enum class StreamHealthStatus(val label: String) {
    VERIFIED_PLAYABLE("Verified"),
    REACHABLE("Reachable"),
    UNVERIFIED("Unchecked"),
    FAILED("Unavailable")
}

data class StreamCandidate(
    val id: String,
    val title: String,
    val streamUrl: String,
    val sourceName: String,
    val quality: String = "Unknown",
    val language: String = "Unknown",
    val subtitleUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val latencyMs: Long = 0L,
    val isHealthy: Boolean = false,
    val isLive: Boolean = false,
    val healthStatus: StreamHealthStatus = StreamHealthStatus.UNVERIFIED,
    val verifiedHeight: Int = 0
)

data class SourceStreamDiagnostic(
    val sourceName: String,
    val engineLabel: String,
    val streamCount: Int,
    val statusNote: String,
    val isBrowseOnly: Boolean = false,
    val isAutoPaused: Boolean = false
)

data class StreamResolutionResult(
    val candidates: List<StreamCandidate> = emptyList(),
    val diagnostics: List<SourceStreamDiagnostic> = emptyList()
)

data class SearchSourceGroup(
    val sourceId: String,
    val sourceName: String,
    val engineLabel: String,
    val isStreamReady: Boolean = true,
    val isCatalogOnly: Boolean = false,
    val errorMessage: String? = null,
    val items: List<CanonicalMedia> = emptyList()
)

data class GroupedSearchBundle(
    val query: String = "",
    val searchedSourceCount: Int = 0,
    val matchedSourceCount: Int = 0,
    val groups: List<SearchSourceGroup> = emptyList(),
    val browseOnlyRepoNames: List<String> = emptyList(),
    val isSearchingMore: Boolean = false
)

data class ExternalSubtitleTrack(
    val id: String,
    val url: String,
    val language: String,
    val label: String,
    val sourceName: String
)

data class IptvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String = "",
    val groupTitle: String = "General",
    val tvgId: String = "",
    val currentProgram: String = "Live Broadcast",
    val playlistName: String = "CorinTv Live"
)

data class AiringItem(
    val media: CanonicalMedia,
    val nextEpisode: Int,
    val airingAtEpochSec: Long,
    val timeUntilSeconds: Long
)

data class SkipInterval(
    val type: String, // "op" or "ed"
    val startMs: Long,
    val endMs: Long
)

data class PlayerLaunchRequest(
    val mediaId: String,
    val mediaType: MediaType,
    val title: String,
    val episodeTitle: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val seasonNumber: Int = 1,
    val episodeNumber: Int = 1,
    val startPositionMs: Long = 0L,
    val malId: Int? = null,
    val candidates: List<StreamCandidate> = emptyList(),
    val externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    val episodes: List<EpisodeItem> = emptyList(),
    val isLive: Boolean = false,
    val isAudioOnly: Boolean = false,
    val resolutionOrder: String = "HIGH_TO_LOW",
    val preferredAudioLanguage: String = "original"
)
