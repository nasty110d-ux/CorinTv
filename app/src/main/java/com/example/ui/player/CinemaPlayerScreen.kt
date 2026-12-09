package com.example.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.EpisodeItem
import com.example.core.model.PlayerLaunchRequest
import com.example.core.model.SkipInterval
import com.example.core.model.StreamCandidate
import com.example.core.player.AspectMode
import com.example.core.player.CorinPlayerController
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ResolutionOrder
import com.example.core.sources.SmartStreamRanker
import com.example.ui.components.formatDurationMs
import com.example.ui.theme.LiveRedBadge
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextSecondaryDark
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class PlayerDrawerTab(val label: String) {
    QUALITY("Quality"),
    SUBTITLES("Subtitles"),
    AUDIO("Audio"),
    MORE("More")
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun CinemaPlayerScreen(
    request: PlayerLaunchRequest,
    skipIntervals: List<SkipInterval>,
    autoSkipIntro: Boolean,
    autoNextEpisode: Boolean,
    subtitleFontScale: Float,
    resolutionOrder: String,
    preferredAudioLanguage: String,
    isInPipMode: Boolean,
    onProbeCandidate: suspend (StreamCandidate) -> Pair<Boolean, Long>,
    onChangeResolutionOrder: (String) -> Unit,
    onChangePreferredAudio: (String) -> Unit,
    onChangeSubtitleScale: (Float) -> Unit,
    onLookInOtherSources: (PlayerLaunchRequest) -> Unit,
    onSaveProgress: (PlayerLaunchRequest, Long, Long, StreamCandidate?) -> Unit,
    onSelectEpisode: (PlayerLaunchRequest, EpisodeItem) -> Unit,
    onEnterPip: () -> Unit,
    onPlayingStateChanged: (Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val audioManager = remember(context) {
        context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager
    }

    val controller = remember(
        request.mediaId,
        request.seasonNumber,
        request.episodeNumber,
        request.externalSubtitles
    ) {
        CorinPlayerController(
            context = context,
            initialCandidates = request.candidates,
            startPositionMs = request.startPositionMs,
            skipIntervals = skipIntervals,
            externalSubtitles = request.externalSubtitles,
            initialResolutionOrder = resolutionOrder,
            initialPreferredAudioLanguage = preferredAudioLanguage
        )
    }

    // Keep candidates and quality/audio preferences synced live without recreating ExoPlayer!
    LaunchedEffect(request.candidates) {
        controller.updateCandidates(request.candidates)
    }
    LaunchedEffect(resolutionOrder, preferredAudioLanguage) {
        controller.applyQualityAndAudioPreferences(resolutionOrder, preferredAudioLanguage)
    }

    val state by controller.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.isPlaying) {
        onPlayingStateChanged(state.isPlaying)
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var drawerTab by remember { mutableStateOf<PlayerDrawerTab?>(null) }
    var sleepRemainingSec by remember { mutableLongStateOf(0L) }
    var isBoostingSpeed by remember { mutableStateOf(false) }
    var speedBeforeBoost by remember { mutableFloatStateOf(1.0f) }
    var nextEpisodeCountdown by remember { mutableIntStateOf(-1) }
    var currentBrightness by remember {
        mutableFloatStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it > 0f } ?: 0.6f)
    }

    // Reachability status map for Stream Opening overlay (true = Reachable, false = Unreachable)
    val reachabilityMap = remember(request.mediaId, request.candidates) {
        mutableStateMapOf<String, Boolean?>()
    }
    LaunchedEffect(request.mediaId, request.candidates) {
        request.candidates.take(6).forEach { cand ->
            launch {
                val (ok, _) = runCatching { onProbeCandidate(cand) }.getOrDefault(true to 20L)
                reachabilityMap[cand.id] = ok
            }
        }
    }

    val currentEpisodeIdx = remember(request.episodes, request.seasonNumber, request.episodeNumber) {
        request.episodes.indexOfFirst {
            it.seasonNumber == request.seasonNumber && it.episodeNumber == request.episodeNumber
        }
    }
    val prevEpisode = remember(request.episodes, currentEpisodeIdx) {
        if (currentEpisodeIdx > 0) request.episodes[currentEpisodeIdx - 1] else null
    }
    val nextEpisode = remember(request.episodes, currentEpisodeIdx) {
        if (currentEpisodeIdx >= 0 && currentEpisodeIdx + 1 < request.episodes.size) {
            request.episodes[currentEpisodeIdx + 1]
        } else null
    }

    val persistAndExit = {
        val activeCandidate = request.candidates.getOrNull(state.activeCandidateIndex)
        onSaveProgress(request, state.positionMs, state.durationMs, activeCandidate)
        onPlayingStateChanged(false)
        onBack()
    }

    BackHandler {
        if (drawerTab != null) {
            drawerTab = null
        } else {
            persistAndExit()
        }
    }

    var isLandscapeLocked by remember { mutableStateOf(!request.isAudioOnly) }

    DisposableEffect(activity, request.isAudioOnly) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (!request.isAudioOnly) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose {
            activity?.requestedOrientation = prevOrientation
        }
    }

    DisposableEffect(controller) {
        onDispose {
            onPlayingStateChanged(false)
            val activeCandidate = request.candidates.getOrNull(controller.state.value.activeCandidateIndex)
            onSaveProgress(
                request,
                controller.state.value.positionMs,
                controller.state.value.durationMs,
                activeCandidate
            )
            controller.release()
        }
    }

    // Periodic progress polling + Auto-Skip Intro when enabled
    LaunchedEffect(controller, autoSkipIntro) {
        var tick = 0
        while (true) {
            controller.pollProgress()
            if (autoSkipIntro && controller.state.value.activeSkipInterval?.type == "op") {
                controller.skipActiveInterval()
                gestureHudText = "Intro skipped"
            }
            if (tick > 0 && tick % 15 == 0) {
                val snap = controller.state.value
                onSaveProgress(
                    request,
                    snap.positionMs,
                    snap.durationMs,
                    request.candidates.getOrNull(snap.activeCandidateIndex)
                )
            }
            tick++
            delay(500L)
        }
    }

    // Sleep timer countdown
    LaunchedEffect(sleepRemainingSec > 0L) {
        while (sleepRemainingSec > 0L) {
            delay(1000L)
            sleepRemainingSec = (sleepRemainingSec - 1L).coerceAtLeast(0L)
            if (sleepRemainingSec == 0L) {
                controller.pause()
                controlsVisible = true
                gestureHudText = "Sleep timer paused playback"
            }
        }
    }

    // Auto-Next Episode Countdown
    LaunchedEffect(state.playbackEnded, autoNextEpisode, nextEpisode) {
        if (state.playbackEnded && autoNextEpisode && nextEpisode != null) {
            nextEpisodeCountdown = 8
            while (nextEpisodeCountdown > 0) {
                delay(1000L)
                nextEpisodeCountdown--
            }
            if (nextEpisodeCountdown == 0) {
                onSelectEpisode(request, nextEpisode)
            }
        } else {
            nextEpisodeCountdown = -1
        }
    }

    // Auto-hide controls while playing
    LaunchedEffect(controlsVisible, state.isPlaying, request.isAudioOnly, drawerTab) {
        if (controlsVisible && state.isPlaying && !isLocked && !request.isAudioOnly && drawerTab == null) {
            delay(4000L)
            controlsVisible = false
        }
    }

    // Close drawer cleanly if entering PiP
    LaunchedEffect(isInPipMode) {
        if (isInPipMode) {
            drawerTab = null
            controlsVisible = false
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) {
            delay(1300L)
            gestureHudText = null
        }
    }
    LaunchedEffect(state.failoverNotice) {
        if (state.failoverNotice != null) {
            delay(3200L)
            controller.clearFailoverNotice()
        }
    }

    val resizeMode = when (state.aspectMode) {
        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

    val showStreamOpeningOverlay = !isInPipMode &&
        !state.hasRenderedFirstFrame &&
        state.errorMessage == null &&
        !request.isAudioOnly &&
        request.candidates.isNotEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isLocked, isInPipMode, drawerTab) {
                if (isInPipMode) return@pointerInput
                detectTapGestures(
                    onTap = {
                        if (drawerTab != null) {
                            drawerTab = null
                        } else if (isBoostingSpeed) {
                            controller.setSpeed(speedBeforeBoost)
                            isBoostingSpeed = false
                        } else {
                            controlsVisible = !controlsVisible
                        }
                    },
                    onDoubleTap = { offset ->
                        if (isLocked || drawerTab != null) return@detectTapGestures
                        if (offset.x < size.width / 2f) {
                            controller.seekBy(-10_000L)
                            gestureHudText = "« 10s"
                        } else {
                            controller.seekBy(10_000L)
                            gestureHudText = "10s »"
                        }
                    },
                    onPress = {
                        val released = tryAwaitRelease()
                        if (released && isBoostingSpeed) {
                            controller.setSpeed(speedBeforeBoost)
                            isBoostingSpeed = false
                            gestureHudText = "${speedBeforeBoost}x"
                        }
                    },
                    onLongPress = {
                        if (!isLocked && drawerTab == null) {
                            speedBeforeBoost = state.playbackSpeed
                            isBoostingSpeed = true
                            controller.setSpeed(2.0f)
                            gestureHudText = "2.0x Hold Boost"
                        }
                    }
                )
            }
            .pointerInput(isLocked, isInPipMode, drawerTab) {
                if (isInPipMode || drawerTab != null) return@pointerInput
                detectVerticalDragGestures { change, dragAmount ->
                    if (isLocked) return@detectVerticalDragGestures
                    val isLeftSide = change.position.x < size.width / 2f
                    val delta = -dragAmount / (size.height.coerceAtLeast(1) * 0.7f)
                    if (isLeftSide && activity != null) {
                        currentBrightness = (currentBrightness + delta).coerceIn(0.05f, 1.0f)
                        val lp = activity.window.attributes
                        lp.screenBrightness = currentBrightness
                        activity.window.attributes = lp
                        gestureHudText = "Brightness ${(currentBrightness * 100).toInt()}%"
                    } else {
                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        val step = if (delta > 0.02f) 1 else if (delta < -0.02f) -1 else 0
                        if (step != 0) {
                            val nextVol = (curVol + step).coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                            gestureHudText = "Volume ${(nextVol * 100) / maxVol}%"
                        }
                    }
                }
            }
    ) {
        // 1. Media3 Video Surface (clean full-bleed inside PiP as well!)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = controller.exoPlayer
                    useController = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { view ->
                view.player = controller.exoPlayer
                view.resizeMode = resizeMode
                view.subtitleView?.setFractionalTextSize(
                    SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitleFontScale.coerceIn(0.75f, 1.8f)
                )
            },
            modifier = Modifier
                .fillMaxSize()
                .rotate(state.rotationDegrees.toFloat())
        )

        // 2. Ambient Visual Backdrop when playing Audio / Radio / Local Music
        if (request.isAudioOnly) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(ObsidianSurfaceElevated, ObsidianCanvas, Color.Black)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(bottom = 110.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(164.dp)
                            .clip(RoundedCornerShape(32.dp))
                            .border(1.5.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(32.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (request.posterUrl.isNotBlank()) {
                            AsyncImage(
                                model = request.posterUrl,
                                contentDescription = request.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Image(
                                painter = painterResource(R.drawable.corintv_crimson_splash_1796791251554),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(ObsidianCanvas.copy(alpha = 0.55f))
                        )
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(56.dp)
                        )
                    }
                    Text(
                        text = request.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Everything below is hidden automatically when in floating Android PiP mode!
        if (!isInPipMode) {
            // 3. Stream Opening Reachability Screen (exact match to screenshot!)
            AnimatedVisibility(
                visible = showStreamOpeningOverlay,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                StreamOpeningOverlay(
                    title = request.title,
                    backdropUrl = request.backdropUrl.ifBlank { request.posterUrl },
                    candidates = request.candidates,
                    activeIndex = state.activeCandidateIndex,
                    reachabilityMap = reachabilityMap,
                    accent = accent,
                    onSelectCandidate = { idx -> controller.loadCandidate(idx) },
                    onBack = persistAndExit
                )
            }

            // Mid-playback buffering spinner (only after first frame rendered)
            if (state.isBuffering && state.hasRenderedFirstFrame && state.errorMessage == null && !request.isAudioOnly) {
                CircularProgressIndicator(
                    color = accent,
                    strokeWidth = 3.dp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }

            // Gesture / Failover HUD pill
            val bannerText = gestureHudText ?: state.failoverNotice
            AnimatedVisibility(
                visible = bannerText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp)
            ) {
                Surface(
                    color = ObsidianCanvas.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                ) {
                    Text(
                        text = bannerText.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // AniSkip Skip Intro / Outro Floating Pill
            val activeSkip = state.activeSkipInterval
            if (activeSkip != null && !isLocked && drawerTab == null) {
                Button(
                    onClick = { controller.skipActiveInterval() },
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 20.dp, bottom = 104.dp)
                        .testTag("player_skip_intro_button")
                ) {
                    Icon(Icons.Rounded.FastForward, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (activeSkip.type == "ed") "Skip Outro" else "Skip Intro",
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            // Auto-Next Episode Countdown Card
            if (nextEpisodeCountdown >= 0 && nextEpisode != null && drawerTab == null) {
                Surface(
                    color = ObsidianCanvas.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 18.dp, bottom = 104.dp)
                        .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Up Next in ${nextEpisodeCountdown}s",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                        Text(
                            text = "E${nextEpisode.episodeNumber} • ${nextEpisode.title}",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSelectEpisode(request, nextEpisode) },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Play Next", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { nextEpisodeCountdown = -1 },
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("Cancel", color = Color.White)
                            }
                        }
                    }
                }
            }

            // Error overlay
            if (state.errorMessage != null) {
                Surface(
                    color = ObsidianCanvas.copy(alpha = 0.94f),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(22.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Playback Interrupted",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = state.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { controller.loadCandidate(state.activeCandidateIndex) },
                                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                shape = RoundedCornerShape(50)
                            ) { Text("Retry", fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = { drawerTab = PlayerDrawerTab.QUALITY },
                                shape = RoundedCornerShape(50)
                            ) { Text("Sources", color = Color.White) }
                            OutlinedButton(
                                onClick = persistAndExit,
                                shape = RoundedCornerShape(50)
                            ) { Text("Close", color = Color.White) }
                        }
                    }
                }
            }

            // 4. Clean StreamLah Cinema Controls Overlay (hidden when opening or drawer open)
            AnimatedVisibility(
                visible = (controlsVisible || request.isAudioOnly) && !showStreamOpeningOverlay && drawerTab == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.72f),
                                0.35f to Color.Transparent,
                                0.65f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.84f)
                            )
                        )
                ) {
                    // Top Bar: Left (< + Title + 1080p) | Right (PiP, Rotate, Lock) — NO Watch Party clutter!
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = persistAndExit,
                            modifier = Modifier.testTag("player_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Close player",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                            Text(
                                text = request.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 2.dp)
                            ) {
                                if (!request.isAudioOnly) {
                                    Surface(
                                        onClick = { drawerTab = PlayerDrawerTab.QUALITY },
                                        shape = RoundedCornerShape(50),
                                        color = Color.White.copy(alpha = 0.14f),
                                        modifier = Modifier.testTag("player_topbar_quality_pill")
                                    ) {
                                        Text(
                                            text = if (state.isAutoVideoQuality) {
                                                "Auto · ${state.activeResolutionLabel} ▾"
                                            } else {
                                                "${state.activeResolutionLabel} ▾"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Surface(
                                    onClick = { drawerTab = PlayerDrawerTab.AUDIO },
                                    shape = RoundedCornerShape(50),
                                    color = Color.White.copy(alpha = 0.12f),
                                    modifier = Modifier.testTag("player_topbar_audio_pill")
                                ) {
                                    val activeAudio = state.audioTracks.firstOrNull { it.selected }?.language
                                        ?: request.candidates.getOrNull(state.activeCandidateIndex)?.language
                                        ?: PreferredAudioOption.fromCode(preferredAudioLanguage).label
                                    Text(
                                        text = "Audio: $activeAudio ▾",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White.copy(alpha = 0.92f),
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                                val activeSourceName = request.candidates.getOrNull(state.activeCandidateIndex)?.sourceName
                                if (!activeSourceName.isNullOrBlank()) {
                                    Surface(
                                        onClick = { drawerTab = PlayerDrawerTab.QUALITY },
                                        shape = RoundedCornerShape(50),
                                        color = Color.White.copy(alpha = 0.12f),
                                        modifier = Modifier.testTag("player_topbar_source_pill")
                                    ) {
                                        Text(
                                            text = "$activeSourceName ▾",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White.copy(alpha = 0.88f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (!isLocked && !request.isAudioOnly) {
                            IconButton(
                                onClick = onEnterPip,
                                modifier = Modifier.testTag("player_pip_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PictureInPictureAlt,
                                    contentDescription = "Picture in Picture",
                                    tint = Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    isLandscapeLocked = !isLandscapeLocked
                                    if (activity != null) {
                                        activity.requestedOrientation = if (isLandscapeLocked) {
                                            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                        } else {
                                            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        }
                                    } else {
                                        controller.rotate90Degrees()
                                    }
                                },
                                modifier = Modifier.testTag("player_rotate_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ScreenRotation,
                                    contentDescription = "Rotate screen",
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(
                            onClick = { isLocked = !isLocked },
                            modifier = Modifier.testTag("player_lock_button")
                        ) {
                            Icon(
                                imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = "Toggle screen lock",
                                tint = if (isLocked) accent else Color.White
                            )
                        }
                    }

                    // Center Transport Controls matching StreamLah screenshot
                    if (!isLocked) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(top = if (request.isAudioOnly) 180.dp else 0.dp),
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { prevEpisode?.let { onSelectEpisode(request, it) } },
                                enabled = prevEpisode != null,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous episode",
                                    tint = Color.White.copy(alpha = if (prevEpisode != null) 0.95f else 0.32f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    controller.seekBy(-10_000L)
                                    gestureHudText = "« 10s"
                                },
                                modifier = Modifier.size(52.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FastRewind,
                                    contentDescription = "Rewind 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            // Big translucent circle Play/Pause button
                            IconButton(
                                onClick = { controller.togglePlayPause() },
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.45f))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                    .testTag("player_play_pause_button")
                            ) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(40.dp)
                                )
                            }

                            IconButton(
                                onClick = {
                                    controller.seekBy(10_000L)
                                    gestureHudText = "10s »"
                                },
                                modifier = Modifier.size(52.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FastForward,
                                    contentDescription = "Forward 10s",
                                    tint = Color.White,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            IconButton(
                                onClick = { nextEpisode?.let { onSelectEpisode(request, it) } },
                                enabled = nextEpisode != null,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next episode",
                                    tint = Color.White.copy(alpha = if (nextEpisode != null) 0.95f else 0.32f),
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }

                        // Bottom Crisp Seekbar + Left Time + Right Dark 4-Icon Capsule
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (!request.isLive && state.durationMs > 0L) {
                                Slider(
                                    value = (state.positionMs.toFloat() / state.durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f),
                                    onValueChange = { frac ->
                                        controller.seekTo((frac * state.durationMs).toLong())
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Left: Tabular timestamp or LIVE pill
                                if (request.isLive) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(LiveRedBadge)
                                        )
                                        Text(
                                            text = "LIVE",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color.White
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "${formatDurationMs(state.positionMs)}  /  ${formatDurationMs(state.durationMs)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White
                                    )
                                }

                                // Right: StreamLah 4-Icon Dark Pill Capsule [Quality/Settings | Audio | Speed | Aspect]
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = ObsidianCanvas.copy(alpha = 0.78f),
                                    modifier = Modifier.border(
                                        1.dp,
                                        Color.White.copy(alpha = 0.1f),
                                        RoundedCornerShape(50)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        IconButton(
                                            onClick = { drawerTab = PlayerDrawerTab.QUALITY },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .testTag("player_capsule_quality")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Tune,
                                                contentDescription = "Quality and streams",
                                                tint = Color.White,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { drawerTab = PlayerDrawerTab.AUDIO },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .testTag("player_capsule_audio")
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                                contentDescription = "Audio language",
                                                tint = Color.White,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { drawerTab = PlayerDrawerTab.MORE },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .testTag("player_capsule_speed")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Speed,
                                                contentDescription = "Speed and more",
                                                tint = if (state.playbackSpeed != 1.0f) accent else Color.White,
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                        if (!request.isAudioOnly) {
                                            IconButton(
                                                onClick = {
                                                    controller.cycleAspectMode()
                                                    gestureHudText = "Aspect: ${controller.state.value.aspectMode.label}"
                                                },
                                                modifier = Modifier
                                                    .size(44.dp)
                                                    .testTag("player_capsule_aspect")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.AspectRatio,
                                                    contentDescription = "Aspect ratio",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(21.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Right-Side Slide-Over Tabbed Drawer (Quality | Subtitles | Audio | More)
            AnimatedVisibility(
                visible = drawerTab != null,
                enter = slideInHorizontally(
                    initialOffsetX = { it },
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                val activeTab = drawerTab ?: PlayerDrawerTab.QUALITY
                PlayerRightDrawer(
                    activeTab = activeTab,
                    request = request,
                    state = state,
                    resolutionOrder = resolutionOrder,
                    preferredAudioLanguage = preferredAudioLanguage,
                    subtitleFontScale = subtitleFontScale,
                    sleepRemainingSec = sleepRemainingSec,
                    accent = accent,
                    onAccent = onAccent,
                    onSelectTab = { drawerTab = it },
                    onSelectVideoTrack = { videoOpt ->
                        controller.selectVideoTrack(videoOpt)
                        gestureHudText = if (videoOpt == null) "Quality: Auto" else "Quality: ${videoOpt.label}"
                    },
                    onSelectCandidate = { idx ->
                        controller.loadCandidate(idx)
                        drawerTab = null
                    },
                    onChangeResolutionOrder = { newOrder ->
                        onChangeResolutionOrder(newOrder)
                        controller.applyQualityAndAudioPreferences(newOrder, preferredAudioLanguage)
                    },
                    onChangePreferredAudio = { code ->
                        onChangePreferredAudio(code)
                        controller.applyQualityAndAudioPreferences(resolutionOrder, code)
                    },
                    onSelectAudioTrack = { track ->
                        controller.selectTrack(isAudio = true, option = track)
                        gestureHudText = "Audio: ${track.label}"
                    },
                    onSelectSubtitleTrack = { sub ->
                        controller.selectTrack(isAudio = false, option = sub)
                    },
                    onChangeSubtitleScale = onChangeSubtitleScale,
                    onSelectSpeed = { controller.setSpeed(it) },
                    onSelectAspect = { controller.setAspectMode(it) },
                    onSelectSleepMinutes = { mins ->
                        sleepRemainingSec = mins * 60L
                        gestureHudText = if (mins > 0L) "Sleep timer: ${mins}m" else "Sleep timer off"
                    },
                    onCycleAudioSequence = {
                        gestureHudText = controller.cycleAudioTrackInSequence()
                    },
                    onLookInOtherSources = { onLookInOtherSources(request) }
                )
            }
        }
    }
}

/**
 * Exact StreamLah Stream Opening Overlay:
 * Blurred backdrop + < back circle + spinner + Title + "Opening the best of N streams"
 * + ranked dark stream rows showing bright lime "✓ Reachable" and "Opening" status.
 */
@Composable
private fun StreamOpeningOverlay(
    title: String,
    backdropUrl: String,
    candidates: List<StreamCandidate>,
    activeIndex: Int,
    reachabilityMap: Map<String, Boolean?>,
    accent: Color,
    onSelectCandidate: (Int) -> Unit,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        if (backdropUrl.isNotBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(18.dp)
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
        )

        // Top-left back circle
        Surface(
            onClick = onBack,
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.52f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(18.dp)
                .size(44.dp)
                .testTag("opening_back_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Opening the best of ${candidates.size} stream${if (candidates.size == 1) "" else "s"}",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.82f)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                candidates.take(4).forEachIndexed { idx, cand ->
                    val isOpening = idx == activeIndex
                    val reachable = reachabilityMap[cand.id]
                    val qualityBadge = SmartStreamRanker.normalizeQualityBadge(cand)
                    Surface(
                        onClick = { onSelectCandidate(idx) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isOpening) Color(0xFF1D222B).copy(alpha = 0.94f) else Color(0xFF12151B).copy(alpha = 0.84f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isOpening) 1.dp else 0.5.dp,
                                color = if (isOpening) accent.copy(alpha = 0.4f) else Color.White.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${cand.sourceName} - ${cand.language} $qualityBadge",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isOpening) FontWeight.Bold else FontWeight.Medium,
                                color = if (isOpening) Color.White else Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (reachable != false) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = when (reachable) {
                                            true -> "Reachable"
                                            false -> "Slow"
                                            null -> "Checking…"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (reachable == false) TextSecondaryDark else accent
                                    )
                                }
                                if (isOpening) {
                                    Text(
                                        text = "Opening",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Text(
            text = "${(activeIndex + 1).coerceAtMost(candidates.size)} of ${candidates.size}",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp)
        )
    }
}

/**
 * Right-Side Slide-Over Player Drawer matching Screenshot_2026-12-09-02-17-40-19:
 * White active pill tabs (Quality | Subtitles | Audio | More), dark rounded stream rows with
 * Electric Lime active quality badge, High->Low / Low->High switch, and "Look in other sources".
 */
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerRightDrawer(
    activeTab: PlayerDrawerTab,
    request: PlayerLaunchRequest,
    state: com.example.core.player.PlayerUiSnapshot,
    resolutionOrder: String,
    preferredAudioLanguage: String,
    subtitleFontScale: Float,
    sleepRemainingSec: Long,
    accent: Color,
    onAccent: Color,
    onSelectTab: (PlayerDrawerTab) -> Unit,
    onSelectVideoTrack: (com.example.core.player.VideoTrackOption?) -> Unit,
    onSelectCandidate: (Int) -> Unit,
    onChangeResolutionOrder: (String) -> Unit,
    onChangePreferredAudio: (String) -> Unit,
    onSelectAudioTrack: (com.example.core.player.TrackOption) -> Unit,
    onSelectSubtitleTrack: (com.example.core.player.TrackOption?) -> Unit,
    onChangeSubtitleScale: (Float) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectAspect: (AspectMode) -> Unit,
    onSelectSleepMinutes: (Long) -> Unit,
    onCycleAudioSequence: () -> Unit,
    onLookInOtherSources: () -> Unit
) {
    val currentOrder = ResolutionOrder.fromKey(resolutionOrder)
    val audioPref = PreferredAudioOption.fromCode(preferredAudioLanguage)
    var qualityFilter by remember(request.mediaId) { mutableStateOf("All") }
    var sourceFilter by remember(request.mediaId) { mutableStateOf("All Sources") }
    val availableSources = remember(request.candidates) {
        listOf("All Sources") + request.candidates
            .map { it.sourceName.ifBlank { "Stream" } }
            .distinct()
    }
    val availableBadges = remember(request.candidates) {
        listOf("All") + request.candidates
            .map { SmartStreamRanker.normalizeQualityBadge(it) }
            .distinct()
    }
    val filteredIndexedCandidates = remember(request.candidates, qualityFilter, sourceFilter) {
        request.candidates.mapIndexedNotNull { idx, cand ->
            val sourceOk = sourceFilter == "All Sources" || cand.sourceName.equals(sourceFilter, ignoreCase = true)
            val qualityOk = qualityFilter == "All" || SmartStreamRanker.normalizeQualityBadge(cand) == qualityFilter
            if (sourceOk && qualityOk) {
                idx to cand
            } else {
                null
            }
        }
    }

    Surface(
        color = Color(0xFF0A0C10).copy(alpha = 0.96f),
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(min = 320.dp, max = 420.dp)
            .fillMaxWidth(0.52f)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Pill Tab Row: Quality | Subtitles | Audio | More (active = bright white pill!)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(PlayerDrawerTab.entries) { tab ->
                    val selected = tab == activeTab
                    Surface(
                        onClick = { onSelectTab(tab) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) Color.White else Color(0xFF1A1E26),
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("player_drawer_tab_${tab.name.lowercase()}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) ObsidianCanvas else Color.White
                            )
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = activeTab,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "player_drawer_content",
                modifier = Modifier.weight(1f)
            ) { tab ->
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    when (tab) {
                        PlayerDrawerTab.QUALITY -> {
                            // 1. Unrestricted live video resolution switcher (Auto + 8K / 4K / 1440p / 1080p / 720p / 480p / 360p)
                            if (state.videoTracks.isNotEmpty() && !request.isAudioOnly) {
                                item {
                                    Text(
                                        text = "Video Resolution (Active Stream)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextSecondaryDark
                                    )
                                }
                                item {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            onClick = { onSelectVideoTrack(null) },
                                            shape = RoundedCornerShape(50),
                                            color = if (state.isAutoVideoQuality) accent else Color(0xFF1A1E26),
                                            modifier = Modifier.testTag("player_video_track_auto")
                                        ) {
                                            Text(
                                                text = "Auto (${state.activeResolutionLabel})",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (state.isAutoVideoQuality) onAccent else Color.White,
                                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                                            )
                                        }
                                        state.videoTracks.forEach { vTrack ->
                                            val isLockedHere = !state.isAutoVideoQuality && vTrack.selected
                                            Surface(
                                                onClick = { onSelectVideoTrack(vTrack) },
                                                shape = RoundedCornerShape(50),
                                                color = if (isLockedHere) accent else Color(0xFF1A1E26),
                                                modifier = Modifier.testTag("player_video_track_${vTrack.label.lowercase()}")
                                            ) {
                                                val mbpsText = if (vTrack.bitrateBps > 0) {
                                                    " · ${String.format("%.1fM", vTrack.bitrateBps / 1_000_000.0)}"
                                                } else ""
                                                Text(
                                                    text = "${vTrack.label}$mbpsText",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isLockedHere) onAccent else Color.White,
                                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Text(
                                    text = "Preferred video quality",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    ResolutionOrder.entries.forEach { order ->
                                        val selected = currentOrder == order
                                        Surface(
                                            onClick = { onChangeResolutionOrder(order.key) },
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (selected) accent else ObsidianSurface,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(44.dp)
                                                .testTag("player_order_${order.key.lowercase()}")
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = order.shortLabel,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = if (selected) onAccent else Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Source & Resolution Switch (${filteredIndexedCandidates.size}/${request.candidates.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }

                            if (availableSources.size > 2) {
                                item {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(availableSources) { srcOpt ->
                                            val active = sourceFilter == srcOpt
                                            Surface(
                                                onClick = { sourceFilter = srcOpt },
                                                shape = RoundedCornerShape(50),
                                                color = if (active) accent else Color(0xFF1A1E26)
                                            ) {
                                                Text(
                                                    text = srcOpt,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (active) onAccent else Color.White,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (availableBadges.size > 2) {
                                item {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(availableBadges) { badgeOption ->
                                            val active = qualityFilter == badgeOption
                                            Surface(
                                                onClick = { qualityFilter = badgeOption },
                                                shape = RoundedCornerShape(50),
                                                color = if (active) Color.White else Color(0xFF1A1E26)
                                            ) {
                                                Text(
                                                    text = badgeOption,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (active) ObsidianCanvas else Color.White,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            items(filteredIndexedCandidates, key = { (idx, cand) -> "${idx}_${cand.id}" }) { (idx, cand) ->
                                val isSelected = idx == state.activeCandidateIndex
                                val badge = SmartStreamRanker.normalizeQualityBadge(cand)
                                Surface(
                                    onClick = { onSelectCandidate(idx) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isSelected) Color(0xFF1B202A) else Color(0xFF15181F),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(
                                            width = if (isSelected) 1.2.dp else 0.dp,
                                            color = if (isSelected) accent.copy(alpha = 0.65f) else Color.Transparent,
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = "${cand.sourceName} · ${cand.language}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (cand.title.isNotBlank() && !cand.title.equals(cand.sourceName, true)) {
                                                Text(
                                                    text = cand.title,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = TextSecondaryDark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = if (isSelected) accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f)
                                        ) {
                                            Text(
                                                text = badge,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (isSelected) accent else Color.White.copy(alpha = 0.85f),
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // "Look in other sources" card
                            item {
                                Surface(
                                    onClick = onLookInOtherSources,
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF15181F),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("player_look_other_sources")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Look in other sources",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "Search all installed add-ons for more streams",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondaryDark
                                        )
                                    }
                                }
                            }
                        }

                        PlayerDrawerTab.SUBTITLES -> {
                            item {
                                Text(
                                    text = "Subtitles & Captions",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            item {
                                val offSelected = state.subtitleTracks.none { it.selected }
                                DrawerSelectionRow(
                                    title = "Off",
                                    selected = offSelected,
                                    accent = accent,
                                    onClick = { onSelectSubtitleTrack(null) }
                                )
                            }
                            items(state.subtitleTracks) { sub ->
                                DrawerSelectionRow(
                                    title = sub.label,
                                    selected = sub.selected,
                                    accent = accent,
                                    onClick = { onSelectSubtitleTrack(sub) }
                                )
                            }
                            item {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Subtitle size: ${(subtitleFontScale * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                                Slider(
                                    value = subtitleFontScale,
                                    onValueChange = onChangeSubtitleScale,
                                    valueRange = 0.75f..1.6f,
                                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                                )
                            }
                        }

                        PlayerDrawerTab.AUDIO -> {
                            // 0. Preferred Audio Priority Sequence Card (Preferred Audio > English > Original) + 1-tap Cycle
                            item {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = Color(0xFF161A22),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Audio Switching Sequence",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondaryDark
                                        )
                                        Text(
                                            text = audioPref.shortChainLabel(),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = accent
                                        )
                                        Surface(
                                            onClick = onCycleAudioSequence,
                                            shape = RoundedCornerShape(50),
                                            color = accent,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("player_cycle_audio_sequence_btn")
                                        ) {
                                            Box(
                                                modifier = Modifier.padding(vertical = 9.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "Switch Next Track in Sequence",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = onAccent
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // 1. Embedded Active Stream Audio Tracks FIRST for immediate 1-tap track switching
                            item {
                                Text(
                                    text = "Active Stream Audio Tracks",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            if (state.audioTracks.isEmpty()) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = Color(0xFF15181F),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Default stream audio (${request.candidates.getOrNull(state.activeCandidateIndex)?.language ?: PreferredAudioOption.fromCode(preferredAudioLanguage).label})",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            modifier = Modifier.padding(16.dp)
                                        )
                                    }
                                }
                            } else {
                                items(state.audioTracks) { track ->
                                    DrawerSelectionRow(
                                        title = track.label,
                                        selected = track.selected,
                                        accent = accent,
                                        onClick = { onSelectAudioTrack(track) }
                                    )
                                }
                            }

                            // 2. Alternate Audio Language Sources (for switching dubs across streams in 1 tap)
                            val altLangSources = request.candidates.mapIndexedNotNull { idx, cand ->
                                if (idx != state.activeCandidateIndex && cand.language.isNotBlank()) {
                                    idx to cand
                                } else null
                            }.distinctBy { (_, cand) -> "${cand.language.lowercase()}_${cand.sourceName.lowercase()}" }

                            if (altLangSources.isNotEmpty()) {
                                item {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Switch Audio via Alternate Source",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = TextSecondaryDark
                                    )
                                }
                                items(altLangSources.take(8), key = { (idx, cand) -> "alt_audio_${idx}_${cand.id}" }) { (idx, cand) ->
                                    val badge = SmartStreamRanker.normalizeQualityBadge(cand)
                                    DrawerSelectionRow(
                                        title = "${cand.language} · ${cand.sourceName} ($badge)",
                                        selected = false,
                                        accent = accent,
                                        onClick = { onSelectCandidate(idx) }
                                    )
                                }
                            }

                            // 3. Global Default Preferred Audio Language
                            item {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Default Preferred Audio Language",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            item {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    PreferredAudioOption.entries.forEach { opt ->
                                        val selected = preferredAudioLanguage.equals(opt.code, ignoreCase = true)
                                        Surface(
                                            onClick = { onChangePreferredAudio(opt.code) },
                                            shape = RoundedCornerShape(50),
                                            color = if (selected) accent else Color(0xFF1A1E26)
                                        ) {
                                            Text(
                                                text = opt.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) onAccent else Color.White,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        PlayerDrawerTab.MORE -> {
                            item {
                                Text(
                                    text = "Playback Speed",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            item {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                        val selected = state.playbackSpeed == spd
                                        Surface(
                                            onClick = { onSelectSpeed(spd) },
                                            shape = RoundedCornerShape(50),
                                            color = if (selected) accent else Color(0xFF1A1E26)
                                        ) {
                                            Text(
                                                text = "${spd}x",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) onAccent else Color.White,
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Aspect Ratio",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AspectMode.entries.forEach { mode ->
                                        val selected = state.aspectMode == mode
                                        Surface(
                                            onClick = { onSelectAspect(mode) },
                                            shape = RoundedCornerShape(14.dp),
                                            color = if (selected) accent else Color(0xFF1A1E26),
                                            modifier = Modifier.weight(1f).height(42.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = mode.label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) onAccent else Color.White
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = if (sleepRemainingSec > 0L) "Sleep Timer (${(sleepRemainingSec + 59) / 60}m left)" else "Sleep Timer",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = TextSecondaryDark
                                )
                            }
                            item {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(0L to "Off", 15L to "15m", 30L to "30m", 45L to "45m", 60L to "60m").forEach { (mins, label) ->
                                        val selected = if (mins == 0L) sleepRemainingSec == 0L else sleepRemainingSec in ((mins - 1) * 60 + 1)..(mins * 60)
                                        Surface(
                                            onClick = { onSelectSleepMinutes(mins) },
                                            shape = RoundedCornerShape(50),
                                            color = if (selected) accent else Color(0xFF1A1E26)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = if (selected) onAccent else Color.White,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerSelectionRow(
    title: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF15181F),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) accent.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) accent else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "Selected",
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
