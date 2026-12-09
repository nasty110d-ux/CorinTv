package com.example.ui.home

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.LocalMovies
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TheaterComedy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.core.model.CanonicalMedia
import com.example.core.model.IptvChannel
import com.example.core.model.MediaSourceDoc
import com.example.core.model.MediaType
import com.example.core.model.SourceType
import com.example.core.model.UserProfileDoc
import com.example.core.model.WatchProgressDoc
import com.example.core.sources.HomeCatalogBundle
import com.example.ui.UiState
import com.example.ui.components.CategoryShortcutCard
import com.example.ui.components.HomeLoadingSkeleton
import com.example.ui.components.KeepWatchingCard
import com.example.ui.components.LandscapeMediaCard
import com.example.ui.components.LiveChannelMiniTile
import com.example.ui.components.MediaPosterCard
import com.example.ui.components.SectionHeader
import com.example.ui.profiles.ProfileAvatarTile
import com.example.ui.theme.CategoryAnimeBg
import com.example.ui.theme.CategoryDramaBg
import com.example.ui.theme.CategoryLiveBg
import com.example.ui.theme.CategoryLocalBg
import com.example.ui.theme.CategoryMoviesBg
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.LiveRedBadge
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    homeState: UiState<HomeCatalogBundle>,
    activeProfile: UserProfileDoc?,
    activeProvider: String,
    sources: List<MediaSourceDoc>,
    progressItems: List<WatchProgressDoc>,
    liveChannels: List<IptvChannel>,
    downloadedMediaIds: Set<String>,
    showAiringCalendar: Boolean,
    showLiveTvStrip: Boolean,
    onSelectProvider: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenMedia: (CanonicalMedia) -> Unit,
    onPlayNow: (CanonicalMedia) -> Unit,
    onResumeProgress: (WatchProgressDoc) -> Unit,
    onDismissProgress: (String) -> Unit,
    onClearAllProgress: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCategory: (MediaType) -> Unit,
    onOpenLiveTv: () -> Unit,
    onPlayLiveChannel: (IptvChannel) -> Unit,
    onOpenLocalMedia: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenExtensions: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    val providerChoices = remember(sources) {
        val enabledCatalogs = sources
            .filter {
                it.enabled &&
                    SourceType.fromRaw(it.sourceType) in setOf(
                        SourceType.STREMIO_ADDON,
                        SourceType.REPO_PREVIEW,
                        SourceType.JELLYFIN,
                        SourceType.PLEX
                    ) &&
                    !com.example.core.sources.ExtensionMarketEngine.isParentRepo(it) &&
                    !it.url.contains("opensubtitles", ignoreCase = true)
            }
            .map { it.name }
        (listOf("All Sources") + enabledCatalogs).distinct()
    }

    val listState = rememberLazyListState()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        when (homeState) {
            is UiState.Loading -> {
                item {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        HomeLoadingSkeleton()
                        HomeTopBar(
                            activeProvider = activeProvider,
                            providerChoices = providerChoices,
                            activeProfile = activeProfile,
                            onSelectProvider = onSelectProvider,
                            onOpenSearch = onOpenSearch,
                            onOpenProfiles = onOpenProfiles,
                            onOpenExtensions = onOpenExtensions,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding()
                        )
                    }
                }
            }

            is UiState.Error -> {
                item {
                    HomeTopBar(
                        activeProvider = activeProvider,
                        providerChoices = providerChoices,
                        activeProfile = activeProfile,
                        onSelectProvider = onSelectProvider,
                        onOpenSearch = onOpenSearch,
                        onOpenProfiles = onOpenProfiles,
                        onOpenExtensions = onOpenExtensions,
                        modifier = Modifier.statusBarsPadding()
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(homeState.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = onRefresh,
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                        ) {
                            Text("Retry", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            is UiState.Success -> {
                val bundle = homeState.data
                val hasAnyCatalogContent = bundle.spotlight.isNotEmpty() ||
                    bundle.trendingMovies.isNotEmpty() ||
                    bundle.popularSeries.isNotEmpty() ||
                    bundle.asianDramas.isNotEmpty() ||
                    bundle.trendingAnime.isNotEmpty()

                fun matchesActiveProvider(media: CanonicalMedia): Boolean {
                    if (activeProvider == "All Sources") return true
                    val isCinemetaChoice = activeProvider.contains("cinemeta", ignoreCase = true) ||
                        activeProvider.contains("official", ignoreCase = true)
                    return if (isCinemetaChoice) {
                        media.sourceOrigin.contains("cinemeta", ignoreCase = true) ||
                            media.sourceOrigin.contains("anilist", ignoreCase = true) ||
                            media.sourceOrigin.equals(activeProvider, ignoreCase = true)
                    } else {
                        media.sourceOrigin.equals(activeProvider, ignoreCase = true)
                    }
                }

                val filteredSpotlight = bundle.spotlight.filter(::matchesActiveProvider)
                val filteredMovies = bundle.trendingMovies.filter(::matchesActiveProvider)
                val filteredSeries = bundle.popularSeries.filter(::matchesActiveProvider)
                val filteredDramas = bundle.asianDramas.filter(::matchesActiveProvider)
                val filteredAnime = bundle.trendingAnime.filter(::matchesActiveProvider)
                val hasFilteredContent = filteredSpotlight.isNotEmpty() ||
                    filteredMovies.isNotEmpty() ||
                    filteredSeries.isNotEmpty() ||
                    filteredDramas.isNotEmpty() ||
                    filteredAnime.isNotEmpty()

                // 1. Full-bleed Hero Carousel with decluttered top bar (or clean TopBar + empty state when no catalog source is active)
                item(key = "hero_carousel") {
                    if (filteredSpotlight.isNotEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            val heroParallaxPx = if (listState.firstVisibleItemIndex == 0) {
                                listState.firstVisibleItemScrollOffset * 0.35f
                            } else 0f
                            StreamLahHeroCarousel(
                                items = filteredSpotlight,
                                downloadedMediaIds = downloadedMediaIds,
                                parallaxOffsetPx = heroParallaxPx,
                                onWatchNow = onPlayNow,
                                onOpenDetail = onOpenMedia
                            )
                            HomeTopBar(
                                activeProvider = activeProvider,
                                providerChoices = providerChoices,
                                activeProfile = activeProfile,
                                onSelectProvider = onSelectProvider,
                                onOpenSearch = onOpenSearch,
                                onOpenProfiles = onOpenProfiles,
                                onOpenExtensions = onOpenExtensions,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .statusBarsPadding()
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            HomeTopBar(
                                activeProvider = activeProvider,
                                providerChoices = providerChoices,
                                activeProfile = activeProfile,
                                onSelectProvider = onSelectProvider,
                                onOpenSearch = onOpenSearch,
                                onOpenProfiles = onOpenProfiles,
                                onOpenExtensions = onOpenExtensions
                            )
                            if (!hasAnyCatalogContent || !hasFilteredContent) {
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .testTag("home_no_catalog_card")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(22.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Extension,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(36.dp)
                                        )
                                        Text(
                                            text = if (activeProvider != "All Sources" && hasAnyCatalogContent) {
                                                "No live feed from $activeProvider"
                                            } else {
                                                "Nothing turned on yet"
                                            },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (activeProvider != "All Sources" && hasAnyCatalogContent) {
                                                "Retry fetching real-time titles from $activeProvider or switch back to All Sources."
                                            } else {
                                                "Open the Extension Market to turn on CorinTv Official or add a source for movies, shows, and anime."
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            if (activeProvider != "All Sources") {
                                                Button(
                                                    onClick = onRefresh,
                                                    shape = RoundedCornerShape(50),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = accent,
                                                        contentColor = onAccent
                                                    )
                                                ) {
                                                    Text("Retry", fontWeight = FontWeight.Bold)
                                                }
                                                Button(
                                                    onClick = { onSelectProvider("All Sources") },
                                                    shape = RoundedCornerShape(50),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = ObsidianSurfaceElevated,
                                                        contentColor = Color.White
                                                    )
                                                ) {
                                                    Text("All Sources", fontWeight = FontWeight.Bold)
                                                }
                                            } else {
                                                Button(
                                                    onClick = onOpenExtensions,
                                                    shape = RoundedCornerShape(50),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = accent,
                                                        contentColor = onAccent
                                                    ),
                                                    modifier = Modifier.testTag("home_open_extensions_cta")
                                                ) {
                                                    Text("Open Extension Market", fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Keep watching row with Clear all
                if (progressItems.isNotEmpty()) {
                    item(key = "keep_watching") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(
                                title = "Keep watching",
                                actionLabel = "Clear all",
                                onActionClick = onClearAllProgress
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(progressItems, key = { it.id }) { item ->
                                    KeepWatchingCard(
                                        progress = item,
                                        onResume = { onResumeProgress(item) },
                                        onDismiss = { onDismissProgress(item.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Tinted Categories Shortcut Row
                item(key = "categories_row") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionHeader(title = "Categories")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item {
                                CategoryShortcutCard(
                                    title = "Asian Dramas",
                                    icon = Icons.Rounded.TheaterComedy,
                                    tintBg = CategoryDramaBg,
                                    iconColor = Color(0xFFFF6B81),
                                    onClick = { onOpenCategory(MediaType.DRAMA) }
                                )
                            }
                            item {
                                CategoryShortcutCard(
                                    title = "Movies",
                                    icon = Icons.Rounded.LocalMovies,
                                    tintBg = CategoryMoviesBg,
                                    iconColor = Color(0xFFE8A98A),
                                    onClick = { onOpenCategory(MediaType.MOVIE) }
                                )
                            }
                            item {
                                CategoryShortcutCard(
                                    title = "Anime",
                                    icon = Icons.Rounded.AutoAwesome,
                                    tintBg = CategoryAnimeBg,
                                    iconColor = Color(0xFFF7C9B0),
                                    onClick = { onOpenCategory(MediaType.ANIME) }
                                )
                            }
                            if (showLiveTvStrip) {
                                item {
                                    CategoryShortcutCard(
                                        title = "Live TV",
                                        icon = Icons.Rounded.LiveTv,
                                        tintBg = CategoryLiveBg,
                                        iconColor = Color(0xFFE62E45),
                                        onClick = onOpenLiveTv
                                    )
                                }
                            }
                            item {
                                CategoryShortcutCard(
                                    title = "Local Media",
                                    icon = Icons.Rounded.FolderOpen,
                                    tintBg = CategoryLocalBg,
                                    iconColor = Color(0xFFE8A98A),
                                    onClick = onOpenLocalMedia
                                )
                            }
                        }
                    }
                }

                // 4. Live TV • LIVE square channel strip
                if (showLiveTvStrip && liveChannels.isNotEmpty()) {
                    item(key = "live_tv_strip") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(
                                title = "Live TV",
                                badgeText = "• LIVE",
                                badgeColor = LiveRedBadge,
                                actionLabel = "View more",
                                onActionClick = onOpenLiveTv
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(liveChannels.take(12), key = { it.id }) { ch ->
                                    LiveChannelMiniTile(
                                        channel = ch,
                                        onClick = { onPlayLiveChannel(ch) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Latest Updates (16:9 landscape cards)
                val latestItems = (filteredDramas.take(8) + filteredSeries.take(6)).distinctBy { it.id }
                if (latestItems.isNotEmpty()) {
                    item(key = "latest_updates") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(
                                title = "Latest Updates",
                                actionLabel = "View more",
                                onActionClick = { onOpenCategory(MediaType.SERIES) }
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(latestItems, key = { it.id }) { media ->
                                    LandscapeMediaCard(
                                        media = media,
                                        onClick = { onOpenMedia(media) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 6. Popular Films (2:3 poster rail)
                if (filteredMovies.isNotEmpty()) {
                    item(key = "popular_movies") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(
                                title = "Popular Films",
                                actionLabel = "View more",
                                onActionClick = { onOpenCategory(MediaType.MOVIE) }
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(filteredMovies, key = { it.id }) { media ->
                                    MediaPosterCard(
                                        media = media,
                                        onClick = { onOpenMedia(media) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 7. Trending Anime
                if (filteredAnime.isNotEmpty()) {
                    item(key = "trending_anime") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(
                                title = "Trending Anime",
                                actionLabel = "View more",
                                onActionClick = { onOpenCategory(MediaType.ANIME) }
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(filteredAnime, key = { it.id }) { media ->
                                    MediaPosterCard(
                                        media = media,
                                        onClick = { onOpenMedia(media) }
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

@Composable
private fun HomeTopBar(
    activeProvider: String,
    providerChoices: List<String>,
    activeProfile: UserProfileDoc?,
    onSelectProvider: (String) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenExtensions: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Provider Switcher Pill
        Box {
            Surface(
                onClick = { expanded = true },
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.56f),
                modifier = Modifier
                    .height(42.dp)
                    .testTag("home_provider_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        text = activeProvider,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Switch provider",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                containerColor = ObsidianSurfaceElevated
            ) {
                providerChoices.forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = choice,
                                fontWeight = if (choice == activeProvider) FontWeight.Bold else FontWeight.Normal,
                                color = if (choice == activeProvider) accent else Color.White
                            )
                        },
                        onClick = {
                            onSelectProvider(choice)
                            expanded = false
                        }
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Extension,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    text = {
                        Text(
                            text = "Manage extensions…",
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                    },
                    onClick = {
                        expanded = false
                        onOpenExtensions()
                    }
                )
            }
        }

        // Clean right actions: Search + Profile Avatar only (decluttered)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                onClick = onOpenSearch,
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.52f),
                modifier = Modifier
                    .size(42.dp)
                    .testTag("home_search_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Search, contentDescription = "Search", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            ProfileAvatarTile(
                avatarKey = activeProfile?.avatarKey ?: "cyan_bot",
                kidsMode = activeProfile?.kidsMode ?: false,
                size = 42.dp,
                cornerRadius = 12.dp,
                borderColor = accent.copy(alpha = 0.7f),
                modifier = Modifier
                    .clickable(onClick = onOpenProfiles)
                    .testTag("home_profile_avatar")
            )
        }
    }
}

@Composable
fun StreamLahHeroCarousel(
    items: List<CanonicalMedia>,
    downloadedMediaIds: Set<String> = emptySet(),
    parallaxOffsetPx: Float = 0f,
    onWatchNow: (CanonicalMedia) -> Unit,
    onOpenDetail: (CanonicalMedia) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(pageCount = { items.size })
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val bgColor = MaterialTheme.colorScheme.background

    LaunchedEffect(items.size) {
        if (items.size > 1) {
            while (true) {
                delay(6500L)
                val next = (pagerState.currentPage + 1) % items.size
                pagerState.animateScrollToPage(next)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(430.dp)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val media = items[page]
            val isOfflineReady = downloadedMediaIds.contains(media.id)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onOpenDetail(media) }
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(media.backdropUrl.ifBlank { media.posterUrl })
                        .crossfade(true)
                        .build(),
                    contentDescription = media.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationY = parallaxOffsetPx
                        }
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Black.copy(alpha = 0.52f),
                                    0.35f to Color.Transparent,
                                    0.72f to bgColor.copy(alpha = 0.72f),
                                    1.0f to bgColor
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isOfflineReady) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = EmeraldOnline.copy(alpha = 0.18f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DownloadDone,
                                    contentDescription = null,
                                    tint = EmeraldOnline,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Saved Offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldOnline
                                )
                            }
                        }
                    }
                    Text(
                        text = media.title,
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val meta = listOf(
                        media.year,
                        media.type.label,
                        media.runtime,
                        if (media.rating > 0) "★ ${String.format("%.1f", media.rating)}" else ""
                    ).filter { it.isNotBlank() }.joinToString("  ·  ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1
                        )
                    }
                    if (media.overview.isNotBlank()) {
                        Text(
                            text = media.overview,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Button(
                            onClick = { onWatchNow(media) },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hero_watch_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isOfflineReady) "Watch Offline" else "Watch",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        if (items.size > 1) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(items.size) { idx ->
                                    val selected = idx == pagerState.currentPage
                                    val dotWidth by animateDpAsState(
                                        targetValue = if (selected) 22.dp else 7.dp,
                                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                        label = "heroDotWidth"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .height(7.dp)
                                            .width(dotWidth)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (selected) accent else Color.White.copy(alpha = 0.38f))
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
