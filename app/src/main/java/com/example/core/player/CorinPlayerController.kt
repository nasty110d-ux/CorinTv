package com.example.core.player

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.example.core.model.ExternalSubtitleTrack
import com.example.core.model.SkipInterval
import com.example.core.model.StreamCandidate
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ResolutionOrder
import com.example.core.sources.SmartStreamRanker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class TrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val language: String,
    val selected: Boolean
)

data class VideoTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val label: String,
    val detail: String,
    val selected: Boolean
)

enum class AspectMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    ZOOM("Zoom")
}

data class PlayerUiSnapshot(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val hasRenderedFirstFrame: Boolean = false,
    val isPlaybackVerified: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedPercent: Int = 0,
    val playbackSpeed: Float = 1.0f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val rotationDegrees: Int = 0,
    val activeCandidateIndex: Int = 0,
    val activeResolutionLabel: String = "Unknown",
    val activeAudioLabel: String = "Unknown",
    val isAutoVideoQuality: Boolean = true,
    val failoverNotice: String? = null,
    val errorMessage: String? = null,
    val videoTracks: List<VideoTrackOption> = emptyList(),
    val audioTracks: List<TrackOption> = emptyList(),
    val subtitleTracks: List<TrackOption> = emptyList(),
    val activeSkipInterval: SkipInterval? = null,
    val playbackEnded: Boolean = false
)

