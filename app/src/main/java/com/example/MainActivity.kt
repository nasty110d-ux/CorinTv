package com.example

import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.core.data.firebase.CorinCloudRepository
import com.example.core.data.local.CorinDatabase
import com.example.core.data.local.CorinPreferences
import com.example.core.data.local.DownloadExpiryWorker
import com.example.core.data.local.LocalGuestStore
import com.example.core.data.local.OfflineDownloadManager
import com.example.core.data.local.PreferencesManager
import com.example.core.model.SourceType
import com.example.core.sources.ExtensionMarketEngine
import com.example.core.sources.IptvM3uParser
import com.example.core.sources.MediaCatalogRepository
import com.example.core.sources.NuvioJsRunner
import com.example.core.sources.StremioAddonClient
import com.example.core.sources.WiderProvidersEngine
import com.example.ui.CorinViewModel
import com.example.ui.UiState
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.isFirebaseInitialized
import com.example.ui.auth.onGoogleSignInClicked
import com.example.ui.auth.signOutFromCorinTv
import com.example.ui.detail.DetailScreen
import com.example.ui.discover.ExploreScreen
import com.example.ui.discover.SearchScreen
import com.example.ui.downloads.DownloadsScreen
import com.example.ui.home.HomeScreen
import com.example.ui.hub.ExtensionCategoryTab
import com.example.ui.hub.ExtensionsHubScreen
import com.example.ui.hub.HubScreen
import com.example.ui.library.LibraryScreen
import com.example.ui.livetv.FreeCountriesScreen
import com.example.ui.livetv.LiveTvSpaceScreen
import com.example.ui.player.CinemaPlayerScreen
import com.example.ui.profiles.ProfileAvatarTile
import com.example.ui.profiles.ProfilesScreen
import com.example.ui.theme.CorinTvTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private var isInPipModeState by mutableStateOf(false)
    private var isPlayerPlayingForPip = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureBoundedCoilLoader()
        DownloadExpiryWorker.schedulePeriodicSweep(this)
        setContent {
            CorinAppRoot(
                isInPipMode = isInPipModeState,
                onPlayingStateChanged = { activeAndPlaying ->
                    isPlayerPlayingForPip = activeAndPlaying
                },
                onEnterPip = { enterCorinPipMode() }
            )
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isPlayerPlayingForPip) {
            enterCorinPipMode()
        }
    }

    private fun configureBoundedCoilLoader() {
        val appCtx = applicationContext
        Coil.setImageLoader {
            ImageLoader.Builder(appCtx)
                .memoryCache {
                    MemoryCache.Builder(appCtx)
                        .maxSizePercent(0.20)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(appCtx.cacheDir, "corin_image_cache"))
                        .maxSizeBytes(50L * 1024L * 1024L)
                        .build()
                }
                .crossfade(true)
                .build()
        }
    }

    private fun enterCorinPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val builder = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    builder.setAutoEnterEnabled(true)
                }
                enterPictureInPictureMode(builder.build())
            }
        }
    }
}

private enum class CorinTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
    EXPLORE("Explore", Icons.Rounded.Explore, Icons.Outlined.Explore, "nav_explore"),
    LIVETV("Live TV", Icons.Rounded.LiveTv, Icons.Outlined.LiveTv, "nav_livetv"),
    SEARCH("Search", Icons.Rounded.Search, Icons.Outlined.Search, "nav_search"),
    LIBRARY("Library", Icons.Rounded.Bookmark, Icons.Outlined.BookmarkBorder, "nav_library"),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

private enum class FullScreenOverlay {
    NONE,
    PROFILES,
    FREE_COUNTRIES,
    DOWNLOADS,
    EXTENSIONS
}

