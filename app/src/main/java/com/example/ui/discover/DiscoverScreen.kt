package com.example.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.CanonicalMedia
import com.example.core.model.GroupedSearchBundle
import com.example.core.model.MediaType
import com.example.core.model.SearchSourceGroup
import com.example.core.sources.HomeCatalogBundle
import com.example.ui.ExploreFilterState
import com.example.ui.UiState
import com.example.ui.components.HomeLoadingSkeleton
import com.example.ui.components.MediaPosterCard
import com.example.ui.components.PosterGridShimmer
import com.example.ui.components.SectionHeader
import com.example.ui.home.StreamLahHeroCarousel
import com.example.ui.livetv.LimeOutlinedSearchPill
import com.example.ui.livetv.StreamLahFilterPill

@Composable
fun ExploreScreen(
    homeState: UiState<HomeCatalogBundle>,
    filter: ExploreFilterState,
    hasCatalogSources: Boolean = true,
    onUpdateFilter: ((ExploreFilterState) -> ExploreFilterState) -> Unit,
    onClearFilters: () -> Unit,
    onOpenMedia: (CanonicalMedia) -> Unit,
    onPlayNow: (CanonicalMedia) -> Unit,
    onOpenSearchWithType: (MediaType?) -> Unit,
    onOpenExtensions: () -> Unit = {}
) {
    var activePicker by remember { mutableStateOf<String?>(null) }

    val hasSecondaryFilters = filter.genre != null || filter.year != null ||
        filter.minRating != null || filter.language != null

    val bundle = (homeState as? UiState.Success)?.data
    val isBundleEmpty = bundle != null &&
        bundle.trendingMovies.isEmpty() &&
        bundle.popularSeries.isEmpty() &&
        bundle.trendingAnime.isEmpty() &&
        bundle.asianDramas.isEmpty() &&
        bundle.openCinemaPlayable.isEmpty()

    fun applyFilters(list: List<CanonicalMedia>): List<CanonicalMedia> {
        return list.filter { m ->
            val matchGenre = filter.genre == null || m.genres.any { it.equals(filter.genre, ignoreCase = true) }
            val matchYear = filter.year == null || m.year.startsWith(filter.year)
            val matchRating = filter.minRating == null || m.rating >= filter.minRating
            val matchLang = filter.language == null || when (filter.language) {
                "Japanese" -> m.type == MediaType.ANIME || m.studioOrCountry.contains("Japan", true)
                "Korean" -> m.studioOrCountry.contains("Korea", true) || m.type == MediaType.DRAMA
                "English" -> m.studioOrCountry.isBlank() || m.studioOrCountry.contains("USA", true) || m.studioOrCountry.contains("UK", true) || m.sourceOrigin == "Open Cinema"
                else -> true
            }
            matchGenre && matchYear && matchRating && matchLang
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item(key = "explore_filters") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 12.dp)
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        StreamLahFilterPill(
                            label = "Films & shows",
                            selected = filter.section == "Films & shows",
                            onClick = { onUpdateFilter { it.copy(section = "Films & shows") } },
                            modifier = Modifier.testTag("explore_films_shows_pill")
                        )
                    }
                    item {
                        StreamLahFilterPill(
                            label = "Anime",
                            selected = filter.section == "Anime",
                            onClick = { onUpdateFilter { it.copy(section = "Anime") } },
                            modifier = Modifier.testTag("explore_anime_pill")
                        )
                    }
                    item {
                        StreamLahFilterPill(
                            label = filter.genre ?: "Genre",
                            selected = filter.genre != null,
                            onClick = { activePicker = "Genre" },
                            modifier = Modifier.testTag("explore_genre_pill")
                        )
                    }
                    item {
                        StreamLahFilterPill(
                            label = filter.year ?: "Year",
                            selected = filter.year != null,
                            onClick = { activePicker = "Year" },
                            modifier = Modifier.testTag("explore_year_pill")
                        )
                    }
                    item {
                        StreamLahFilterPill(
                            label = filter.minRating?.let { "${it}+ ★" } ?: "Rating",
                            selected = filter.minRating != null,
                            onClick = { activePicker = "Rating" },
                            modifier = Modifier.testTag("explore_rating_pill")
                        )
                    }
                    item {
                        StreamLahFilterPill(
                            label = filter.language ?: "Language",
                            selected = filter.language != null,
                            onClick = { activePicker = "Language" },
                            modifier = Modifier.testTag("explore_language_pill")
                        )
                    }
                    if (hasSecondaryFilters) {
                        item {
                            Surface(
                                onClick = onClearFilters,
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.height(38.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Clear",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Reset",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (bundle == null) {
            item { HomeLoadingSkeleton() }
        } else if (!hasCatalogSources || isBundleEmpty) {
            item(key = "explore_no_catalog") {
                NoCatalogSourcesCard(
                    onOpenExtensions = onOpenExtensions,
                    cardTag = "explore_no_catalog_card",
                    buttonTag = "explore_open_extensions_cta"
                )
            }
        } else {
            val isAnime = filter.section == "Anime"
            val heroPool = applyFilters(
                if (isAnime) bundle.trendingAnime else (bundle.trendingMovies + bundle.openCinemaPlayable)
            ).take(6)

            if (heroPool.isNotEmpty()) {
                item(key = "explore_hero") {
                    StreamLahHeroCarousel(
                        items = heroPool,
                        onWatchNow = onPlayNow,
                        onOpenDetail = onOpenMedia
                    )
                }
            }

            if (isAnime) {
                val animeList = applyFilters(bundle.trendingAnime)
                val airingMedia = applyFilters(bundle.airingToday.map { it.media }).distinctBy { it.id }

                if (animeList.isEmpty() && airingMedia.isEmpty()) {
                    item(key = "explore_empty_anime") {
                        EmptyExploreFiltersCard(
                            hasFilters = hasSecondaryFilters,
                            sectionLabel = "anime",
                            onResetFilters = onClearFilters
                        )
                    }
                } else {
                    if (animeList.isNotEmpty()) {
                        item(key = "explore_trending_anime") {
                            ExplorePosterRail(
                                title = "Trending anime",
                                items = animeList,
                                onViewMore = { onOpenSearchWithType(MediaType.ANIME) },
                                onOpenMedia = onOpenMedia
                            )
                        }
                    }
                    if (airingMedia.isNotEmpty()) {
                        item(key = "explore_airing_anime") {
                            ExplorePosterRail(
                                title = "On air this season",
                                items = airingMedia,
                                onViewMore = { onOpenSearchWithType(MediaType.ANIME) },
                                onOpenMedia = onOpenMedia
                            )
                        }
                    }
                }
            } else {
                val films = applyFilters(bundle.trendingMovies + bundle.openCinemaPlayable).distinctBy { it.id }
                val series = applyFilters(bundle.popularSeries)
                val dramas = applyFilters(bundle.asianDramas)

                if (films.isEmpty() && series.isEmpty() && dramas.isEmpty()) {
                    item(key = "explore_empty_films") {
                        EmptyExploreFiltersCard(
                            hasFilters = hasSecondaryFilters,
                            sectionLabel = "films or shows",
                            onResetFilters = onClearFilters
                        )
                    }
                } else {
                    if (films.isNotEmpty()) {
                        item(key = "explore_trending_films") {
                            ExplorePosterRail(
                                title = "Trending films",
                                items = films,
                                onViewMore = { onOpenSearchWithType(MediaType.MOVIE) },
                                onOpenMedia = onOpenMedia
                            )
                        }
                    }
                    if (series.isNotEmpty()) {
                        item(key = "explore_trending_series") {
                            ExplorePosterRail(
                                title = "Trending series",
                                items = series,
                                onViewMore = { onOpenSearchWithType(MediaType.SERIES) },
                                onOpenMedia = onOpenMedia
                            )
                        }
                    }
                    if (dramas.isNotEmpty()) {
                        item(key = "explore_acclaimed_dramas") {
                            ExplorePosterRail(
                                title = "Acclaimed dramas",
                                items = dramas,
                                onViewMore = { onOpenSearchWithType(MediaType.DRAMA) },
                                onOpenMedia = onOpenMedia
                            )
                        }
                    }
                }
            }
        }
    }

    activePicker?.let { kind ->
        val options: List<Pair<String, () -> Unit>> = when (kind) {
            "Genre" -> listOf("All genres" to { onUpdateFilter { it.copy(genre = null) } }) +
                listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Drama", "Fantasy", "Horror", "Mystery", "Romance", "Sci-Fi", "Thriller")
                    .map { g -> g to { onUpdateFilter { it.copy(genre = g) } } }
            "Year" -> listOf("Any year" to { onUpdateFilter { it.copy(year = null) } }) +
                listOf("2026", "2025", "2024", "2023", "2022", "2020", "2010")
                    .map { y -> y to { onUpdateFilter { it.copy(year = y) } } }
            "Rating" -> listOf(
                "Any rating" to { onUpdateFilter { it.copy(minRating = null) } },
                "8.5+ Masterpiece" to { onUpdateFilter { it.copy(minRating = 8.5) } },
                "8.0+ Acclaimed" to { onUpdateFilter { it.copy(minRating = 8.0) } },
                "7.0+ Good" to { onUpdateFilter { it.copy(minRating = 7.0) } }
            )
            else -> listOf(
                "Any language" to { onUpdateFilter { it.copy(language = null) } },
                "English" to { onUpdateFilter { it.copy(language = "English") } },
                "Japanese" to { onUpdateFilter { it.copy(language = "Japanese") } },
                "Korean" to { onUpdateFilter { it.copy(language = "Korean") } }
            )
        }
        AlertDialog(
            onDismissRequest = { activePicker = null },
            title = { Text("Filter by $kind", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    options.forEach { (label, action) ->
                        Surface(
                            onClick = {
                                action()
                                activePicker = null
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activePicker = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun NoCatalogSourcesCard(
    onOpenExtensions: () -> Unit,
    cardTag: String,
    buttonTag: String
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 24.dp)
            .testTag(cardTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Extension,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(38.dp)
            )
            Text(
                text = "Nothing turned on yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Open the Extension Market to turn on CorinTv Official or add a source to browse movies and shows here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onOpenExtensions,
                shape = RoundedCornerShape(50),
                modifier = Modifier.testTag(buttonTag)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Extension,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Extension Market", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EmptyExploreFiltersCard(
    hasFilters: Boolean,
    sectionLabel: String,
    onResetFilters: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (hasFilters) "No titles match these filters" else "No $sectionLabel from active sources",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (hasFilters) {
                    "Clear one or more filters to browse the rest of your catalog."
                } else {
                    "Switch section pills above or enable another catalog add-on in Extensions."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (hasFilters) {
                TextButton(
                    onClick = onResetFilters,
                    modifier = Modifier.testTag("explore_reset_filters_cta")
                ) {
                    Text("Reset filters", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ExplorePosterRail(
    title: String,
    items: List<CanonicalMedia>,
    onViewMore: () -> Unit,
    onOpenMedia: (CanonicalMedia) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(
            title = title,
            actionLabel = "View more",
            onActionClick = onViewMore
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items, key = { "${title}_${it.id}" }) { media ->
                MediaPosterCard(
                    media = media,
                    onClick = { onOpenMedia(media) },
                    width = 136.dp,
                    showSubtitle = true
                )
            }
        }
    }
}

@Composable
fun SearchScreen(
    query: String,
    selectedCategory: MediaType?,
    recentSearches: List<String>,
    resultsState: UiState<GroupedSearchBundle>,
    hasCatalogSources: Boolean = true,
    onQueryChange: (String) -> Unit,
    onClearRecentSearches: () -> Unit,
    onCategoryChange: (MediaType?) -> Unit,
    onOpenMedia: (CanonicalMedia) -> Unit,
    onOpenMediaFromProvider: (CanonicalMedia, String) -> Unit = { m, _ -> onOpenMedia(m) },
    onStreamFromProvider: (CanonicalMedia, String) -> Unit = { m, _ -> onOpenMedia(m) },
    onDownloadFromProvider: (CanonicalMedia, String) -> Unit = { m, _ -> onOpenMedia(m) },
    onRetrySearch: () -> Unit = {},
    onOpenExtensions: () -> Unit = {}
) {
    val categories: List<Pair<String, MediaType?>> = listOf(
        "All" to null,
        "Movies" to MediaType.MOVIE,
        "Series" to MediaType.SERIES,
        "Dramas" to MediaType.DRAMA,
        "Anime" to MediaType.ANIME,
        "Live TV" to MediaType.LIVETV
    )

    var selectedSourceId by remember(query) { mutableStateOf<String?>(null) }

    val bundle = (resultsState as? UiState.Success)?.data
    val groups = bundle?.groups.orEmpty()
    val activeSourceGroup = remember(groups, selectedSourceId) {
        selectedSourceId?.let { id -> groups.firstOrNull { it.sourceId == id } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        Spacer(modifier = Modifier.height(14.dp))

        LimeOutlinedSearchPill(
            value = query,
            onValueChange = {
                selectedSourceId = null
                onQueryChange(it)
            },
            placeholder = "Search movies, series, anime, channels…",
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("search_screen_input")
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Source Filter Pill Bar: [ All sources ] [ Source A ] [ Source B ]  Searched N sources...
        if (groups.isNotEmpty() || (bundle != null && bundle.searchedSourceCount > 0)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "src_all") {
                    SourcePillChip(
                        label = "All sources",
                        selected = activeSourceGroup == null,
                        onClick = { selectedSourceId = null },
                        modifier = Modifier.testTag("search_source_all_pill")
                    )
                }
                items(groups, key = { "pill_${it.sourceId}" }) { group ->
                    val suffix = if (group.isCatalogOnly) " · Catalog" else ""
                    SourcePillChip(
                        label = "${group.sourceName}$suffix",
                        selected = activeSourceGroup?.sourceId == group.sourceId,
                        onClick = {
                            selectedSourceId = if (selectedSourceId == group.sourceId) null else group.sourceId
                        },
                        modifier = Modifier.testTag("search_source_pill_${group.sourceId}")
                    )
                }
                if (bundle != null && bundle.searchedSourceCount > 0) {
                    item(key = "src_status") {
                        val totalItems = groups.sumOf { it.items.size }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(start = 6.dp)
                        ) {
                            if (bundle.isSearchingMore) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Text(
                                text = if (bundle.isSearchingMore) {
                                    "Searching more sources… ($totalItems)"
                                } else {
                                    "Searched ${bundle.searchedSourceCount} ${if (bundle.searchedSourceCount == 1) "source" else "sources"}, $totalItems ${if (totalItems == 1) "result" else "results"}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        // Compact Media Category Strip (shown when browsing before typing a search query)
        if (query.isBlank() || groups.isEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories) { (label, type) ->
                    StreamLahFilterPill(
                        label = label,
                        selected = selectedCategory == type,
                        onClick = { onCategoryChange(type) }
                    )
                }
            }
        }

        if (query.isBlank() && recentSearches.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Recent searches",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onClearRecentSearches) {
                    Text(
                        text = "Clear",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(recentSearches, key = { it }) { term ->
                    Surface(
                        onClick = { onQueryChange(term) },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.height(34.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = term,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        when (resultsState) {
            is UiState.Loading -> {
                PosterGridShimmer()
            }
            is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(resultsState.message, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        Button(onClick = onRetrySearch, shape = RoundedCornerShape(50)) {
                            Text("Retry", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            is UiState.Success -> {
                if (groups.isEmpty()) {
                    if (!hasCatalogSources) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            NoCatalogSourcesCard(
                                onOpenExtensions = onOpenExtensions,
                                cardTag = "search_no_catalog_card",
                                buttonTag = "search_open_extensions_cta"
                            )
                        }
                    } else if (bundle?.isSearchingMore == true) {
                        PosterGridShimmer()
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 24.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SearchOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "No titles found",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Try another title, switch category pills, or retry your enabled providers.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                TextButton(onClick = onRetrySearch, modifier = Modifier.testTag("search_empty_retry_btn")) {
                                    Text("Retry Search", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else if (activeSourceGroup != null) {
                    // Expanded Single-Source Grid (when user taps a source pill or "View more >")
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${activeSourceGroup.sourceName} (${activeSourceGroup.items.size})",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                if (activeSourceGroup.isCatalogOnly) {
                                    Text(
                                        text = "Metadata catalog · Streams resolved from enabled add-ons",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { selectedSourceId = null }) {
                                Text("All sources", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (activeSourceGroup.items.isEmpty() && !activeSourceGroup.errorMessage.isNullOrBlank()) {
                            SearchProviderErrorBanner(
                                sourceName = activeSourceGroup.sourceName,
                                errorMessage = activeSourceGroup.errorMessage,
                                onRetry = onRetrySearch,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        } else {
                            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                                val cols = when {
                                    maxWidth >= 900.dp -> 5
                                    maxWidth >= 600.dp -> 4
                                    else -> 3
                                }
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(cols),
                                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 128.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    items(activeSourceGroup.items, key = { "${activeSourceGroup.sourceId}_${it.id}" }) { media ->
                                        SearchMediaResultTile(
                                            media = media,
                                            sourceName = activeSourceGroup.sourceName,
                                            isPlayableSource = !activeSourceGroup.isCatalogOnly && activeSourceGroup.isStreamReady,
                                            onOpenMedia = { onOpenMediaFromProvider(media, activeSourceGroup.sourceName) },
                                            onStream = { onStreamFromProvider(media, activeSourceGroup.sourceName) },
                                            onDownload = { onDownloadFromProvider(media, activeSourceGroup.sourceName) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // Grouped Horizontal Poster Rows per Source — Playable streaming providers first, Catalog metadata clearly separated
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 128.dp),
                        verticalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        items(groups, key = { it.sourceId }) { group ->
                            SearchSourceRowSection(
                                group = group,
                                onViewMore = { selectedSourceId = group.sourceId },
                                onOpenMedia = { media -> onOpenMediaFromProvider(media, group.sourceName) },
                                onStream = { media -> onStreamFromProvider(media, group.sourceName) },
                                onDownload = { media -> onDownloadFromProvider(media, group.sourceName) },
                                onRetrySearch = onRetrySearch
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourcePillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.height(40.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SearchSourceRowSection(
    group: SearchSourceGroup,
    onViewMore: () -> Unit,
    onOpenMedia: (CanonicalMedia) -> Unit,
    onStream: (CanonicalMedia) -> Unit,
    onDownload: (CanonicalMedia) -> Unit,
    onRetrySearch: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.sourceName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (group.isCatalogOnly) {
                    Text(
                        text = "Metadata catalog",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (group.items.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(36.dp)
                        .testTag("search_view_more_${group.sourceId}")
                ) {
                    TextButton(
                        onClick = onViewMore,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = "View more",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "View more from ${group.sourceName}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
        if (group.items.isEmpty() && !group.errorMessage.isNullOrBlank()) {
            SearchProviderErrorBanner(
                sourceName = group.sourceName,
                errorMessage = group.errorMessage,
                onRetry = onRetrySearch,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(group.items, key = { "${group.sourceId}_${it.id}" }) { media ->
                    SearchMediaResultTile(
                        media = media,
                        sourceName = group.sourceName,
                        isPlayableSource = !group.isCatalogOnly && group.isStreamReady,
                        onOpenMedia = { onOpenMedia(media) },
                        onStream = { onStream(media) },
                        onDownload = { onDownload(media) },
                        modifier = Modifier.width(128.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchMediaResultTile(
    media: CanonicalMedia,
    sourceName: String,
    isPlayableSource: Boolean,
    onOpenMedia: () -> Unit,
    onStream: () -> Unit,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MediaPosterCard(
            media = media,
            onClick = onOpenMedia,
            width = 128.dp,
            showSubtitle = false,
            modifier = Modifier.fillMaxWidth()
        )
        if (isPlayableSource) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onStream,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    modifier = Modifier
                        .weight(1f)
                        .height(32.dp)
                        .testTag("search_stream_${sourceName}_${media.id}")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Stream ${media.title} from $sourceName",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Stream",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
                if (media.type != MediaType.LIVETV) {
                    Surface(
                        onClick = onDownload,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("search_download_${sourceName}_${media.id}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Download ${media.title} from $sourceName",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchProviderErrorBanner(
    sourceName: String,
    errorMessage: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "$sourceName: $errorMessage",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onRetry) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Retry", fontWeight = FontWeight.Bold)
            }
        }
    }
}