@OptIn(UnstableApi::class)
class CorinPlayerController(
    context: Context,
    initialCandidates: List<StreamCandidate>,
    private val startPositionMs: Long = 0L,
    private val skipIntervals: List<SkipInterval> = emptyList(),
    private val externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    initialResolutionOrder: String = "HIGH_TO_LOW",
    initialPreferredAudioLanguage: String = "original",
    private val onPlaybackVerified: ((StreamCandidate, Int) -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private var candidates: List<StreamCandidate> = initialCandidates

    @Volatile
    private var activeHeaders: Map<String, String> = emptyMap()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addInterceptor { chain ->
            val original = chain.request()
            val headersSnapshot = activeHeaders
            if (headersSnapshot.isEmpty()) {
                chain.proceed(original)
            } else {
                val builder = original.newBuilder()
                headersSnapshot.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) {
                        if (k.equals("User-Agent", ignoreCase = true)) {
                            builder.removeHeader("User-Agent")
                        }
                        builder.header(k, v)
                    }
                }
                chain.proceed(builder.build())
            }
        }
        .build()

    private val _state = MutableStateFlow(
        PlayerUiSnapshot(
            activeResolutionLabel = initialCandidates.firstOrNull()
                ?.let { SmartStreamRanker.normalizeQualityBadge(it) }
                ?: "Unknown"
        )
    )
    val state: StateFlow<PlayerUiSnapshot> = _state.asStateFlow()

    val exoPlayer: ExoPlayer

    private var currentCandidateIndex = 0
    private var retryAttemptForCurrent = 0

    init {
        val okHttpFactory = OkHttpDataSource.Factory(httpClient)
            .setUserAgent("CorinTv/1.0 (Android Media3)")
        val dataSourceFactory = DefaultDataSource.Factory(appContext, okHttpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                10_000,
                30_000,
                750,
                1_500
            )
            .build()

        exoPlayer = ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()

        // Apply unrestricted adaptive quality order (up to 4K / 8K) + Preferred Audio ISO language
        applyQualityAndAudioPreferences(initialResolutionOrder, initialPreferredAudioLanguage)

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.value = _state.value.copy(isPlaying = isPlaying)
            }

            override fun onRenderedFirstFrame() {
                _state.value = _state.value.copy(
                    hasRenderedFirstFrame = true,
                    isPlaybackVerified = true
                )
                candidates.getOrNull(currentCandidateIndex)?.let { active ->
                    onPlaybackVerified?.invoke(active, exoPlayer.videoSize.height.coerceAtLeast(0))
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    val label = formatHeightBadge(videoSize.height)
                    _state.value = _state.value.copy(activeResolutionLabel = label)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // Only mark audio-only playback verified on STATE_READY; video streams wait for onRenderedFirstFrame().
                val tracks = exoPlayer.currentTracks
                val hasVideoTrack = tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO }
                val hasAudioTrack = tracks.groups.any { it.type == C.TRACK_TYPE_AUDIO }
                val audioOnlyReady = playbackState == Player.STATE_READY && hasAudioTrack && !hasVideoTrack
                _state.value = _state.value.copy(
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    playbackEnded = playbackState == Player.STATE_ENDED,
                    hasRenderedFirstFrame = _state.value.hasRenderedFirstFrame || audioOnlyReady,
                    isPlaybackVerified = _state.value.isPlaybackVerified || audioOnlyReady,
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                )
            }

            override fun onTracksChanged(tracks: Tracks) {
                refreshTrackLists(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w("CorinPlayer", "Stream error on candidate $currentCandidateIndex: ${error.message}")
                handleStreamFailover(error)
            }
        })

        if (candidates.isNotEmpty()) {
            loadCandidate(0, startPositionMs)
        } else {
            _state.value = _state.value.copy(
                isBuffering = false,
                hasRenderedFirstFrame = true,
                errorMessage = "No playable stream attached. Add a Stremio stream add-on, IPTV playlist, or direct URL in Extensions."
            )
        }
    }

    private var lastResolutionOrderKey: String = initialResolutionOrder
    private var lastPreferredAudioCode: String = initialPreferredAudioLanguage
    private var hasAutoMatchedAudioTrackForCurrentItem: Boolean = false

    /**
     * Applies user's unrestricted resolution order (High->Low up to 8K/4K, or Low->High) and the strict 3-step
     * Audio Priority Sequence (Preferred Audio > English > Original) directly to Media3 ExoPlayer TrackSelectionParameters.
     */
    fun applyQualityAndAudioPreferences(resolutionOrderKey: String, preferredAudioCode: String) {
        lastResolutionOrderKey = resolutionOrderKey
        lastPreferredAudioCode = preferredAudioCode
        hasAutoMatchedAudioTrackForCurrentItem = false
        val order = ResolutionOrder.fromKey(resolutionOrderKey)
        val audioPref = PreferredAudioOption.fromCode(preferredAudioCode)
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearVideoSizeConstraints()

        if (_state.value.isAutoVideoQuality) {
            builder
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setForceLowestBitrate(order == ResolutionOrder.LOW_TO_HIGH)
                .setForceHighestSupportedBitrate(order == ResolutionOrder.HIGH_TO_LOW)
        }

        val orderedIsoCodes = audioPref.orderedFallbackIsoCodes()
        builder
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setPreferredAudioLanguages(*orderedIsoCodes.toTypedArray())
        exoPlayer.trackSelectionParameters = builder.build()
        refreshTrackLists(exoPlayer.currentTracks)
    }

    /**
     * Lets users freely lock ANY available video track (8K, 4K, 1440p, 1080p, 720p, 480p, 360p...)
     * or pass null to return to unrestricted Auto Adaptive quality.
     */
    fun selectVideoTrack(option: VideoTrackOption?) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearVideoSizeConstraints()

        if (option == null) {
            val order = ResolutionOrder.fromKey(lastResolutionOrderKey)
            builder
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setForceLowestBitrate(order == ResolutionOrder.LOW_TO_HIGH)
                .setForceHighestSupportedBitrate(order == ResolutionOrder.HIGH_TO_LOW)
            exoPlayer.trackSelectionParameters = builder.build()
            _state.value = _state.value.copy(isAutoVideoQuality = true)
        } else {
            val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder
                .setForceLowestBitrate(false)
                .setForceHighestSupportedBitrate(false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            exoPlayer.trackSelectionParameters = builder.build()
            _state.value = _state.value.copy(
                isAutoVideoQuality = false,
                activeResolutionLabel = option.label
            )
        }
        refreshTrackLists(exoPlayer.currentTracks)
    }

    fun updateCandidates(newCandidates: List<StreamCandidate>, reloadIndex: Int? = null) {
        candidates = newCandidates
        if (reloadIndex != null && reloadIndex in candidates.indices) {
            loadCandidate(reloadIndex, exoPlayer.currentPosition.coerceAtLeast(0L))
        }
    }

    fun loadCandidate(index: Int, seekToMs: Long = exoPlayer.currentPosition.coerceAtLeast(0L)) {
        val candidate = candidates.getOrNull(index) ?: return
        currentCandidateIndex = index
        retryAttemptForCurrent = 0
        activeHeaders = candidate.headers

        val builder = MediaItem.Builder().setUri(Uri.parse(candidate.streamUrl))
        if (!candidate.streamUrl.startsWith("file://") && !candidate.streamUrl.startsWith("content://")) {
            val lowerUrl = candidate.streamUrl.lowercase()
            when {
                lowerUrl.contains(".mpd") -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
                lowerUrl.contains(".m3u8") -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
        }
        val subConfigs = mutableListOf<MediaItem.SubtitleConfiguration>()

        if (!candidate.subtitleUrl.isNullOrBlank()) {
            subConfigs.add(
                buildSubtitleConfig(
                    url = candidate.subtitleUrl,
                    lang = "en",
                    label = "Embedded Subtitle",
                    isDefault = true
                )
            )
        }

        externalSubtitles.forEachIndexed { idx, sub ->
            subConfigs.add(
                buildSubtitleConfig(
                    url = sub.url,
                    lang = sub.language,
                    label = sub.label,
                    isDefault = subConfigs.isEmpty() && idx == 0 && sub.language.startsWith("en", true)
                )
            )
        }

        if (subConfigs.isNotEmpty()) {
            builder.setSubtitleConfigurations(subConfigs)
        }

        hasAutoMatchedAudioTrackForCurrentItem = false
        val order = ResolutionOrder.fromKey(lastResolutionOrderKey)
        val audioPref = PreferredAudioOption.fromCode(lastPreferredAudioCode)
        val orderedIsoCodes = audioPref.orderedFallbackIsoCodes()
        val trackParamsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearVideoSizeConstraints()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .setForceLowestBitrate(order == ResolutionOrder.LOW_TO_HIGH)
            .setForceHighestSupportedBitrate(order == ResolutionOrder.HIGH_TO_LOW)
            .setPreferredAudioLanguages(*orderedIsoCodes.toTypedArray())
        exoPlayer.trackSelectionParameters = trackParamsBuilder.build()

        exoPlayer.setMediaItem(builder.build())
        exoPlayer.prepare()
        if (seekToMs > 1500L && !candidate.isLive) {
            exoPlayer.seekTo(seekToMs)
        }
        exoPlayer.playWhenReady = true
        _state.value = _state.value.copy(
            activeCandidateIndex = index,
            activeResolutionLabel = SmartStreamRanker.normalizeQualityBadge(candidate),
            activeAudioLabel = "Unknown",
            isAutoVideoQuality = true,
            hasRenderedFirstFrame = false,
            isPlaybackVerified = false,
            videoTracks = emptyList(),
            errorMessage = null,
            isBuffering = true,
            playbackEnded = false
        )
    }

    private fun buildSubtitleConfig(
        url: String,
        lang: String,
        label: String,
        isDefault: Boolean
    ): MediaItem.SubtitleConfiguration {
        val mime = when {
            url.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
            url.contains(".ass", ignoreCase = true) || url.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        return MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
            .setMimeType(mime)
            .setLanguage(lang)
            .setLabel(label)
            .setSelectionFlags(if (isDefault) C.SELECTION_FLAG_DEFAULT else 0)
            .build()
    }

    private fun handleStreamFailover(error: PlaybackException) {
        val savedPosition = exoPlayer.currentPosition.coerceAtLeast(startPositionMs)
        if (retryAttemptForCurrent < 1) {
            retryAttemptForCurrent++
            _state.value = _state.value.copy(failoverNotice = "Recovering stream…")
            exoPlayer.prepare()
            if (savedPosition > 1000L) exoPlayer.seekTo(savedPosition)
            exoPlayer.playWhenReady = true
            return
        }
        val nextIndex = currentCandidateIndex + 1
        if (nextIndex < candidates.size) {
            val nextSource = candidates[nextIndex].sourceName
            _state.value = _state.value.copy(
                failoverNotice = "Switched to backup server: $nextSource"
            )
            loadCandidate(nextIndex, savedPosition)
        } else {
            _state.value = _state.value.copy(
                isBuffering = false,
                hasRenderedFirstFrame = true,
                failoverNotice = null,
                errorMessage = error.localizedMessage ?: "Stream unavailable. Try switching server or check connection."
            )
        }
    }

    fun pollProgress() {
        val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = exoPlayer.duration.coerceAtLeast(0L)
        val activeSkip = skipIntervals.firstOrNull { pos in it.startMs..it.endMs }
        _state.value = _state.value.copy(
            positionMs = pos,
            durationMs = dur,
            bufferedPercent = exoPlayer.bufferedPercentage,
            isPlaying = exoPlayer.isPlaying,
            activeSkipInterval = activeSkip
        )
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun pause() {
        exoPlayer.pause()
    }

    fun seekTo(ms: Long) {
        val dur = exoPlayer.duration
        val target = if (dur > 0L) ms.coerceIn(0L, dur) else ms.coerceAtLeast(0L)
        exoPlayer.seekTo(target)
        pollProgress()
    }

    fun seekBy(deltaMs: Long) {
        seekTo(exoPlayer.currentPosition + deltaMs)
    }

    fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.5f)
        exoPlayer.playbackParameters = PlaybackParameters(clamped)
        _state.value = _state.value.copy(playbackSpeed = clamped)
    }

    fun cycleAspectMode() {
        val modes = AspectMode.entries
        val next = modes[(modes.indexOf(_state.value.aspectMode) + 1) % modes.size]
        _state.value = _state.value.copy(aspectMode = next)
    }

    fun setAspectMode(mode: AspectMode) {
        _state.value = _state.value.copy(aspectMode = mode)
    }

    fun rotate90Degrees() {
        val nextRot = (_state.value.rotationDegrees + 90) % 360
        _state.value = _state.value.copy(rotationDegrees = nextRot)
    }

    fun skipActiveInterval() {
        val skip = _state.value.activeSkipInterval ?: return
        seekTo(skip.endMs)
    }

    fun selectTrack(isAudio: Boolean, option: TrackOption?) {
        val trackType = if (isAudio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
        if (isAudio) {
            hasAutoMatchedAudioTrackForCurrentItem = true
        }
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(trackType, true)
        } else {
            val group = exoPlayer.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(trackType, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    /**
     * 1-tap Audio Sequence Switcher following (Preferred Audio > English > Original):
     * Cycles through embedded audio tracks first; if the current stream only has 1 audio track,
     * switches to the next stream candidate in the (Preferred Audio > English > Original) sequence.
     */
    fun cycleAudioTrackInSequence(): String {
        val tracks = _state.value.audioTracks
        if (tracks.size > 1) {
            val curIdx = tracks.indexOfFirst { it.selected }.coerceAtLeast(0)
            val nextTrack = tracks[(curIdx + 1) % tracks.size]
            selectTrack(isAudio = true, option = nextTrack)
            return "Audio Track: ${nextTrack.label}"
        }
        if (candidates.size > 1) {
            val curCand = candidates.getOrNull(currentCandidateIndex)
            val curLang = curCand?.language.orEmpty()
            val nextDiffLangIdx = candidates.indices.firstOrNull { idx ->
                idx != currentCandidateIndex && !candidates[idx].language.equals(curLang, ignoreCase = true)
            } ?: ((currentCandidateIndex + 1) % candidates.size)
            val nextCand = candidates[nextDiffLangIdx]
            loadCandidate(nextDiffLangIdx, exoPlayer.currentPosition.coerceAtLeast(0L))
            return "Switched Audio: ${nextCand.language.ifBlank { "Unknown" }} (${nextCand.sourceName})"
        }
        return "Audio: ${_state.value.activeAudioLabel.ifBlank { "Unknown" }}"
    }

    fun clearFailoverNotice() {
        _state.value = _state.value.copy(failoverNotice = null)
    }

    private fun formatHeightBadge(height: Int): String = when {
        height >= 4000 -> "8K"
        height >= 2000 -> "4K"
        height >= 1360 -> "1440p"
        height >= 1000 -> "1080p"
        height >= 680 -> "720p"
        height >= 440 -> "480p"
        height > 0 -> "${height}p"
        else -> "Unknown"
    }

    private fun trackMatchesOption(track: TrackOption, option: PreferredAudioOption): Boolean {
        val hay = " ${track.label} ${track.language} ".lowercase()
        return option.isoCodes.any { iso -> track.language.equals(iso, ignoreCase = true) } ||
            option.matchKeywords.any { kw -> hay.contains(kw) }
    }

    private fun trackSequenceTier(track: TrackOption, preferred: PreferredAudioOption): Int {
        return when (preferred) {
            PreferredAudioOption.ORIGINAL -> when {
                track.language.equals("UND", true) || track.language.equals("ORIG", true) -> 0
                trackMatchesOption(track, PreferredAudioOption.EN) -> 1
                else -> 2
            }
            PreferredAudioOption.EN -> when {
                trackMatchesOption(track, PreferredAudioOption.EN) -> 0
                else -> 1
            }
            else -> when {
                trackMatchesOption(track, preferred) -> 0
                trackMatchesOption(track, PreferredAudioOption.EN) -> 1
                else -> 2
            }
        }
    }

    private fun refreshTrackLists(tracks: Tracks) {
        val videos = mutableListOf<VideoTrackOption>()
        val rawAudio = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()
        tracks.groups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                val format = group.getTrackFormat(tIdx)
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> {
                        val h = format.height
                        val w = format.width
                        val br = format.bitrate
                        if (h > 0 || br > 0) {
                            val badge = if (h > 0) formatHeightBadge(h) else "Stream"
                            val mbps = if (br > 0) String.format("%.1f Mbps", br / 1_000_000.0) else ""
                            val dims = if (w > 0 && h > 0) "${w}×${h}" else ""
                            val detail = listOf(dims, mbps).filter { it.isNotBlank() }.joinToString(" · ")
                            videos.add(
                                VideoTrackOption(
                                    groupIndex = gIdx,
                                    trackIndex = tIdx,
                                    width = w,
                                    height = h,
                                    bitrateBps = br,
                                    label = badge,
                                    detail = detail,
                                    selected = group.isTrackSelected(tIdx)
                                )
                            )
                        }
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val rawLang = format.language?.trim().orEmpty()
                        val isUnd = rawLang.isBlank() || rawLang.equals("und", ignoreCase = true)
                        val lang = if (isUnd) "Unknown" else rawLang.uppercase()
                        val channelTag = when (format.channelCount) {
                            1 -> "Mono"
                            2 -> "Stereo"
                            6 -> "5.1"
                            8 -> "7.1"
                            else -> if (format.channelCount > 2) "${format.channelCount}ch" else ""
                        }
                        val baseLabel = format.label?.takeIf { it.isNotBlank() } ?: lang
                        val parts = buildList {
                            add(if (baseLabel.equals(lang, true)) lang else "$baseLabel ($lang)")
                            if (channelTag.isNotBlank()) add(channelTag)
                        }
                        rawAudio.add(
                            TrackOption(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = parts.joinToString(" · "),
                                language = lang,
                                selected = group.isTrackSelected(tIdx)
                            )
                        )
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val rawLang = format.language?.trim().orEmpty()
                        val isUnd = rawLang.isBlank() || rawLang.equals("und", ignoreCase = true)
                        val lang = if (isUnd) "Unknown" else rawLang.uppercase()
                        val label = format.label?.takeIf { it.isNotBlank() } ?: lang
                        subs.add(
                            TrackOption(
                                groupIndex = gIdx,
                                trackIndex = tIdx,
                                label = if (label.equals(lang, true)) lang else "$label ($lang)",
                                language = lang,
                                selected = group.isTrackSelected(tIdx)
                            )
                        )
                    }
                }
            }
        }

        val audioPref = PreferredAudioOption.fromCode(lastPreferredAudioCode)
        val orderedAudio = rawAudio.sortedBy { trackSequenceTier(it, audioPref) }

        // Strict 3-Step Auto-Matcher: (Preferred Audio > English > Original)
        if (!hasAutoMatchedAudioTrackForCurrentItem && orderedAudio.size > 1) {
            val bestTrack = orderedAudio.first()
            hasAutoMatchedAudioTrackForCurrentItem = true
            if (!bestTrack.selected) {
                selectTrack(isAudio = true, option = bestTrack)
                return
            }
        }

        val sortedVideos = videos
            .sortedWith(compareByDescending<VideoTrackOption> { it.height }.thenByDescending { it.bitrateBps })
        val selectedVideoBadge = sortedVideos.firstOrNull { it.selected && it.height > 0 }?.label
        val selectedAudioLabel = orderedAudio.firstOrNull { it.selected }?.label ?: "Unknown"
        _state.value = _state.value.copy(
            videoTracks = sortedVideos,
            audioTracks = orderedAudio,
            subtitleTracks = subs,
            activeResolutionLabel = selectedVideoBadge ?: _state.value.activeResolutionLabel,
            activeAudioLabel = selectedAudioLabel
        )
    }

    fun release() {
        exoPlayer.release()
    }
}