@Composable
private fun CorinAppRoot(
    isInPipMode: Boolean,
    onPlayingStateChanged: (Boolean) -> Unit,
    onEnterPip: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferencesManager = remember(context) { PreferencesManager(context.applicationContext) }
    val rootPrefs by preferencesManager.preferencesFlow.collectAsStateWithLifecycle(initialValue = CorinPreferences())

    val isFirebaseReady = remember(context) { isFirebaseInitialized(context) }
    var currentUser by remember {
        mutableStateOf(if (isFirebaseReady) runCatching { Firebase.auth.currentUser }.getOrNull() else null)
    }

    DisposableEffect(isFirebaseReady) {
        if (!isFirebaseReady) {
            onDispose {}
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
            }
            Firebase.auth.addAuthStateListener(listener)
            onDispose { Firebase.auth.removeAuthStateListener(listener) }
        }
    }

    var showFlashSplash by remember { mutableStateOf(!CorinColdSplashTracker.hasShown) }
    LaunchedEffect(Unit) {
        if (showFlashSplash) {
            delay(750L)
            CorinColdSplashTracker.hasShown = true
            showFlashSplash = false
        }
    }

    val user = currentUser
    Box(modifier = Modifier.fillMaxSize()) {
        when {
            user != null && isFirebaseReady -> {
                key("cloud_${user.uid}") {
                    CorinMainShell(
                        isGuestMode = false,
                        currentUserId = user.uid,
                        userEmail = user.email.orEmpty(),
                        preferencesManager = preferencesManager,
                        isInPipMode = isInPipMode,
                        onPlayingStateChanged = onPlayingStateChanged,
                        onExitSession = {
                            scope.launch { preferencesManager.setGuestMode(false) }
                        },
                        onEnterPip = onEnterPip
                    )
                }
            }

            rootPrefs.guestModeActive || !isFirebaseReady -> {
                key("guest_local_vault") {
                    CorinMainShell(
                        isGuestMode = true,
                        currentUserId = "guest_local",
                        userEmail = "",
                        preferencesManager = preferencesManager,
                        isInPipMode = isInPipMode,
                        onPlayingStateChanged = onPlayingStateChanged,
                        onExitSession = {
                            scope.launch { preferencesManager.setGuestMode(false) }
                        },
                        onEnterPip = onEnterPip
                    )
                }
            }

            else -> {
                CorinTvTheme(
                    darkTheme = rootPrefs.darkTheme,
                    accentPreset = rootPrefs.accentPreset
                ) {
                    AuthScreen(
                        onAuthSuccess = {
                            scope.launch { preferencesManager.setGuestMode(false) }
                            currentUser = if (isFirebaseReady) runCatching { Firebase.auth.currentUser }.getOrNull() else null
                        },
                        onContinueAsGuest = {
                            scope.launch { preferencesManager.setGuestMode(true) }
                        }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showFlashSplash && !isInPipMode,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(420, easing = FastOutSlowInEasing)),
            modifier = Modifier.fillMaxSize()
        ) {
            CorinTvTheme(darkTheme = true, accentPreset = rootPrefs.accentPreset) {
                CorinSplashOverlay()
            }
        }
    }
}

private object CorinColdSplashTracker {
    var hasShown: Boolean = false
}

@Composable
private fun CorinSplashOverlay() {
    var animateIn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { animateIn = true }

    val bgScale by animateFloatAsState(
        targetValue = if (animateIn) 1.0f else 1.04f,
        animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
        label = "splash_bg_zoom"
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (animateIn) 1.0f else 0.0f,
        animationSpec = tween(durationMillis = 360),
        label = "splash_content_alpha"
    )

    val obsidianDark = Color(0xFF08060A)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(obsidianDark)
            .testTag("corin_splash_overlay")
    ) {
        Image(
            painter = painterResource(id = R.drawable.corintv_user_flash_splash),
            contentDescription = "CorinTv starting flash wallpaper",
            modifier = Modifier
                .fillMaxSize()
                .scale(bgScale)
                .alpha(contentAlpha),
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
private fun CorinMainShell(
    isGuestMode: Boolean,
    currentUserId: String,
    userEmail: String,
    preferencesManager: PreferencesManager,
    isInPipMode: Boolean,
    onPlayingStateChanged: (Boolean) -> Unit,
    onExitSession: () -> Unit,
    onEnterPip: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val allowLegacyHttpRef = remember { AtomicBoolean(false) }

    val viewModel: CorinViewModel = viewModel(
        key = if (isGuestMode) "guest_vm" else "cloud_vm_$currentUserId",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val localDb = CorinDatabase.getInstance(app)
                val userStore = if (isGuestMode) {
                    LocalGuestStore(localDb.guestVaultDao())
                } else {
                    val databaseId = app.getString(R.string.firestore_database_id)
                    val db = FirebaseFirestore.getInstance(databaseId)
                    CorinCloudRepository(db)
                }
                val legacyProvider: () -> Boolean = { allowLegacyHttpRef.get() }
                val runner = NuvioJsRunner(app, allowLegacyHttpProvider = legacyProvider).also { it.warmUp() }
                CorinViewModel(
                    currentUserId = currentUserId,
                    cloudRepo = userStore,
                    catalogRepo = MediaCatalogRepository(
                        stremio = StremioAddonClient(allowLegacyHttpProvider = legacyProvider),
                        iptvParser = IptvM3uParser(allowLegacyHttpProvider = legacyProvider),
                        widerProviders = WiderProvidersEngine(allowLegacyHttpProvider = legacyProvider),
                        nuvioRunner = runner
                    ),
                    downloadManager = OfflineDownloadManager(
                        context = app,
                        dao = localDb.offlineDownloadDao(),
                        allowLegacyHttpProvider = legacyProvider
                    ),
                    preferencesManager = preferencesManager
                )
            }
        }
    )

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    LaunchedEffect(preferences.allowLegacyHttpSources) {
        allowLegacyHttpRef.set(preferences.allowLegacyHttpSources)
    }
    val profilesState by viewModel.profilesState.collectAsStateWithLifecycle()
    val watchlistState by viewModel.watchlistState.collectAsStateWithLifecycle()
    val progressState by viewModel.progressState.collectAsStateWithLifecycle()
    val sourcesState by viewModel.sourcesState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloadsState.collectAsStateWithLifecycle()
    val pausedProviders by viewModel.pausedProviders.collectAsStateWithLifecycle()
    val homeState by viewModel.homeState.collectAsStateWithLifecycle()
    val activeHomeProvider by viewModel.activeHomeProvider.collectAsStateWithLifecycle()
    val exploreFilter by viewModel.exploreFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchCategory by viewModel.searchCategory.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val liveChannels by viewModel.liveChannels.collectAsStateWithLifecycle()
    val isLoadingLiveTv by viewModel.isLoadingLiveTv.collectAsStateWithLifecycle()
    val detailState by viewModel.detailState.collectAsStateWithLifecycle()
    val activePlayer by viewModel.activePlayer.collectAsStateWithLifecycle()
    val activeSkipIntervals by viewModel.activeSkipIntervals.collectAsStateWithLifecycle()
    val sourceHealth by viewModel.sourceHealthMap.collectAsStateWithLifecycle()
    val isCheckingHealth by viewModel.isCheckingHealth.collectAsStateWithLifecycle()
    val inspectedRepo by viewModel.inspectedRepo.collectAsStateWithLifecycle()
    val isInspectingRepo by viewModel.isInspectingRepo.collectAsStateWithLifecycle()
    val marketSnapshot by viewModel.marketSnapshot.collectAsStateWithLifecycle()
    val isLoadingMarket by viewModel.isLoadingMarket.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val profiles = (profilesState as? UiState.Success)?.data.orEmpty()
    val activeProfile = profiles.firstOrNull { it.id == preferences.activeProfileId } ?: profiles.firstOrNull()
    val allWatchlist = (watchlistState as? UiState.Success)?.data.orEmpty()
    val profileWatchlist = allWatchlist.filter { it.profileId == preferences.activeProfileId || activeProfile == null }
    val allProgress = (progressState as? UiState.Success)?.data.orEmpty()
    val profileProgress = allProgress.filter { it.profileId == preferences.activeProfileId || activeProfile == null }
    val sources = (sourcesState as? UiState.Success)?.data.orEmpty()
    val hasCatalogSources = remember(sources) {
        sources.any {
            it.enabled && (
                it.id == ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_ID ||
                    it.url.equals(ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_URL, ignoreCase = true) ||
                    SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW ||
                    (SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON &&
                        !it.url.contains("opensubtitles", ignoreCase = true))
                )
        }
    }
    val downloadedMediaIds = remember(downloads) {
        downloads.filter { it.status == "COMPLETED" }.map { it.mediaId }.toSet()
    }

    var currentTab by remember { mutableStateOf(CorinTab.HOME) }
    var activeOverlay by remember { mutableStateOf(FullScreenOverlay.NONE) }
    var extensionsInitialTab by remember { mutableStateOf(ExtensionCategoryTab.ALL) }

    // Ensure auto-PiP flag clears immediately whenever player closes
    LaunchedEffect(activePlayer) {
        if (activePlayer == null) {
            onPlayingStateChanged(false)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    // Zero-permission SAF pickers for Local Video, Local Audio/Music, and Local M3U
    val localVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "Local Video"
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) displayName = c.getString(0) ?: displayName
                }
            }
            val mime = context.contentResolver.getType(uri).orEmpty()
            val isAudio = mime.startsWith("audio/") ||
                displayName.endsWith(".mp3", true) ||
                displayName.endsWith(".flac", true) ||
                displayName.endsWith(".m4a", true) ||
                displayName.endsWith(".wav", true)
            viewModel.launchLocalVideo(uri, displayName, isAudioOnly = isAudio)
        }
    }

    val localAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "Local Music"
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) displayName = c.getString(0) ?: displayName
                }
            }
            viewModel.launchLocalVideo(uri, displayName, isAudioOnly = true)
        }
    }

    val localM3uPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            var displayName = "Local Playlist.m3u"
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) displayName = c.getString(0) ?: displayName
                }
            }
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull().orEmpty()
            if (text.isNotBlank()) {
                viewModel.importLocalM3uPlaylist(displayName, text)
            }
        }
    }

    CorinTvTheme(
        darkTheme = preferences.darkTheme,
        accentPreset = preferences.accentPreset
    ) {
        val playerRequest = activePlayer
        val activeDetail = detailState

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                playerRequest != null -> {
                    CinemaPlayerScreen(
                        request = playerRequest,
                        skipIntervals = activeSkipIntervals,
                        autoSkipIntro = preferences.autoSkipIntro,
                        autoNextEpisode = preferences.autoNextEpisode,
                        subtitleFontScale = preferences.subtitleFontScale,
                        resolutionOrder = preferences.resolutionOrder,
                        preferredAudioLanguage = preferences.preferredAudioLanguage,
                        isInPipMode = isInPipMode,
                        onProbeCandidate = { cand -> viewModel.probeCandidateReachability(cand) },
                        onChangeResolutionOrder = { viewModel.setResolutionOrder(it) },
                        onChangePreferredAudio = { viewModel.setPreferredAudioLanguage(it) },
                        onChangeSubtitleScale = { viewModel.setSubtitleScale(it) },
                        onLookInOtherSources = { viewModel.lookInOtherSourcesForPlayer(it) },
                        onSaveProgress = { req, pos, dur, stream ->
                            viewModel.savePlaybackProgress(req, pos, dur, stream)
                        },
                        onSelectEpisode = { req, ep ->
                            viewModel.playEpisodeFromPlayer(req, ep)
                        },
                        onEnterPip = onEnterPip,
                        onPlayingStateChanged = onPlayingStateChanged,
                        onBack = {
                            onPlayingStateChanged(false)
                            viewModel.closePlayer()
                        }
                    )
                }

                activeDetail != null -> {
                    val matchingWatch = profileWatchlist.firstOrNull { it.mediaId == activeDetail.media.id }
                    val offlineMatch = downloads.firstOrNull {
                        it.mediaId == activeDetail.media.id && it.status == "COMPLETED"
                    }
                    DetailScreen(
                        state = activeDetail,
                        existingWatchlistItem = matchingWatch,
                        customCollections = preferences.customCollections,
                        isDownloadedOffline = offlineMatch != null,
                        resolutionOrder = preferences.resolutionOrder,
                        preferredAudioLanguage = preferences.preferredAudioLanguage,
                        onBack = { viewModel.closeDetail() },
                        onSelectEpisode = { viewModel.selectEpisodeInDetail(it) },
                        onPlayStream = { media, ep, candidates ->
                            val matchingProg = profileProgress.firstOrNull { it.mediaId == media.id }
                            val resumeMs = if (matchingProg != null && !matchingProg.completed) matchingProg.positionMs else 0L
                            viewModel.launchPlayer(media, ep, candidates, resumeMs, preserveExactOrder = true)
                        },
                        onPlayOffline = {
                            offlineMatch?.let { viewModel.launchFromOfflineDownload(it) }
                        },
                        onPlayCustomUrl = { media, ep, url ->
                            viewModel.playCustomStreamForDetail(media, ep, url)
                        },
                        onDownloadStream = { media, ep, candidate ->
                            viewModel.enqueueOfflineDownload(media, ep, candidate)
                        },
                        onToggleResolutionOrder = { viewModel.setResolutionOrder(it) },
                        onChangePreferredAudio = { viewModel.setPreferredAudioLanguage(it) },
                        onSaveToWatchlist = { media, status, fav, watched ->
                            viewModel.saveToWatchlist(media, status, fav, watched)
                        },
                        onRemoveFromWatchlist = { viewModel.removeFromWatchlist(it) },
                        onToggleCollection = { col, id -> viewModel.toggleMediaInCollection(col, id) },
                        onCreateCollection = { viewModel.createCustomCollection(it) },
                        onRetryResolveStreams = { viewModel.retryStreamsInDetail() },
                        onOpenProviders = {
                            viewModel.closeDetail()
                            extensionsInitialTab = ExtensionCategoryTab.ALL
                            activeOverlay = FullScreenOverlay.EXTENSIONS
                        }
                    )
                }

                activeOverlay == FullScreenOverlay.PROFILES -> {
                    ProfilesScreen(
                        profiles = profiles,
                        activeProfileId = preferences.activeProfileId,
                        onSelectProfile = { viewModel.selectProfile(it) },
                        onCreateProfile = { name, avatar, kids, pin, autoDel ->
                            viewModel.createProfile(name, avatar, kids, pin, autoDel)
                        },
                        onDeleteProfile = { viewModel.deleteProfile(it) },
                        onBack = { activeOverlay = FullScreenOverlay.NONE }
                    )
                }

                activeOverlay == FullScreenOverlay.FREE_COUNTRIES -> {
                    FreeCountriesScreen(
                        existingSources = sources,
                        onToggleCountry = { viewModel.toggleCountryPlaylist(it) },
                        onBack = { activeOverlay = FullScreenOverlay.NONE }
                    )
                }

                activeOverlay == FullScreenOverlay.DOWNLOADS -> {
                    DownloadsScreen(
                        downloads = downloads,
                        autoDeleteHours = activeProfile?.autoDeleteHours ?: 48L,
                        resolutionOrder = preferences.resolutionOrder,
                        onPlayOffline = { viewModel.launchFromOfflineDownload(it) },
                        onRetryDownload = { viewModel.retryOfflineDownload(it) },
                        onCancelDownload = { viewModel.cancelOfflineDownload(it) },
                        onDeleteDownload = { viewModel.deleteOfflineDownload(it) },
                        onChangeAutoDeleteHours = { viewModel.updateAutoDeleteHours(it) },
                        onRunExpirySweep = { viewModel.runExpirySweepNow() },
                        onBack = { activeOverlay = FullScreenOverlay.NONE }
                    )
                }

                activeOverlay == FullScreenOverlay.EXTENSIONS -> {
                    ExtensionsHubScreen(
                        sources = sources,
                        marketSnapshot = marketSnapshot,
                        isLoadingMarket = isLoadingMarket,
                        sourceHealthMap = sourceHealth,
                        isCheckingHealth = isCheckingHealth,
                        autoUpdateExtensions = preferences.autoUpdateExtensions,
                        allowLegacyHttpSources = preferences.allowLegacyHttpSources,
                        pausedProviders = pausedProviders,
                        inspectedRepo = inspectedRepo,
                        isInspectingRepo = isInspectingRepo,
                        initialTab = extensionsInitialTab,
                        onToggleOfficialAllInOne = { viewModel.toggleOfficialAllInOne() },
                        onInstallMarketExtension = { viewModel.installMarketExtension(it) },
                        onUninstallMarketExtension = { viewModel.uninstallMarketExtension(it) },
                        onInstallAllSubProviders = { viewModel.installAllRepoSubProviders(it) },
                        onUninstallAllSubProviders = { viewModel.uninstallAllRepoSubProviders(it) },
                        onImportSmartLink = { url, name -> viewModel.importSmartLink(url, name) },
                        onToggleSource = { id, en -> viewModel.toggleSource(id, en) },
                        onEnableAllSources = { viewModel.enableAllSources() },
                        onDisableAllSources = { viewModel.disableAllSources() },
                        onDeleteSource = { viewModel.deleteSource(it) },
                        onInspectRepo = { viewModel.inspectRepoSource(it) },
                        onDismissInspectedRepo = { viewModel.dismissInspectedRepo() },
                        onProbeSourceHealth = { viewModel.probeSourceHealth(it) },
                        onProbeAllHealth = { viewModel.probeAllSourcesHealth() },
                        onCheckForUpdates = { viewModel.refreshAllExtensions() },
                        onSetAutoUpdateExtensions = { viewModel.setAutoUpdateExtensions(it) },
                        onSetAllowLegacyHttpSources = { viewModel.setAllowLegacyHttpSources(it) },
                        onResetPausedProviders = { viewModel.resetPausedProviders() },
                        onOpenFreeCountries = { activeOverlay = FullScreenOverlay.FREE_COUNTRIES },
                        onOpenLocalVideoPicker = { localVideoPicker.launch(arrayOf("video/*")) },
                        onOpenLocalAudioPicker = { localAudioPicker.launch(arrayOf("audio/*")) },
                        onBack = { activeOverlay = FullScreenOverlay.NONE }
                    )
                }

                else -> {
                    LaunchedEffect(preferences.liveTvSpaceEnabled) {
                        if (!preferences.liveTvSpaceEnabled && currentTab == CorinTab.LIVETV) {
                            currentTab = CorinTab.HOME
                        }
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useSideRail = maxWidth >= 600.dp

                        Row(modifier = Modifier.fillMaxSize()) {
                            if (useSideRail) {
                                StreamLahSideRail(
                                    currentTab = currentTab,
                                    showLiveTv = preferences.liveTvSpaceEnabled,
                                    activeProfileAvatarKey = activeProfile?.avatarKey ?: "cyan_bot",
                                    kidsMode = activeProfile?.kidsMode ?: false,
                                    onSelectTab = { currentTab = it },
                                    onOpenProfiles = { activeOverlay = FullScreenOverlay.PROFILES }
                                )
                            }

                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                AnimatedContent(
                                    targetState = currentTab,
                                    transitionSpec = {
                                        fadeIn(tween(200)) togetherWith fadeOut(tween(150))
                                    },
                                    label = "corinTabTransition"
                                ) { tab ->
                                    when (tab) {
                                        CorinTab.HOME -> HomeScreen(
                                            homeState = homeState,
                                            activeProfile = activeProfile,
                                            activeProvider = activeHomeProvider,
                                            sources = sources,
                                            progressItems = profileProgress,
                                            liveChannels = liveChannels,
                                            downloadedMediaIds = downloadedMediaIds,
                                            showAiringCalendar = preferences.airingCalendarEnabled,
                                            showLiveTvStrip = preferences.liveTvSpaceEnabled,
                                            onSelectProvider = { viewModel.selectHomeProvider(it) },
                                            onRefresh = { viewModel.refreshHome(forceRefresh = true) },
                                            onOpenMedia = { viewModel.openMediaDetail(it) },
                                            onPlayNow = { viewModel.playMediaOrOpenDetail(it) },
                                            onResumeProgress = { viewModel.launchFromProgress(it) },
                                            onDismissProgress = { viewModel.removeProgressItem(it) },
                                            onClearAllProgress = { viewModel.clearAllWatchProgress() },
                                            onOpenSearch = { currentTab = CorinTab.SEARCH },
                                            onOpenCategory = { type ->
                                                viewModel.updateSearchCategory(type)
                                                currentTab = CorinTab.SEARCH
                                            },
                                            onOpenLiveTv = { currentTab = CorinTab.LIVETV },
                                            onPlayLiveChannel = { viewModel.launchLiveChannel(it) },
                                            onOpenLocalMedia = { localVideoPicker.launch(arrayOf("video/*", "audio/*")) },
                                            onOpenProfiles = { activeOverlay = FullScreenOverlay.PROFILES },
                                            onOpenExtensions = {
                                                extensionsInitialTab = ExtensionCategoryTab.ALL
                                                activeOverlay = FullScreenOverlay.EXTENSIONS
                                            }
                                        )

                                        CorinTab.EXPLORE -> ExploreScreen(
                                            homeState = homeState,
                                            filter = exploreFilter,
                                            hasCatalogSources = hasCatalogSources,
                                            onUpdateFilter = { viewModel.updateExploreFilter(it) },
                                            onClearFilters = { viewModel.clearExploreFilters() },
                                            onOpenMedia = { viewModel.openMediaDetail(it) },
                                            onPlayNow = { viewModel.playMediaOrOpenDetail(it) },
                                            onOpenSearchWithType = { type ->
                                                viewModel.updateSearchCategory(type)
                                                currentTab = CorinTab.SEARCH
                                            },
                                            onOpenExtensions = {
                                                extensionsInitialTab = ExtensionCategoryTab.STREMIO
                                                activeOverlay = FullScreenOverlay.EXTENSIONS
                                            }
                                        )

                                        CorinTab.LIVETV -> LiveTvSpaceScreen(
                                            channels = liveChannels,
                                            isLoading = isLoadingLiveTv,
                                            onPlayChannel = { viewModel.launchLiveChannel(it) },
                                            onOpenFreeCountries = { activeOverlay = FullScreenOverlay.FREE_COUNTRIES },
                                            onRefresh = { viewModel.refreshLiveChannels() },
                                            onAddM3uPlaylist = { url, name -> viewModel.importSmartLink(url, name) },
                                            onImportLocalM3u = { localM3uPicker.launch(arrayOf("*/*")) }
                                        )

                                        CorinTab.SEARCH -> SearchScreen(
                                            query = searchQuery,
                                            selectedCategory = searchCategory,
                                            recentSearches = preferences.recentSearches,
                                            resultsState = searchResults,
                                            hasCatalogSources = hasCatalogSources,
                                            onQueryChange = { viewModel.updateSearchQuery(it) },
                                            onClearRecentSearches = { viewModel.clearRecentSearches() },
                                            onCategoryChange = { viewModel.updateSearchCategory(it) },
                                            onOpenMedia = { media ->
                                                if (media.type == com.example.core.model.MediaType.LIVETV &&
                                                    !media.directStreamUrl.isNullOrBlank()
                                                ) {
                                                    viewModel.playMediaOrOpenDetail(media)
                                                } else {
                                                    viewModel.openMediaDetail(media)
                                                }
                                            },
                                            onOpenMediaFromProvider = { media, sourceName ->
                                                if (media.type == com.example.core.model.MediaType.LIVETV &&
                                                    !media.directStreamUrl.isNullOrBlank()
                                                ) {
                                                    viewModel.playMediaOrOpenDetail(media)
                                                } else {
                                                    viewModel.openMediaDetail(media, preferredSourceFilter = sourceName)
                                                }
                                            },
                                            onStreamFromProvider = { media, sourceName ->
                                                viewModel.streamFromSearchProvider(media, sourceName)
                                            },
                                            onDownloadFromProvider = { media, sourceName ->
                                                viewModel.downloadFromSearchProvider(media, sourceName)
                                            },
                                            onRetrySearch = { viewModel.retrySearch() },
                                            onOpenExtensions = {
                                                extensionsInitialTab = ExtensionCategoryTab.ALL
                                                activeOverlay = FullScreenOverlay.EXTENSIONS
                                            }
                                        )

                                        CorinTab.LIBRARY -> LibraryScreen(
                                            watchlist = profileWatchlist,
                                            downloadsCount = downloads.size,
                                            customCollections = preferences.customCollections,
                                            onOpenMedia = { viewModel.openMediaDetail(it) },
                                            onRemoveWatchlistItem = { viewModel.removeFromWatchlist(it) },
                                            onCreateCollection = { viewModel.createCustomCollection(it) },
                                            onDeleteCollection = { viewModel.deleteCustomCollection(it) },
                                            onOpenDownloads = { activeOverlay = FullScreenOverlay.DOWNLOADS }
                                        )

                                        CorinTab.SETTINGS -> HubScreen(
                                            isGuestMode = isGuestMode,
                                            userEmail = userEmail,
                                            activeProfile = activeProfile,
                                            preferences = preferences,
                                            sources = sources,
                                            downloadsCount = downloads.size,
                                            onOpenProfiles = { activeOverlay = FullScreenOverlay.PROFILES },
                                            onUpgradeGuestToGoogle = {
                                                onGoogleSignInClicked(
                                                    context = context,
                                                    credentialManager = credentialManager,
                                                    onAuthSuccess = {
                                                        scope.launch { preferencesManager.setGuestMode(false) }
                                                    },
                                                    onAuthError = { msg ->
                                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                                    },
                                                    scope = scope
                                                )
                                            },
                                            onSignOut = {
                                                if (isGuestMode) {
                                                    onExitSession()
                                                } else {
                                                    signOutFromCorinTv(credentialManager, scope) {
                                                        onExitSession()
                                                    }
                                                }
                                            },
                                            onOpenExtensions = { tabChoice ->
                                                extensionsInitialTab = tabChoice
                                                activeOverlay = FullScreenOverlay.EXTENSIONS
                                            },
                                            onOpenLocalVideoPicker = { localVideoPicker.launch(arrayOf("video/*")) },
                                            onOpenLocalAudioPicker = { localAudioPicker.launch(arrayOf("audio/*")) },
                                            onImportLocalM3u = { localM3uPicker.launch(arrayOf("*/*")) },
                                            onOpenFreeCountries = { activeOverlay = FullScreenOverlay.FREE_COUNTRIES },
                                            onOpenLiveTv = { currentTab = CorinTab.LIVETV },
                                            onOpenDownloads = { activeOverlay = FullScreenOverlay.DOWNLOADS },
                                            onClearAllWatchProgress = { viewModel.clearAllWatchProgress() },
                                            onSetDarkTheme = { viewModel.setDarkTheme(it) },
                                            onSetAccentPreset = { viewModel.setAccentPreset(it) },
                                            onSetLiveTvSpace = { viewModel.setLiveTvSpaceEnabled(it) },
                                            onSetAutoNext = { viewModel.setAutoNextEpisode(it) },
                                            onSetAutoSkipIntro = { viewModel.setAutoSkipIntro(it) },
                                            onSetSubtitleScale = { viewModel.setSubtitleScale(it) },
                                            onSetPreferredAudio = { viewModel.setPreferredAudioLanguage(it) },
                                            onSetResolutionOrder = { viewModel.setResolutionOrder(it) },
                                            onExportBackupJson = { viewModel.exportBackupSummaryJson() }
                                        )
                                    }
                                }

                                if (!useSideRail) {
                                    StreamLahFloatingPillNav(
                                        currentTab = currentTab,
                                        showLiveTv = preferences.liveTvSpaceEnabled,
                                        onSelectTab = { currentTab = it },
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .navigationBarsPadding()
                                            .padding(horizontal = 16.dp, vertical = 14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!isInPipMode) {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 86.dp, start = 16.dp, end = 16.dp)
                )
            }
        }
    }
}

@Composable
private fun StreamLahFloatingPillNav(
    currentTab: CorinTab,
    showLiveTv: Boolean,
    onSelectTab: (CorinTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val pillBg = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
    val pillBorder = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
    val unselectedTint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
    val visibleTabs = remember(showLiveTv) {
        CorinTab.entries.filter { it != CorinTab.LIVETV || showLiveTv }
    }

    Surface(
        shape = RoundedCornerShape(50),
        color = pillBg,
        shadowElevation = 14.dp,
        modifier = modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .height(64.dp)
            .border(1.dp, pillBorder, RoundedCornerShape(50))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            visibleTabs.forEach { tab ->
                val selected = currentTab == tab
                val scale by animateFloatAsState(
                    targetValue = if (selected) 1.06f else 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "navPillScale"
                )
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .scale(scale)
                        .clip(CircleShape)
                        .background(if (selected) accent else Color.Transparent)
                        .clickable { onSelectTab(tab) }
                        .testTag(tab.testTag),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = tab.label,
                        tint = if (selected) onAccent else unselectedTint,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamLahSideRail(
    currentTab: CorinTab,
    showLiveTv: Boolean,
    activeProfileAvatarKey: String,
    kidsMode: Boolean,
    onSelectTab: (CorinTab) -> Unit,
    onOpenProfiles: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val unselectedTint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
    val visibleTabs = remember(showLiveTv) {
        CorinTab.entries.filter { it != CorinTab.LIVETV || showLiveTv }
    }

    Column(
        modifier = Modifier
            .width(76.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ProfileAvatarTile(
            avatarKey = activeProfileAvatarKey,
            kidsMode = kidsMode,
            size = 44.dp,
            cornerRadius = 12.dp,
            borderColor = accent.copy(alpha = 0.6f),
            modifier = Modifier
                .clickable(onClick = onOpenProfiles)
                .testTag("rail_profile_avatar")
        )
        Spacer(modifier = Modifier.height(24.dp))
        visibleTabs.forEach { tab ->
            val selected = currentTab == tab
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (selected) accent else Color.Transparent)
                    .clickable { onSelectTab(tab) }
                    .testTag(tab.testTag),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                    contentDescription = tab.label,
                    tint = if (selected) onAccent else unselectedTint,
                    modifier = Modifier.size(23.dp)
                )
            }
        }
    }
}
