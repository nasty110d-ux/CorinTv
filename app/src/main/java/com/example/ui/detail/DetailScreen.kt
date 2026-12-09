package com.example.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.core.model.CanonicalMedia
import com.example.core.model.CastMember
import com.example.core.model.EpisodeItem
import com.example.core.model.StreamCandidate
import com.example.core.model.TrackingStatus
import com.example.core.model.WatchlistItemDoc
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ResolutionOrder
import com.example.core.sources.SmartStreamRanker
import com.example.ui.DetailUiState
import com.example.ui.theme.EmeraldOnline
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextSecondaryDark
import com.example.ui.theme.YumeiroGold

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    state: DetailUiState,
    existingWatchlistItem: WatchlistItemDoc?,
    customCollections: Map<String, Set<String>>,
    isDownloadedOffline: Boolean,
    resolutionOrder: String,
    preferredAudioLanguage: String = "hi",
    onBack: () -> Unit,
    onSelectEpisode: (EpisodeItem) -> Unit,
    onPlayStream: (CanonicalMedia, EpisodeItem?, List<StreamCandidate>) -> Unit,
    onPlayOffline: () -> Unit,
    onPlayCustomUrl: (CanonicalMedia, EpisodeItem?, String) -> Unit,
    onDownloadStream: (CanonicalMedia, EpisodeItem?, StreamCandidate) -> Unit,
    onToggleResolutionOrder: (String) -> Unit,
    onChangePreferredAudio: (String) -> Unit = {},
    onSaveToWatchlist: (CanonicalMedia, TrackingStatus, Boolean, Int) -> Unit,
    onRemoveFromWatchlist: (String) -> Unit,
    onToggleCollection: (collectionName: String, mediaId: String) -> Unit,
    onCreateCollection: (String) -> Unit,
    onRetryResolveStreams: () -> Unit = {},
    onOpenProviders: () -> Unit
) {
    BackHandler { onBack() }

    val media = state.media
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val bgColor = MaterialTheme.colorScheme.background

    var oldestFirst by remember { mutableStateOf(true) }
    var expandSynopsis by remember { mutableStateOf(false) }
    var showDirectUrlDialog by remember { mutableStateOf(false) }
    var showCollectionDialog by remember { mutableStateOf(false) }
    var showDownloadPickerDialog by remember { mutableStateOf(false) }
    var showAudioSequenceDialog by remember { mutableStateOf(false) }
    var selectedSourceFilter by remember(media.id, state.preferredSourceFilter) {
        mutableStateOf(state.preferredSourceFilter)
    }
    var selectedResolutionFilter by remember(media.id) { mutableStateOf("All") }
    var selectedSeason by remember(media.id) {
        mutableStateOf(media.episodes.firstOrNull()?.seasonNumber ?: 1)
    }

    val seasons = remember(media.episodes) {
        media.episodes.map { it.seasonNumber }.distinct().sorted()
    }
    val visibleEpisodes = remember(media.episodes, selectedSeason, oldestFirst) {
        val list = if (seasons.size > 1) {
            media.episodes.filter { it.seasonNumber == selectedSeason }
        } else {
            media.episodes
        }
        if (oldestFirst) list.sortedBy { it.episodeNumber } else list.sortedByDescending { it.episodeNumber }
    }

    val audioPref = remember(preferredAudioLanguage) {
        PreferredAudioOption.fromCode(preferredAudioLanguage)
    }
    val currentOrder = ResolutionOrder.fromKey(resolutionOrder)

    val availableSourceNames = remember(state.resolvedStreams) {
        listOf("All Sources") + state.resolvedStreams.map { it.sourceName }.filter { it.isNotBlank() }.distinct()
    }
    val availableResolutionBadges = remember(state.resolvedStreams) {
        listOf("All") + state.resolvedStreams.map { SmartStreamRanker.normalizeQualityBadge(it) }.distinct()
    }

    LaunchedEffect(state.isResolvingStreams, availableSourceNames) {
        if (!state.isResolvingStreams &&
            selectedSourceFilter != "All Sources" &&
            availableSourceNames.none { it.equals(selectedSourceFilter, ignoreCase = true) }
        ) {
            selectedSourceFilter = "All Sources"
        }
    }

    val filteredStreams = remember(state.resolvedStreams, selectedSourceFilter, selectedResolutionFilter) {
        val matching = state.resolvedStreams.filter { cand ->
            val srcMatch = selectedSourceFilter == "All Sources" || cand.sourceName.equals(selectedSourceFilter, ignoreCase = true)
            val resMatch = selectedResolutionFilter == "All" || SmartStreamRanker.normalizeQualityBadge(cand).equals(selectedResolutionFilter, ignoreCase = true)
            srcMatch && resMatch
        }
        matching.ifEmpty { state.resolvedStreams }
    }

    val primaryStream = filteredStreams.firstOrNull() ?: state.resolvedStreams.firstOrNull()

    val listState = rememberLazyListState()
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 44.dp)
        ) {
            // 1. Full-bleed Backdrop Hero fading cleanly into Obsidian canvas with subtle parallax
            item(key = "detail_backdrop") {
                val parallaxPx = if (listState.firstVisibleItemIndex == 0) {
                    listState.firstVisibleItemScrollOffset * 0.35f
                } else 0f
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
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
                            .graphicsLayer { translationY = parallaxPx }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colorStops = arrayOf(
                                        0.0f to Color.Black.copy(alpha = 0.45f),
                                        0.45f to Color.Transparent,
                                        0.78f to bgColor.copy(alpha = 0.85f),
                                        1.0f to bgColor
                                    )
                                )
                            )
                    )
                    // Top-left circular back button
                    Surface(
                        onClick = onBack,
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.56f),
                        modifier = Modifier
                            .statusBarsPadding()
                            .padding(16.dp)
                            .size(44.dp)
                            .testTag("detail_back_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                    }

                    // Title + metadata anchored cleanly over bottom edge of backdrop
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = media.title,
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val infoParts = listOf(
                                media.year,
                                media.type.label,
                                media.runtime,
                                media.sourceOrigin
                            ).filter { it.isNotBlank() }
                            Text(
                                text = infoParts.joinToString("  ·  "),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondaryDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (media.rating > 0.0) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = YumeiroGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = String.format("%.1f", media.rating),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Primary Play CTA + Secondary Action Row (No Watch Party!)
            item(key = "detail_actions") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isDownloadedOffline) {
                        Surface(
                            onClick = onPlayOffline,
                            shape = RoundedCornerShape(14.dp),
                            color = EmeraldOnline.copy(alpha = 0.14f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, EmeraldOnline.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .testTag("detail_saved_offline_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DownloadDone,
                                        contentDescription = null,
                                        tint = EmeraldOnline,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Saved Offline · Ready to watch without internet",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldOnline
                                    )
                                }
                                Text(
                                    text = "Play",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = EmeraldOnline
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (state.resolvedStreams.isNotEmpty()) {
                                val orderedForPlay = filteredStreams + state.resolvedStreams.filterNot { it in filteredStreams }
                                onPlayStream(media, state.selectedEpisode, orderedForPlay)
                            } else if (isDownloadedOffline) {
                                onPlayOffline()
                            } else if (!media.directStreamUrl.isNullOrBlank()) {
                                onPlayCustomUrl(media, state.selectedEpisode, media.directStreamUrl)
                            } else {
                                onRetryResolveStreams()
                            }
                        },
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("detail_play_button")
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                primaryStream != null -> {
                                    val badge = SmartStreamRanker.normalizeQualityBadge(primaryStream)
                                    "Play · ${primaryStream.sourceName} · $badge"
                                }
                                isDownloadedOffline -> "Play Offline"
                                state.isResolvingStreams -> "Resolving Streams…"
                                else -> "Retry Stream"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state.isResolvingStreams) {
                            Spacer(modifier = Modifier.width(10.dp))
                            CircularProgressIndicator(
                                color = onAccent.copy(alpha = 0.85f),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Secondary row: + My list pill + Download circle + Collection circle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val existing = existingWatchlistItem
                        val inList = existing != null
                        Surface(
                            onClick = {
                                if (existing != null) {
                                    onRemoveFromWatchlist(existing.id)
                                } else {
                                    onSaveToWatchlist(media, TrackingStatus.WATCHING, false, 0)
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = ObsidianSurfaceElevated,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("detail_mylist_button")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    imageVector = if (inList) Icons.Rounded.Check else Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = if (inList) accent else Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (inList) "In my list" else "My list",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (inList) accent else Color.White
                                )
                            }
                        }

                        Surface(
                            onClick = {
                                when {
                                    state.resolvedStreams.isNotEmpty() -> showDownloadPickerDialog = true
                                    else -> onRetryResolveStreams()
                                }
                            },
                            shape = CircleShape,
                            color = if (isDownloadedOffline) EmeraldOnline.copy(alpha = 0.2f) else ObsidianSurfaceElevated,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("detail_download_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isDownloadedOffline) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    contentDescription = "Download for offline",
                                    tint = if (isDownloadedOffline) EmeraldOnline else Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }

                        Surface(
                            onClick = { showCollectionDialog = true },
                            shape = CircleShape,
                            color = ObsidianSurfaceElevated,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("detail_collection_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = "Add to collection",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    // Synopsis + genres
                    if (media.overview.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = media.overview,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.84f),
                            maxLines = if (expandSynopsis) 20 else 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { expandSynopsis = !expandSynopsis }
                        )
                    }

                    val genresOrFooter = if (media.genres.isNotEmpty()) {
                        media.genres.take(4).joinToString("  ·  ")
                    } else {
                        listOf(media.studioOrCountry, media.status).filter { it.isNotBlank() }.joinToString("  ·  ")
                    }
                    if (genresOrFooter.isNotBlank()) {
                        Text(
                            text = genresOrFooter,
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondaryDark
                        )
                    }

                    // Circular Cast Row matching the user's screenshot!
                    if (media.cast.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Cast",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(media.cast, key = { "${it.name}_${it.role}" }) { actor ->
                                    CastAvatarColumn(member = actor)
                                }
                            }
                        }
                    }

                    // Clean Stream & Download Control Hub: Audio Sequence (Preferred > English > Original), Source Switch, Resolution Switch
                    if (state.resolvedStreams.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = ObsidianSurface.copy(alpha = 0.92f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Header + Audio Sequence Pill + Resolution Order Pill
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${filteredStreams.size} of ${state.resolvedStreams.size} streams ready",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Surface(
                                        onClick = {
                                            val next = if (currentOrder == ResolutionOrder.HIGH_TO_LOW) {
                                                ResolutionOrder.LOW_TO_HIGH
                                            } else {
                                                ResolutionOrder.HIGH_TO_LOW
                                            }
                                            onToggleResolutionOrder(next.key)
                                        },
                                        shape = RoundedCornerShape(50),
                                        color = ObsidianSurfaceElevated,
                                        modifier = Modifier.testTag("detail_resolution_order_toggle")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.SwapVert,
                                                contentDescription = "Toggle quality order",
                                                tint = accent,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Text(
                                                text = currentOrder.shortLabel,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = accent
                                            )
                                        }
                                    }
                                }

                                // Audio Sequence Switch Pill: e.g. "Audio: Hindi > English > Original ▾"
                                Surface(
                                    onClick = { showAudioSequenceDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = ObsidianSurfaceElevated,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_audio_sequence_pill")
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Preferred Audio Sequence",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondaryDark
                                            )
                                            Text(
                                                text = audioPref.shortChainLabel(),
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = accent
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = accent.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = "Change ▾",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = accent,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }

                                // Source Switch Row
                                if (availableSourceNames.size > 1) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(availableSourceNames) { srcName ->
                                            val selected = selectedSourceFilter == srcName
                                            Surface(
                                                onClick = { selectedSourceFilter = srcName },
                                                shape = RoundedCornerShape(50),
                                                color = if (selected) Color.White else ObsidianSurfaceElevated
                                            ) {
                                                Text(
                                                    text = srcName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) ObsidianCanvas else Color.White,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Resolution Switch Row
                                if (availableResolutionBadges.size > 1) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(availableResolutionBadges) { resBadge ->
                                            val selected = selectedResolutionFilter == resBadge
                                            Surface(
                                                onClick = { selectedResolutionFilter = resBadge },
                                                shape = RoundedCornerShape(50),
                                                color = if (selected) accent else ObsidianSurfaceElevated
                                            ) {
                                                Text(
                                                    text = resBadge,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (selected) onAccent else Color.White,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Stream & Download Candidate Cards
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(filteredStreams, key = { it.id }) { cand ->
                                        val badge = SmartStreamRanker.normalizeQualityBadge(cand)
                                        val audioTierLabel = SmartStreamRanker.audioSequenceMatchLabel(cand, audioPref)
                                        Surface(
                                            onClick = {
                                                val ordered = listOf(cand) + state.resolvedStreams.filter { it.id != cand.id }
                                                onPlayStream(media, state.selectedEpisode, ordered)
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            color = ObsidianSurfaceElevated,
                                            modifier = Modifier.border(
                                                1.dp,
                                                accent.copy(alpha = 0.35f),
                                                RoundedCornerShape(14.dp)
                                            )
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = accent.copy(alpha = 0.18f)
                                                ) {
                                                    Text(
                                                        text = badge,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = accent,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                    )
                                                }
                                                Column {
                                                    Text(
                                                        text = cand.sourceName,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color.White,
                                                        maxLines = 1
                                                    )
                                                    Text(
                                                        text = audioTierLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = TextSecondaryDark,
                                                        maxLines = 1
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { onDownloadStream(media, state.selectedEpisode, cand) },
                                                    modifier = Modifier
                                                        .size(36.dp)
                                                        .testTag("detail_stream_download_${cand.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Download,
                                                        contentDescription = "Download $badge from ${cand.sourceName}",
                                                        tint = accent,
                                                        modifier = Modifier.size(17.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!state.isResolvingStreams) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                    RoundedCornerShape(16.dp)
                                )
                                .testTag("detail_stream_diagnostics_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (state.streamDiagnostics.isEmpty()) {
                                            "No streaming source connected yet"
                                        } else {
                                            "No stream found (${state.streamDiagnostics.size} checked)"
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    TextButton(
                                        onClick = onRetryResolveStreams,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.testTag("detail_retry_streams_btn")
                                    ) {
                                        Text("Retry", fontWeight = FontWeight.Bold, color = accent)
                                    }
                                }

                                if (state.streamDiagnostics.isEmpty()) {
                                    Text(
                                        text = "Install a Nuvio sub-provider or a Stremio stream add-on in the Extension Market to stream and download this title.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        state.streamDiagnostics.forEach { diag ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                                ) {
                                                    Text(
                                                        text = diag.engineLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (diag.isBrowseOnly) MaterialTheme.colorScheme.onSurfaceVariant else accent,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = diag.sourceName,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = diag.statusNote,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Button(
                                    onClick = onOpenProviders,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Open Extension Market", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 3. Episodes Section
            if (media.episodes.isNotEmpty()) {
                item(key = "episodes_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = "${visibleEpisodes.size} episodes",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Surface(
                                onClick = { oldestFirst = !oldestFirst },
                                shape = RoundedCornerShape(50),
                                color = ObsidianSurfaceElevated,
                                modifier = Modifier
                                    .height(38.dp)
                                    .testTag("detail_episode_sort_pill")
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (oldestFirst) "Oldest first" else "Newest first",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        if (seasons.size > 1) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(seasons) { s ->
                                    val selected = s == selectedSeason
                                    Surface(
                                        onClick = { selectedSeason = s },
                                        shape = RoundedCornerShape(50),
                                        color = if (selected) Color.White else ObsidianSurfaceElevated
                                    ) {
                                        Text(
                                            text = "Season $s",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) ObsidianCanvas else Color.White,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "episodes_grid_container") {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp)
                    ) {
                        val cols = if (maxWidth >= 640.dp) 3 else 1
                        val rows = visibleEpisodes.chunked(cols)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            rows.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowItems.forEach { ep ->
                                        val isSelected = state.selectedEpisode?.id == ep.id
                                        EpisodeCleanTile(
                                            episode = ep,
                                            selected = isSelected,
                                            accent = accent,
                                            onSelectAndPlay = {
                                                onSelectEpisode(ep)
                                                if (state.resolvedStreams.isNotEmpty()) {
                                                    onPlayStream(media, ep, state.resolvedStreams)
                                                } else if (!ep.streamUrl.isNullOrBlank()) {
                                                    onPlayCustomUrl(media, ep, ep.streamUrl)
                                                }
                                            },
                                            onDownload = {
                                                if (primaryStream != null) {
                                                    onDownloadStream(media, ep, primaryStream)
                                                } else {
                                                    showDirectUrlDialog = true
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    repeat(cols - rowItems.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCollectionDialog) {
        var newColName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCollectionDialog = false },
            title = { Text("Save to collection", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (customCollections.isEmpty()) {
                        Text(
                            "Create a named collection like \"Weekend binge\" or \"With family\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        customCollections.forEach { (colName, ids) ->
                            val included = ids.contains(media.id)
                            Surface(
                                onClick = {
                                    if (existingWatchlistItem == null) {
                                        onSaveToWatchlist(media, TrackingStatus.PLANNING, false, 0)
                                    }
                                    onToggleCollection(colName, media.id)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianSurfaceElevated,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(colName, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    Icon(
                                        imageVector = if (included) Icons.Rounded.Check else Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = if (included) accent else TextSecondaryDark
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newColName,
                        onValueChange = { newColName = it },
                        label = { Text("New collection name") },
                        placeholder = { Text("Weekend binge") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newColName.isNotBlank()) {
                            onCreateCollection(newColName.trim())
                            if (existingWatchlistItem == null) {
                                onSaveToWatchlist(media, TrackingStatus.PLANNING, false, 0)
                            }
                            onToggleCollection(newColName.trim(), media.id)
                            newColName = ""
                        }
                        showCollectionDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCollectionDialog = false }) { Text("Close") }
            }
        )
    }

    if (showAudioSequenceDialog) {
        AlertDialog(
            onDismissRequest = { showAudioSequenceDialog = false },
            title = { Text("Preferred Audio Sequence", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianSurfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Active Fallback Sequence",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondaryDark
                            )
                            Text(
                                text = audioPref.shortChainLabel(),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = accent
                            )
                        }
                    }
                    Text(
                        text = "Select your primary language. Streams and downloads automatically follow (Preferred Audio > English > Original).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PreferredAudioOption.entries.forEach { opt ->
                            val selected = opt == audioPref
                            Surface(
                                onClick = {
                                    onChangePreferredAudio(opt.code)
                                    showAudioSequenceDialog = false
                                },
                                shape = RoundedCornerShape(50),
                                color = if (selected) accent else ObsidianSurfaceElevated
                            ) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) onAccent else Color.White,
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAudioSequenceDialog = false }) { Text("Done") }
            }
        )
    }

    if (showDownloadPickerDialog && state.resolvedStreams.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showDownloadPickerDialog = false },
            title = { Text("Download: Audio, Resolution & Source", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 1. Audio Sequence Switcher inside Download Picker
                    Surface(
                        onClick = { showAudioSequenceDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        color = ObsidianSurfaceElevated,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Audio Sequence",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondaryDark
                                )
                                Text(
                                    text = audioPref.shortChainLabel(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = accent
                                )
                            }
                            Text(
                                text = "Switch ▾",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                    }

                    // 2. Source Filter inside Download Picker
                    if (availableSourceNames.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(availableSourceNames) { srcName ->
                                val selected = selectedSourceFilter == srcName
                                Surface(
                                    onClick = { selectedSourceFilter = srcName },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) Color.White else ObsidianSurfaceElevated
                                ) {
                                    Text(
                                        text = srcName,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) ObsidianCanvas else Color.White,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. Resolution Filter inside Download Picker
                    if (availableResolutionBadges.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(availableResolutionBadges) { resBadge ->
                                val selected = selectedResolutionFilter == resBadge
                                Surface(
                                    onClick = { selectedResolutionFilter = resBadge },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) accent else ObsidianSurfaceElevated
                                ) {
                                    Text(
                                        text = resBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) onAccent else Color.White,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 4. Ranked Downloadable Streams
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.heightIn(max = 300.dp)
                    ) {
                        items(filteredStreams, key = { "dl_pick_${it.id}" }) { cand ->
                            val badge = SmartStreamRanker.normalizeQualityBadge(cand)
                            val isDash = SmartStreamRanker.isDashCandidate(cand)
                            val audioMatch = SmartStreamRanker.audioSequenceMatchLabel(cand, audioPref)
                            Surface(
                                onClick = {
                                    showDownloadPickerDialog = false
                                    onDownloadStream(media, state.selectedEpisode, cand)
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianSurfaceElevated,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("download_picker_item_${cand.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(
                                            text = "${cand.sourceName} · $audioMatch",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isDash) "DASH (auto-falls back to HLS/MP4)" else cand.title.ifBlank { "Direct / HLS stream" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondaryDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = accent.copy(alpha = 0.18f)
                                    ) {
                                        Text(
                                            text = badge,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadPickerDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CastAvatarColumn(member: CastMember) {
    val initials = remember(member.name) {
        member.name.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercaseChar().toString() }
            .ifBlank { "?" }
    }
    Column(
        modifier = Modifier.width(80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(ObsidianSurfaceElevated)
                .border(1.dp, Color.White.copy(alpha = 0.08f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (member.photoUrl.isNotBlank()) {
                AsyncImage(
                    model = member.photoUrl,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Text(
            text = member.name,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EpisodeCleanTile(
    episode: EpisodeItem,
    selected: Boolean,
    accent: Color,
    onSelectAndPlay: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(ObsidianSurface)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.05f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onSelectAndPlay)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("episode_tile_${episode.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Episode ${episode.episodeNumber}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = if (selected) accent else Color.White,
                maxLines = 1
            )
            if (episode.title.isNotBlank() && !episode.title.equals("Episode ${episode.episodeNumber}", true)) {
                Text(
                    text = episode.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onDownload,
            modifier = Modifier.size(40.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = "Download Episode ${episode.episodeNumber}",
                tint = TextSecondaryDark,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
