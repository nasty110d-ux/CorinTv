package com.example.ui

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.data.CorinUserStore
import com.example.core.data.local.CorinPreferences
import com.example.core.data.local.OfflineDownloadEntity
import com.example.core.data.local.OfflineDownloadManager
import com.example.core.data.local.PreferencesManager
import com.example.core.model.CanonicalMedia
import com.example.core.model.EpisodeItem
import com.example.core.model.GroupedSearchBundle
import com.example.core.model.IptvChannel
import com.example.core.model.MediaSourceDoc
import com.example.core.model.MediaType
import com.example.core.model.PlayerLaunchRequest
import com.example.core.model.SkipInterval
import com.example.core.model.SourceStreamDiagnostic
import com.example.core.model.SourceType
import com.example.core.model.StreamCandidate
import com.example.core.model.TrackingStatus
import com.example.core.model.UserProfileDoc
import com.example.core.model.WatchProgressDoc
import com.example.core.model.WatchlistItemDoc
import com.example.core.security.ProfilePinHasher
import com.example.core.security.SafeUrlValidator
import com.example.core.sources.CountryIptvEntry
import com.example.core.sources.ExtensionMarketEngine
import com.example.core.sources.ExtensionMarketSnapshot
import com.example.core.sources.HomeCatalogBundle
import com.example.core.sources.MarketExtensionItem
import com.example.core.sources.MediaCatalogRepository
import com.example.core.sources.NuvioJsRunner
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ProviderRuntimeHealth
import com.example.core.sources.ReadOnlyRepoSummary
import com.example.core.sources.ResolutionOrder
import com.example.core.sources.SmartLinkClassifier
import com.example.core.sources.SmartStreamRanker
import com.example.core.sources.WiderProvidersEngine
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class DetailUiState(
    val media: CanonicalMedia,
    val isLoadingDetail: Boolean = true,
    val isResolvingStreams: Boolean = false,
    val resolvedStreams: List<StreamCandidate> = emptyList(),
    val streamDiagnostics: List<SourceStreamDiagnostic> = emptyList(),
    val selectedEpisode: EpisodeItem? = null,
    val preferredSourceFilter: String = "All Sources"
)

data class ExploreFilterState(
    val section: String = "Films & shows",
    val genre: String? = null,
    val year: String? = null,
    val minRating: Double? = null,
    val language: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class CorinViewModel(
    private val currentUserId: String,
    private val cloudRepo: CorinUserStore,
    private val catalogRepo: MediaCatalogRepository,
    private val downloadManager: OfflineDownloadManager,
    private val preferencesManager: PreferencesManager
) : ViewModel() {

    val preferences: StateFlow<CorinPreferences> = preferencesManager.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), CorinPreferences())

    val profilesState: StateFlow<UiState<List<UserProfileDoc>>> =
        combine(cloudRepo.observeProfiles(currentUserId), preferences) { list, prefs ->
            list.map { profile ->
                val localHash = prefs.localProfilePinHashes[profile.id]
                if (!localHash.isNullOrBlank()) profile.copy(pinCode = localHash) else profile
            }
        }
            .map<List<UserProfileDoc>, UiState<List<UserProfileDoc>>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load profiles")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val watchlistState: StateFlow<UiState<List<WatchlistItemDoc>>> =
        cloudRepo.observeWatchlist(currentUserId)
            .map<List<WatchlistItemDoc>, UiState<List<WatchlistItemDoc>>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load watchlist")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val progressState: StateFlow<UiState<List<WatchProgressDoc>>> =
        cloudRepo.observeProgress(currentUserId)
            .map<List<WatchProgressDoc>, UiState<List<WatchProgressDoc>>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load watch history")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val sourcesState: StateFlow<UiState<List<MediaSourceDoc>>> =
        combine(cloudRepo.observeSources(currentUserId), preferences) { list, prefs ->
            list.map { source ->
                val localUrl = prefs.localSourceUrlOverrides[source.id]
                    ?: prefs.localSourceUrlOverrides[SafeUrlValidator.stripCredentialsForCloudSync(source.url).lowercase()]
                if (!localUrl.isNullOrBlank()) source.copy(url = localUrl) else source
            }
        }
            .map<List<MediaSourceDoc>, UiState<List<MediaSourceDoc>>> { UiState.Success(it) }
            .catch { error -> emit(unwrapFirestoreError(error, "Failed to load sources")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val downloadsState: StateFlow<List<OfflineDownloadEntity>> = preferences
        .flatMapLatest { prefs -> downloadManager.observeDownloads(prefs.activeProfileId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val pausedProviders: StateFlow<List<ProviderRuntimeHealth>> = catalogRepo.providerHealth.healthState
        .map { map -> map.values.filter { it.autoPaused }.sortedBy { it.providerName.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _homeState = MutableStateFlow<UiState<HomeCatalogBundle>>(UiState.Loading)
    val homeState: StateFlow<UiState<HomeCatalogBundle>> = _homeState.asStateFlow()

    private val _activeHomeProvider = MutableStateFlow("All Sources")
    val activeHomeProvider: StateFlow<String> = _activeHomeProvider.asStateFlow()

    private val _exploreFilter = MutableStateFlow(ExploreFilterState())
    val exploreFilter: StateFlow<ExploreFilterState> = _exploreFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchCategory = MutableStateFlow<MediaType?>(null)
    val searchCategory: StateFlow<MediaType?> = _searchCategory.asStateFlow()

    private val _searchResults = MutableStateFlow<UiState<GroupedSearchBundle>>(UiState.Loading)
    val searchResults: StateFlow<UiState<GroupedSearchBundle>> = _searchResults.asStateFlow()

    private val _liveChannels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val liveChannels: StateFlow<List<IptvChannel>> = _liveChannels.asStateFlow()

    private val _isLoadingLiveTv = MutableStateFlow(false)
    val isLoadingLiveTv: StateFlow<Boolean> = _isLoadingLiveTv.asStateFlow()

    private val _detailState = MutableStateFlow<DetailUiState?>(null)
    val detailState: StateFlow<DetailUiState?> = _detailState.asStateFlow()

    private val _activePlayer = MutableStateFlow<PlayerLaunchRequest?>(null)
    val activePlayer: StateFlow<PlayerLaunchRequest?> = _activePlayer.asStateFlow()

    private val _activeSkipIntervals = MutableStateFlow<List<SkipInterval>>(emptyList())
    val activeSkipIntervals: StateFlow<List<SkipInterval>> = _activeSkipIntervals.asStateFlow()

    private val _sourceHealthMap = MutableStateFlow<Map<String, Pair<Boolean, Long>>>(emptyMap())
    val sourceHealthMap: StateFlow<Map<String, Pair<Boolean, Long>>> = _sourceHealthMap.asStateFlow()

    private val _isCheckingHealth = MutableStateFlow(false)
    val isCheckingHealth: StateFlow<Boolean> = _isCheckingHealth.asStateFlow()

    private val _inspectedRepo = MutableStateFlow<Pair<MediaSourceDoc, ReadOnlyRepoSummary?>?>(null)
    val inspectedRepo: StateFlow<Pair<MediaSourceDoc, ReadOnlyRepoSummary?>?> = _inspectedRepo.asStateFlow()

    private val _isInspectingRepo = MutableStateFlow(false)
    val isInspectingRepo: StateFlow<Boolean> = _isInspectingRepo.asStateFlow()

    private val _marketSnapshot = MutableStateFlow(
        ExtensionMarketSnapshot(
            extensions = ExtensionMarketEngine.starterDiscoverExtensions(),
            repos = emptyList(),
            totalRawExtensionCount = ExtensionMarketEngine.starterDiscoverExtensions().size
        )
    )
    val marketSnapshot: StateFlow<ExtensionMarketSnapshot> = _marketSnapshot.asStateFlow()

    private val _isLoadingMarket = MutableStateFlow(false)
    val isLoadingMarket: StateFlow<Boolean> = _isLoadingMarket.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var searchJob: Job? = null
    private var activeSearchExecutionJob: Job? = null
    private var homeRefreshJob: Job? = null
    private var marketRefreshJob: Job? = null
    private var lastCatalogSignature: String? = null
    private var lastRepoSignature: String? = null

    init {
        viewModelScope.launch {
            runCatching { downloadManager.reconcileStaleDownloads() }
        }
        viewModelScope.launch {
            val initialPrefs = preferencesManager.preferencesFlow.first()
            cloudRepo.ensureDefaultData(
                userId = currentUserId,
                seedDefaultCatalog = !initialPrefs.defaultSourcesSeeded
            )
            if (!initialPrefs.defaultSourcesSeeded) {
                preferencesManager.markDefaultSourcesSeeded()
            }
        }
        viewModelScope.launch {
            sourcesState.collect { state ->
                if (state is UiState.Success) {
                    val sources = state.data
                    refreshLiveChannels(sources)
                    val catalogSignature = sources
                        .filter {
                            it.enabled && (
                                SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON ||
                                    SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW ||
                                    catalogRepo.isOfficialAllInOneSource(it)
                                )
                        }
                        .sortedBy { it.id }
                        .joinToString("|") { "${it.id}:${it.url}:${it.name}" }
                    if (catalogSignature != lastCatalogSignature) {
                        lastCatalogSignature = catalogSignature
                        val activeNames = sources.filter { it.enabled }.map { it.name }.toSet()
                        if (_activeHomeProvider.value != "All Sources" &&
                            _activeHomeProvider.value !in activeNames
                        ) {
                            _activeHomeProvider.value = "All Sources"
                        }
                        refreshHome(sources)
                        performSearch(_searchQuery.value, _searchCategory.value, sources)
                    }
                    val repoSignature = sources
                        .filter { SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW && !it.url.contains("#") }
                        .sortedBy { it.id }
                        .joinToString("|") { "${it.id}:${it.url}:${it.enabled}" }
                    if (repoSignature != lastRepoSignature) {
                        lastRepoSignature = repoSignature
                        refreshExtensionMarket(sources)
                    }
                }
            }
        }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    private fun postBanner(message: String) {
        _statusBanner.value = message
    }

    fun selectHomeProvider(providerName: String) {
        _activeHomeProvider.value = providerName
        if (providerName != "All Sources") {
            val bundle = (_homeState.value as? UiState.Success)?.data
            val isCinemetaChoice = providerName.contains("cinemeta", ignoreCase = true) ||
                providerName.contains("official", ignoreCase = true)
            val hasMatches = bundle != null && (
                bundle.spotlight +
                    bundle.trendingMovies +
                    bundle.popularSeries +
                    bundle.asianDramas +
                    bundle.trendingAnime
                ).any { media ->
                    if (isCinemetaChoice) {
                        media.sourceOrigin.contains("cinemeta", ignoreCase = true) ||
                            media.sourceOrigin.contains("anilist", ignoreCase = true) ||
                            media.sourceOrigin.equals(providerName, ignoreCase = true)
                    } else {
                        media.sourceOrigin.equals(providerName, ignoreCase = true)
                    }
                }
            if (!hasMatches) {
                refreshHome()
            }
        }
    }

    fun updateExploreFilter(transform: (ExploreFilterState) -> ExploreFilterState) {
        _exploreFilter.value = transform(_exploreFilter.value)
    }

    fun clearExploreFilters() {
        _exploreFilter.value = ExploreFilterState(section = _exploreFilter.value.section)
    }

    fun refreshHome(
        sources: List<MediaSourceDoc> = currentSources(),
        forceRefresh: Boolean = false
    ) {
        homeRefreshJob?.cancel()
        homeRefreshJob = viewModelScope.launch {
            val hasCatalogs = catalogRepo.enabledCatalogAddons(sources).isNotEmpty()
            if (!hasCatalogs) {
                _homeState.value = UiState.Success(HomeCatalogBundle())
                return@launch
            }
            _homeState.value = UiState.Loading
            try {
                val bundle = catalogRepo.loadHomeCatalog(sources, forceRefresh = forceRefresh)
                _homeState.value = UiState.Success(bundle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CorinVM", "Home load error: ${e.message}")
                _homeState.value = UiState.Error(e.localizedMessage ?: "Failed to load catalog")
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(260L)
            if (query.trim().length >= 2) {
                preferencesManager.recordRecentSearch(query)
            }
            performSearch(query, _searchCategory.value)
        }
    }

    fun clearRecentSearches() {
        viewModelScope.launch {
            preferencesManager.clearRecentSearches()
        }
    }

    fun updateSearchCategory(type: MediaType?) {
        _searchCategory.value = type
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            performSearch(_searchQuery.value, type)
        }
    }

    fun retrySearch() {
        catalogRepo.clearAllCaches()
        performSearch(_searchQuery.value, _searchCategory.value, currentSources())
    }

    private fun performSearch(
        query: String,
        category: MediaType?,
        sources: List<MediaSourceDoc> = currentSources()
    ) {
        activeSearchExecutionJob?.cancel()
        activeSearchExecutionJob = viewModelScope.launch {
            val clean = query.trim()
            val hasCatalog = catalogRepo.enabledCatalogAddons(sources).isNotEmpty()
            val hasLiveMatch = clean.isNotBlank() && _liveChannels.value.isNotEmpty()
            if (!hasCatalog && !hasLiveMatch) {
                val browseOnly = sources
                    .filter {
                        it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW &&
                            !catalogRepo.isExecutableNuvioSubProvider(it)
                    }
                    .map { it.name }
                    .distinct()
                _searchResults.value = UiState.Success(
                    GroupedSearchBundle(
                        query = clean,
                        searchedSourceCount = 0,
                        matchedSourceCount = 0,
                        groups = emptyList(),
                        browseOnlyRepoNames = browseOnly,
                        isSearchingMore = false
                    )
                )
                return@launch
            }
            _searchResults.value = UiState.Loading
            try {
                val bundle = catalogRepo.groupedSearchProgressive(
                    query = query,
                    categoryFilter = category,
                    userSources = sources,
                    liveChannels = _liveChannels.value,
                    onPartialUpdate = { partial ->
                        _searchResults.value = UiState.Success(partial)
                    }
                )
                _searchResults.value = UiState.Success(bundle)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _searchResults.value = UiState.Error(e.localizedMessage ?: "Search failed")
            }
        }
    }

    fun refreshLiveChannels(sources: List<MediaSourceDoc> = currentSources()) {
        viewModelScope.launch {
            _isLoadingLiveTv.value = true
            try {
                _liveChannels.value = catalogRepo.loadLiveChannels(sources)
            } finally {
                _isLoadingLiveTv.value = false
            }
        }
    }

    fun toggleCountryPlaylist(country: CountryIptvEntry) {
        viewModelScope.launch {
            val existing = currentSources().firstOrNull {
                it.url.equals(country.m3uUrl, ignoreCase = true)
            }
            if (existing != null) {
                cloudRepo.removeSource(existing.id)
                postBanner("Removed ${country.name} live channels")
            } else {
                val res = cloudRepo.addSource(
                    name = country.name,
                    sourceType = SourceType.IPTV_M3U,
                    url = country.m3uUrl,
                    description = "Public free channels from iptv-org (${country.name})",
                    priority = 15
                )
                if (res.isSuccess) {
                    postBanner("Added ${country.flag} ${country.name} live channels")
                } else {
                    postBanner("Could not add ${country.name}: ${res.exceptionOrNull()?.localizedMessage}")
                }
            }
        }
    }

    fun openMediaDetail(
        media: CanonicalMedia,
        preferredSourceFilter: String = "All Sources"
    ) {
        val instantCandidates = if (!media.directStreamUrl.isNullOrBlank()) {
            listOf(
                StreamCandidate(
                    id = "direct_${media.id}",
                    title = media.title,
                    streamUrl = media.directStreamUrl,
                    sourceName = media.sourceOrigin,
                    quality = if (media.directStreamUrl.contains("m3u8", ignoreCase = true)) "HLS" else "Unknown",
                    latencyMs = 0L,
                    isHealthy = false
                )
            )
        } else emptyList()

        _detailState.value = DetailUiState(
            media = media,
            isLoadingDetail = true,
            isResolvingStreams = true,
            selectedEpisode = media.episodes.firstOrNull(),
            resolvedStreams = instantCandidates,
            preferredSourceFilter = preferredSourceFilter
        )
        // Fire stream resolution immediately in parallel with metadata loading so Play is ready right away!
        viewModelScope.launch {
            resolveStreamsForDetail(media, media.episodes.firstOrNull())
        }
        viewModelScope.launch {
            val full = try {
                catalogRepo.loadFullDetail(media, currentSources())
            } catch (_: Exception) {
                media
            }
            val current = _detailState.value
            if (current != null && current.media.id == media.id) {
                val selectedEp = current.selectedEpisode ?: full.episodes.firstOrNull()
                _detailState.value = current.copy(
                    media = full,
                    isLoadingDetail = false,
                    selectedEpisode = selectedEp
                )
                if (current.resolvedStreams.isEmpty() && full.imdbId != media.imdbId) {
                    resolveStreamsForDetail(full, selectedEp)
                }
            }
        }
    }

    fun selectEpisodeInDetail(episode: EpisodeItem) {
        val current = _detailState.value ?: return
        _detailState.value = current.copy(selectedEpisode = episode, isResolvingStreams = true)
        viewModelScope.launch {
            resolveStreamsForDetail(current.media, episode)
        }
    }

    fun retryStreamsInDetail() {
        val current = _detailState.value ?: return
        catalogRepo.clearAllCaches()
        _detailState.value = current.copy(isResolvingStreams = true)
        viewModelScope.launch {
            resolveStreamsForDetail(current.media, current.selectedEpisode)
        }
    }

    private suspend fun resolveStreamsForDetail(media: CanonicalMedia, episode: EpisodeItem?) {
        val resolution = try {
            catalogRepo.resolveStreamsWithDiagnostics(media, episode, currentSources())
        } catch (_: Exception) {
            com.example.core.model.StreamResolutionResult()
        }
        val ranked = rankWithPreferences(resolution.candidates)
        val current = _detailState.value
        if (current != null && current.media.id == media.id) {
            _detailState.value = current.copy(
                isResolvingStreams = false,
                resolvedStreams = ranked,
                streamDiagnostics = resolution.diagnostics
            )
        }
    }

    private fun rankWithPreferences(candidates: List<StreamCandidate>): List<StreamCandidate> {
        val prefs = preferences.value
        return SmartStreamRanker.rankCandidates(
            candidates = candidates,
            resolutionOrder = ResolutionOrder.fromKey(prefs.resolutionOrder),
            preferredAudioCode = prefs.preferredAudioLanguage
        )
    }

    fun closeDetail() {
        _detailState.value = null
    }

    suspend fun probeCandidateReachability(candidate: StreamCandidate): Pair<Boolean, Long> =
        catalogRepo.probeStreamReachability(candidate)

    fun launchPlayer(
        media: CanonicalMedia,
        episode: EpisodeItem? = null,
        candidates: List<StreamCandidate>,
        startPositionMs: Long = 0L,
        preserveExactOrder: Boolean = false
    ) {
        val prefs = preferences.value
        val orderedCandidates = if (preserveExactOrder) candidates else rankWithPreferences(candidates)
        val epNum = episode?.episodeNumber ?: 1
        val seasonNum = episode?.seasonNumber ?: 1
        val epTitle = episode?.let { "S${it.seasonNumber}E${it.episodeNumber} • ${it.title}" } ?: media.subtitle
        _activeSkipIntervals.value = emptyList()
        val baseRequest = PlayerLaunchRequest(
            mediaId = media.id,
            mediaType = media.type,
            title = media.title,
            episodeTitle = epTitle,
            posterUrl = media.posterUrl,
            backdropUrl = media.backdropUrl,
            seasonNumber = seasonNum,
            episodeNumber = epNum,
            startPositionMs = startPositionMs,
            malId = media.malId,
            candidates = orderedCandidates,
            episodes = media.episodes,
            isLive = media.type == MediaType.LIVETV,
            resolutionOrder = prefs.resolutionOrder,
            preferredAudioLanguage = prefs.preferredAudioLanguage
        )
        _activePlayer.value = baseRequest

        if (media.malId != null) {
            viewModelScope.launch {
                _activeSkipIntervals.value = catalogRepo.aniSkip.fetchSkipIntervals(media.malId, epNum)
            }
        }
        if (media.type != MediaType.LIVETV && media.type != MediaType.LOCAL) {
            viewModelScope.launch {
                val subs = catalogRepo.resolveExternalSubtitles(media, episode, currentSources())
                if (subs.isNotEmpty()) {
                    val current = _activePlayer.value
                    if (current != null && current.mediaId == baseRequest.mediaId &&
                        current.episodeNumber == baseRequest.episodeNumber
                    ) {
                        _activePlayer.value = current.copy(externalSubtitles = subs)
                    }
                }
            }
        }
    }

    /**
     * Triggered by "Look in other sources" inside the Cinema Player right-side drawer:
     * re-queries every enabled Stremio/Server provider and merges newly discovered streams.
     */
    fun lookInOtherSourcesForPlayer(currentRequest: PlayerLaunchRequest) {
        viewModelScope.launch {
            val activeDetailMedia = _detailState.value?.media?.takeIf { it.id == currentRequest.mediaId }
            val media = activeDetailMedia ?: CanonicalMedia(
                id = currentRequest.mediaId,
                type = currentRequest.mediaType,
                title = currentRequest.title,
                posterUrl = currentRequest.posterUrl,
                backdropUrl = currentRequest.backdropUrl,
                imdbId = currentRequest.mediaId.removePrefix("imdb_").takeIf { currentRequest.mediaId.startsWith("imdb_") },
                anilistId = currentRequest.mediaId.removePrefix("anilist_").toIntOrNull(),
                malId = currentRequest.malId,
                episodes = currentRequest.episodes
            )
            val ep = currentRequest.episodes.firstOrNull {
                it.seasonNumber == currentRequest.seasonNumber && it.episodeNumber == currentRequest.episodeNumber
            }
            val freshlyResolved = catalogRepo.resolveStreams(media, ep, currentSources())
            val merged = rankWithPreferences((currentRequest.candidates + freshlyResolved).distinctBy { it.streamUrl })
            val now = _activePlayer.value
            if (now != null && now.mediaId == currentRequest.mediaId) {
                _activePlayer.value = now.copy(candidates = merged)
                postBanner(
                    if (merged.size > currentRequest.candidates.size) {
                        "Found ${merged.size - currentRequest.candidates.size} additional stream(s)"
                    } else {
                        "Checked all active sources (${merged.size} stream${if (merged.size == 1) "" else "s"} ready)"
                    }
                )
            }
        }
    }

    fun launchLiveChannel(channel: IptvChannel) {
        val prefs = preferences.value
        val isAudioRadio = channel.groupTitle.contains("Radio", true) ||
            channel.groupTitle.contains("Podcast", true) ||
            channel.streamUrl.endsWith(".mp3", true) ||
            channel.streamUrl.endsWith(".aac", true)
        _activeSkipIntervals.value = emptyList()
        val candidate = StreamCandidate(
            id = channel.id,
            title = channel.name,
            streamUrl = channel.streamUrl,
            sourceName = channel.playlistName,
            quality = if (isAudioRadio) "LIVE AUDIO" else "LIVE HLS",
            isLive = true
        )
        _activePlayer.value = PlayerLaunchRequest(
            mediaId = channel.id,
            mediaType = MediaType.LIVETV,
            title = channel.name,
            episodeTitle = channel.currentProgram,
            posterUrl = channel.logoUrl,
            backdropUrl = channel.logoUrl,
            candidates = listOf(candidate),
            isLive = true,
            isAudioOnly = isAudioRadio,
            resolutionOrder = prefs.resolutionOrder,
            preferredAudioLanguage = prefs.preferredAudioLanguage
        )
    }

    fun playMediaOrOpenDetail(media: CanonicalMedia) {
        // Smart offline shortcut: if already downloaded, play immediately from local file!
        val offlineReady = downloadsState.value.firstOrNull {
            it.mediaId == media.id && it.status == "COMPLETED"
        }
        if (offlineReady != null) {
            launchFromOfflineDownload(offlineReady)
            return
        }
        val direct = media.directStreamUrl
        if (!direct.isNullOrBlank()) {
            viewModelScope.launch {
                val streams = catalogRepo.resolveStreams(media, null, currentSources())
                if (streams.isNotEmpty()) {
                    launchPlayer(media = media, episode = null, candidates = streams, startPositionMs = 0L)
                } else {
                    openMediaDetail(media)
                }
            }
        } else {
            openMediaDetail(media)
        }
    }

    fun streamFromSearchProvider(media: CanonicalMedia, providerName: String) {
        if (media.type == MediaType.LIVETV && !media.directStreamUrl.isNullOrBlank()) {
            val cand = StreamCandidate(
                id = "live_${media.id}",
                title = media.title,
                streamUrl = media.directStreamUrl,
                sourceName = providerName,
                quality = "LIVE HLS",
                isLive = true
            )
            launchPlayer(media = media, episode = null, candidates = listOf(cand), preserveExactOrder = true)
            return
        }
        postBanner("Resolving $providerName stream for \"${media.title}\"…")
        viewModelScope.launch {
            val fullMedia = runCatching { catalogRepo.loadFullDetail(media, currentSources()) }.getOrDefault(media)
            val firstEp = fullMedia.episodes.firstOrNull()
            val resolved = rankWithPreferences(catalogRepo.resolveStreams(fullMedia, firstEp, currentSources()))
            val matchingProvider = resolved.filter { it.sourceName.equals(providerName, ignoreCase = true) }
            val ordered = if (matchingProvider.isNotEmpty()) {
                matchingProvider + resolved.filterNot { it.sourceName.equals(providerName, ignoreCase = true) }
            } else {
                resolved
            }
            if (ordered.isNotEmpty()) {
                launchPlayer(media = fullMedia, episode = firstEp, candidates = ordered, preserveExactOrder = true)
            } else {
                openMediaDetail(fullMedia, preferredSourceFilter = providerName)
                postBanner("No stream found from $providerName")
            }
        }
    }

    fun downloadFromSearchProvider(media: CanonicalMedia, providerName: String) {
        postBanner("Checking downloadable links from $providerName…")
        viewModelScope.launch {
            val fullMedia = runCatching { catalogRepo.loadFullDetail(media, currentSources()) }.getOrDefault(media)
            val firstEp = fullMedia.episodes.firstOrNull()
            val resolved = rankWithPreferences(catalogRepo.resolveStreams(fullMedia, firstEp, currentSources()))
            val matchingProvider = resolved.filter { it.sourceName.equals(providerName, ignoreCase = true) }
            val chosen = (matchingProvider.firstOrNull { !SmartStreamRanker.isDashCandidate(it) }
                ?: matchingProvider.firstOrNull()
                ?: resolved.firstOrNull { !SmartStreamRanker.isDashCandidate(it) }
                ?: resolved.firstOrNull())
            if (chosen != null) {
                enqueueOfflineDownload(fullMedia, firstEp, chosen)
            } else {
                openMediaDetail(fullMedia, preferredSourceFilter = providerName)
                postBanner("No downloadable stream ready from $providerName")
            }
        }
    }

    fun playCustomStreamForDetail(media: CanonicalMedia, episode: EpisodeItem?, rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            postBanner("Enter a valid http:// or https:// stream URL")
            return
        }
        val candidate = StreamCandidate(
            id = "custom_${trimmed.hashCode()}",
            title = "${media.title} • Custom Stream",
            streamUrl = trimmed,
            sourceName = "Direct Link",
            quality = if (trimmed.contains("m3u8", ignoreCase = true)) "HLS" else "Unknown"
        )
        launchPlayer(media = media, episode = episode, candidates = listOf(candidate), preserveExactOrder = true)
    }

    fun playEpisodeFromPlayer(currentRequest: PlayerLaunchRequest, targetEpisode: EpisodeItem) {
        val activeDetailMedia = _detailState.value?.media
        val media = activeDetailMedia?.takeIf { it.id == currentRequest.mediaId } ?: CanonicalMedia(
            id = currentRequest.mediaId,
            type = currentRequest.mediaType,
            title = currentRequest.title,
            posterUrl = currentRequest.posterUrl,
            backdropUrl = currentRequest.backdropUrl,
            malId = currentRequest.malId,
            episodes = currentRequest.episodes
        )
        viewModelScope.launch {
            val resolved = catalogRepo.resolveStreams(media, targetEpisode, currentSources())
            val candidates = resolved.ifEmpty {
                targetEpisode.streamUrl?.let { url ->
                    listOf(
                        StreamCandidate(
                            id = "ep_${targetEpisode.id}",
                            title = targetEpisode.title,
                            streamUrl = url,
                            sourceName = "CorinTv",
                            quality = "Unknown"
                        )
                    )
                } ?: currentRequest.candidates
            }
            launchPlayer(media = media, episode = targetEpisode, candidates = candidates, startPositionMs = 0L)
        }
    }

    fun importLocalM3uPlaylist(displayName: String, content: String) {
        val cleanName = displayName.substringBeforeLast('.').ifBlank { "Local M3U" }
        val parsed = catalogRepo.iptvParser.parseM3uContent(content, cleanName)
        if (parsed.isEmpty()) {
            postBanner("No valid stream channels found in $displayName")
            return
        }
        _liveChannels.value = (parsed + _liveChannels.value).distinctBy { it.streamUrl }
        postBanner("Imported ${parsed.size} live channels from $cleanName")
    }

    fun launchLocalVideo(uri: Uri, displayName: String, isAudioOnly: Boolean = false) {
        val prefs = preferences.value
        _activeSkipIntervals.value = emptyList()
        val candidate = StreamCandidate(
            id = "local_${uri.hashCode()}",
            title = displayName,
            streamUrl = uri.toString(),
            sourceName = if (isAudioOnly) "Local Audio" else "Local Video",
            quality = if (isAudioOnly) "AUDIO" else "LOCAL",
            isLive = false
        )
        _activePlayer.value = PlayerLaunchRequest(
            mediaId = "local_${uri.toString().hashCode()}",
            mediaType = MediaType.LOCAL,
            title = displayName.substringBeforeLast('.').ifBlank { displayName },
            episodeTitle = if (isAudioOnly) "Local Music Player" else "Local Device Video",
            candidates = listOf(candidate),
            isLive = false,
            isAudioOnly = isAudioOnly,
            resolutionOrder = prefs.resolutionOrder,
            preferredAudioLanguage = prefs.preferredAudioLanguage
        )
    }

    fun launchFromProgress(progress: WatchProgressDoc) {
        val prefs = preferences.value
        if (progress.streamUrl.isBlank()) {
            openMediaDetail(
                CanonicalMedia(
                    id = progress.mediaId,
                    type = MediaType.fromRaw(progress.mediaType),
                    title = progress.title,
                    posterUrl = progress.posterUrl,
                    backdropUrl = progress.backdropUrl,
                    imdbId = progress.mediaId.removePrefix("imdb_").takeIf { progress.mediaId.startsWith("imdb_") },
                    anilistId = progress.mediaId.removePrefix("anilist_").toIntOrNull()
                )
            )
            return
        }
        val candidate = StreamCandidate(
            id = "resume_${progress.id}",
            title = progress.title,
            streamUrl = progress.streamUrl,
            sourceName = progress.sourceLabel.ifBlank { "Resume Stream" },
            quality = "Unknown",
            isLive = MediaType.fromRaw(progress.mediaType) == MediaType.LIVETV
        )
        _activeSkipIntervals.value = emptyList()
        _activePlayer.value = PlayerLaunchRequest(
            mediaId = progress.mediaId,
            mediaType = MediaType.fromRaw(progress.mediaType),
            title = progress.title,
            episodeTitle = progress.episodeTitle,
            posterUrl = progress.posterUrl,
            backdropUrl = progress.backdropUrl,
            seasonNumber = progress.seasonNumber.toInt(),
            episodeNumber = progress.episodeNumber.toInt(),
            startPositionMs = if (progress.completed) 0L else progress.positionMs,
            candidates = listOf(candidate),
            isLive = MediaType.fromRaw(progress.mediaType) == MediaType.LIVETV,
            resolutionOrder = prefs.resolutionOrder,
            preferredAudioLanguage = prefs.preferredAudioLanguage
        )
    }

    fun launchFromOfflineDownload(download: OfflineDownloadEntity) {
        val prefs = preferences.value
        val localFile = if (download.localFilePath.isNotBlank()) java.io.File(download.localFilePath) else null
        val playUri = if (localFile != null && localFile.exists() && localFile.length() > 64L) {
            Uri.fromFile(localFile).toString()
        } else {
            download.streamUrl
        }
        val candidate = StreamCandidate(
            id = "offline_${download.id}",
            title = download.title,
            streamUrl = playUri,
            sourceName = "Offline Download",
            quality = "OFFLINE"
        )
        _activeSkipIntervals.value = emptyList()
        _activePlayer.value = PlayerLaunchRequest(
            mediaId = download.mediaId,
            mediaType = MediaType.fromRaw(download.mediaType),
            title = download.title,
            episodeTitle = download.episodeTitle.ifBlank { "Offline Playback" },
            posterUrl = download.posterUrl,
            candidates = listOf(candidate),
            resolutionOrder = prefs.resolutionOrder,
            preferredAudioLanguage = prefs.preferredAudioLanguage
        )
    }

    fun savePlaybackProgress(
        request: PlayerLaunchRequest,
        positionMs: Long,
        durationMs: Long,
        activeStream: StreamCandidate?
    ) {
        if (request.mediaType == MediaType.LOCAL) return
        viewModelScope.launch {
            cloudRepo.saveWatchProgress(
                profileId = preferences.value.activeProfileId,
                mediaId = request.mediaId,
                mediaType = request.mediaType,
                title = request.title,
                episodeTitle = request.episodeTitle,
                posterUrl = request.posterUrl,
                backdropUrl = request.backdropUrl,
                seasonNumber = request.seasonNumber,
                episodeNumber = request.episodeNumber,
                positionMs = positionMs,
                durationMs = durationMs,
                streamUrl = activeStream?.streamUrl.orEmpty(),
                sourceLabel = activeStream?.sourceName.orEmpty()
            )
        }
    }

    fun closePlayer() {
        _activePlayer.value = null
    }

    fun saveToWatchlist(
        media: CanonicalMedia,
        status: TrackingStatus,
        favorite: Boolean = false,
        episodesWatched: Int = 0
    ) {
        viewModelScope.launch {
            val result = cloudRepo.upsertWatchlistItem(
                profileId = preferences.value.activeProfileId,
                media = media,
                status = status,
                favorite = favorite,
                episodesWatched = episodesWatched
            )
            if (result.isSuccess) {
                postBanner("Saved \"${media.title}\" to My list")
            } else {
                postBanner("Could not update library: ${result.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun removeFromWatchlist(itemId: String) {
        viewModelScope.launch {
            val res = cloudRepo.removeWatchlistItem(itemId)
            if (res.isSuccess) postBanner("Removed from My list")
        }
    }

    fun removeProgressItem(progressId: String) {
        viewModelScope.launch {
            cloudRepo.removeProgress(progressId)
        }
    }

    fun clearAllWatchProgress() {
        val activeProfileId = preferences.value.activeProfileId
        val items = (progressState.value as? UiState.Success)?.data
            ?.filter { it.profileId == activeProfileId }
            .orEmpty()
        if (items.isEmpty()) return
        viewModelScope.launch {
            items.forEach { cloudRepo.removeProgress(it.id) }
            postBanner("Cleared Keep watching history")
        }
    }

    // Custom Library Collections
    fun createCustomCollection(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            preferencesManager.createCollection(clean)
            postBanner("Created collection \"$clean\"")
        }
    }

    fun deleteCustomCollection(name: String) {
        viewModelScope.launch {
            preferencesManager.deleteCollection(name)
            postBanner("Deleted collection \"$name\"")
        }
    }

    fun toggleMediaInCollection(collectionName: String, mediaId: String) {
        viewModelScope.launch {
            preferencesManager.toggleMediaInCollection(collectionName, mediaId)
        }
    }

    fun enqueueOfflineDownload(media: CanonicalMedia, episode: EpisodeItem?, candidate: StreamCandidate) {
        val activeProfile = currentActiveProfile()
        val autoDeleteHours = activeProfile?.autoDeleteHours ?: 48L
        val resOrder = preferences.value.resolutionOrder
        val allDetailStreams = _detailState.value?.resolvedStreams.orEmpty()
        val primary = if (!SmartStreamRanker.isDashCandidate(candidate)) {
            candidate
        } else {
            allDetailStreams.firstOrNull { !SmartStreamRanker.isDashCandidate(it) } ?: candidate
        }

        val dlId = "${preferences.value.activeProfileId}_${media.id}_${episode?.episodeNumber ?: 0}"
        viewModelScope.launch {
            val result = downloadManager.scheduleDownload(
                id = dlId,
                profileId = preferences.value.activeProfileId,
                mediaId = media.id,
                mediaType = media.type.name,
                title = media.title,
                episodeTitle = episode?.let { "S${it.seasonNumber}E${it.episodeNumber} • ${it.title}" } ?: media.year,
                posterUrl = media.posterUrl,
                streamUrl = primary.streamUrl,
                autoDeleteHours = autoDeleteHours,
                headers = primary.headers,
                resolutionOrder = resOrder
            )
            if (result.isSuccess) {
                postBanner("Queued \"${media.title}\" for background download")
            } else {
                postBanner("Could not start download: ${result.exceptionOrNull()?.localizedMessage ?: "Unsupported link"}")
            }
        }
    }

    fun retryOfflineDownload(download: OfflineDownloadEntity) {
        val activeProfile = currentActiveProfile()
        val autoDeleteHours = activeProfile?.autoDeleteHours ?: 48L
        val resOrder = preferences.value.resolutionOrder
        val savedHeaders = OfflineDownloadManager.decodeHeaders(download.headersJson)
        viewModelScope.launch {
            val res = downloadManager.scheduleDownload(
                id = download.id,
                profileId = download.profileId,
                mediaId = download.mediaId,
                mediaType = download.mediaType,
                title = download.title,
                episodeTitle = download.episodeTitle,
                posterUrl = download.posterUrl,
                streamUrl = download.streamUrl,
                autoDeleteHours = autoDeleteHours,
                headers = savedHeaders,
                resolutionOrder = resOrder
            )
            if (res.isSuccess) {
                postBanner("Queued \"${download.title}\" to retry")
            } else {
                postBanner("Could not retry download: ${res.exceptionOrNull()?.localizedMessage ?: "Unsupported link"}")
            }
        }
    }

    fun cancelOfflineDownload(id: String) {
        viewModelScope.launch {
            downloadManager.cancelDownload(id)
            postBanner("Cancelled download")
        }
    }

    fun deleteOfflineDownload(id: String) {
        viewModelScope.launch {
            downloadManager.removeDownload(id)
            postBanner("Removed offline download")
        }
    }

    fun runExpirySweepNow() {
        viewModelScope.launch {
            val count = downloadManager.runManualExpirySweep()
            postBanner(
                if (count > 0) "Cleaned up $count expired download(s)"
                else "No expired downloads to clean up"
            )
        }
    }

    fun importSmartLink(rawUrl: String, customName: String = "") {
        val classified = SmartLinkClassifier.classify(rawUrl)
        if (classified == null) {
            postBanner("Enter a URL or short code (e.g. opensubtitles, radio, iptv-in)")
            return
        }
        viewModelScope.launch {
            val duplicate = currentSources().firstOrNull {
                it.url.equals(classified.normalizedUrl, ignoreCase = true)
            }
            if (duplicate != null) {
                postBanner("\"${duplicate.name}\" is already in your extensions")
                return@launch
            }

            // CloudStream & Nuvio Repositories -> load into Extension Market for browsing and managing sub-providers
            if (classified.isUnsupportedBinaryRepo || classified.sourceType == SourceType.REPO_PREVIEW) {
                val repoMeta = catalogRepo.widerProviders.inspectReadOnlyRepo(classified.normalizedUrl)
                val repoName = customName.trim().ifBlank { repoMeta?.name ?: classified.suggestedName }
                val countLabel = repoMeta?.extensionCount?.takeIf { it > 0 }?.let { "$it sub-providers · " } ?: ""
                val desc = "${countLabel}Open in Repos to install or uninstall sub-providers"
                val res = cloudRepo.addSource(
                    name = repoName,
                    sourceType = SourceType.REPO_PREVIEW,
                    url = classified.normalizedUrl,
                    description = desc,
                    priority = 99
                )
                if (res.isSuccess) {
                    val countNote = repoMeta?.extensionCount?.takeIf { it > 0 }?.let { " ($it sub-providers)" } ?: ""
                    postBanner("Added \"$repoName\"$countNote to the Extension Market")
                } else {
                    postBanner("Could not add repository: ${res.exceptionOrNull()?.localizedMessage}")
                }
                return@launch
            }

            var resolvedName = customName.trim().ifBlank { classified.suggestedName }
            var resolvedDesc = classified.confidenceNote

            if (classified.sourceType == SourceType.STREMIO_ADDON) {
                val manifestResult = catalogRepo.stremio.inspectManifest(classified.normalizedUrl)
                val manifestInfo = manifestResult.getOrNull()
                if (manifestInfo != null && manifestInfo.isUnsupportedRepo) {
                    val repoMeta = catalogRepo.widerProviders.inspectReadOnlyRepo(classified.normalizedUrl)
                    val repoName = customName.trim().ifBlank { repoMeta?.name ?: manifestInfo.name }
                    val countLabel = repoMeta?.extensionCount?.takeIf { it > 0 }?.let { "$it sub-providers · " } ?: ""
                    val res = cloudRepo.addSource(
                        name = repoName,
                        sourceType = SourceType.REPO_PREVIEW,
                        url = classified.normalizedUrl,
                        description = "${countLabel}Open in Repos to install or uninstall sub-providers",
                        priority = 99
                    )
                    if (res.isSuccess) {
                        val countNote = repoMeta?.extensionCount?.takeIf { it > 0 }?.let { " ($it sub-providers)" } ?: ""
                        postBanner("Added \"$repoName\"$countNote to the Extension Market")
                    } else {
                        postBanner("Could not add repository: ${res.exceptionOrNull()?.localizedMessage}")
                    }
                    return@launch
                }
                if (manifestInfo == null && !classified.normalizedUrl.contains("manifest.json", true)) {
                    val directoryEntries = catalogRepo.widerProviders.fetchAddonDirectoryList(classified.normalizedUrl)
                    if (directoryEntries.isNotEmpty()) {
                        var addedCount = 0
                        directoryEntries.take(25).forEach { entry ->
                            val addRes = cloudRepo.addSource(
                                name = entry.name,
                                sourceType = SourceType.STREMIO_ADDON,
                                url = entry.manifestUrl,
                                description = entry.description.ifBlank { "Imported from add-on directory list" }
                            )
                            if (addRes.isSuccess) addedCount++
                        }
                        postBanner("Imported $addedCount Stremio add-on${if (addedCount == 1) "" else "s"} from list")
                        return@launch
                    }
                }
                if (manifestInfo != null) {
                    if (customName.isBlank()) resolvedName = manifestInfo.name
                    val caps = if (manifestInfo.resources.isNotEmpty()) {
                        " [${manifestInfo.resources.joinToString(", ")}]"
                    } else ""
                    resolvedDesc = "${manifestInfo.description.take(150)}$caps (${manifestInfo.latencyMs}ms)"
                }
            }

            val res = cloudRepo.addSource(
                name = resolvedName,
                sourceType = classified.sourceType,
                url = classified.normalizedUrl,
                description = resolvedDesc
            )
            if (res.isSuccess) {
                if (SafeUrlValidator.containsCredentialsOrTokens(classified.normalizedUrl)) {
                    val overrideKey = SafeUrlValidator.stripCredentialsForCloudSync(classified.normalizedUrl).lowercase()
                    preferencesManager.setLocalSourceUrlOverride(overrideKey, classified.normalizedUrl)
                }
                postBanner("Added ${classified.sourceType.label}: $resolvedName")
                if (classified.sourceType == SourceType.DIRECT_STREAM) {
                    launchLiveChannel(
                        IptvChannel(
                            id = "direct_play_${System.currentTimeMillis()}",
                            name = resolvedName,
                            streamUrl = classified.normalizedUrl,
                            groupTitle = "Direct",
                            currentProgram = "Direct Stream"
                        )
                    )
                }
            } else {
                postBanner("Failed to add source: ${res.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun toggleSource(sourceId: String, enabled: Boolean) {
        catalogRepo.clearAllCaches()
        viewModelScope.launch {
            cloudRepo.toggleSourceEnabled(sourceId, enabled)
        }
    }

    fun enableAllSources() {
        val disabled = currentSources().filterNot { it.enabled }
        if (disabled.isEmpty()) return
        catalogRepo.clearAllCaches()
        viewModelScope.launch {
            disabled.forEach { cloudRepo.toggleSourceEnabled(it.id, true) }
            postBanner("Enabled ${disabled.size} provider${if (disabled.size == 1) "" else "s"}")
        }
    }

    fun disableAllSources() {
        val enabled = currentSources().filter { it.enabled }
        if (enabled.isEmpty()) return
        catalogRepo.clearAllCaches()
        viewModelScope.launch {
            enabled.forEach { cloudRepo.toggleSourceEnabled(it.id, false) }
            postBanner("Disabled all providers")
        }
    }

    fun deleteSource(sourceId: String) {
        val target = currentSources().firstOrNull { it.id == sourceId }
        val targetName = target?.name
        if (_inspectedRepo.value?.first?.id == sourceId) {
            _inspectedRepo.value = null
        }
        catalogRepo.clearAllCaches()
        viewModelScope.launch {
            cloudRepo.removeSource(sourceId)
            preferencesManager.setLocalSourceUrlOverride(sourceId, null)
            target?.url?.let {
                preferencesManager.setLocalSourceUrlOverride(
                    SafeUrlValidator.stripCredentialsForCloudSync(it).lowercase(),
                    null
                )
            }
            postBanner(if (!targetName.isNullOrBlank()) "Removed \"$targetName\"" else "Source removed")
        }
    }

    fun setAllowLegacyHttpSources(enabled: Boolean) {
        viewModelScope.launch {
            preferencesManager.setAllowLegacyHttpSources(enabled)
            catalogRepo.clearAllCaches()
            postBanner(
                if (enabled) "Legacy HTTP sources enabled"
                else "HTTPS-only mode enabled"
            )
        }
    }

    fun resetPausedProviders() {
        catalogRepo.providerHealth.resetAll()
        catalogRepo.clearAllCaches()
        postBanner("Re-enabled paused providers")
    }

    fun inspectRepoSource(source: MediaSourceDoc) {
        _inspectedRepo.value = source to null
        _isInspectingRepo.value = true
        viewModelScope.launch {
            try {
                val existingRepo = _marketSnapshot.value.repos.firstOrNull { it.sourceId == source.id }
                val (repoInfo, entries) = if (existingRepo != null && existingRepo.subProviders.isNotEmpty()) {
                    existingRepo to existingRepo.subProviders
                } else {
                    val fetched = catalogRepo.marketEngine.fetchSingleRepoEntries(source)
                    if (fetched.second.isNotEmpty()) {
                        val current = _marketSnapshot.value
                        val updatedRepos = current.repos.filterNot { it.sourceId == source.id } + fetched.first
                        val mergedExt = ExtensionMarketEngine.aggregateAndRankExtensions(
                            updatedRepos.filter { it.enabled }.flatMap { it.subProviders } +
                                ExtensionMarketEngine.starterDiscoverExtensions()
                        )
                        _marketSnapshot.value = ExtensionMarketSnapshot(
                            extensions = mergedExt,
                            repos = updatedRepos,
                            totalRawExtensionCount = mergedExt.size
                        )
                    }
                    fetched
                }
                val summary = if (entries.isNotEmpty()) {
                    ReadOnlyRepoSummary(
                        name = repoInfo.name,
                        description = repoInfo.description,
                        iconUrl = repoInfo.iconUrl,
                        extensionCount = entries.size,
                        manifestUrl = repoInfo.url,
                        complianceNote = "Install or uninstall any sub-provider from this repository.",
                        entryNames = entries.map { it.name }
                    )
                } else {
                    catalogRepo.widerProviders.inspectReadOnlyRepo(source.url)
                }
                if (_inspectedRepo.value?.first?.id == source.id) {
                    _inspectedRepo.value = source to summary
                }
            } finally {
                _isInspectingRepo.value = false
            }
        }
    }

    fun dismissInspectedRepo() {
        _inspectedRepo.value = null
        _isInspectingRepo.value = false
    }

    fun probeSourceHealth(source: MediaSourceDoc) {
        viewModelScope.launch {
            val result = catalogRepo.stremio.probeUrlHealth(source.url)
            _sourceHealthMap.value = _sourceHealthMap.value + (source.id to result)
        }
    }

    fun probeAllSourcesHealth() {
        val list = currentSources()
        if (list.isEmpty()) return
        viewModelScope.launch {
            _isCheckingHealth.value = true
            try {
                val results = coroutineScope {
                    list.map { src ->
                        async { src.id to catalogRepo.stremio.probeUrlHealth(src.url) }
                    }.awaitAll().toMap()
                }
                _sourceHealthMap.value = _sourceHealthMap.value + results
                val onlineCount = results.values.count { it.first }
                postBanner("Health check: $onlineCount of ${list.size} providers reachable")
            } finally {
                _isCheckingHealth.value = false
            }
        }
    }

    fun refreshExtensionMarket(sources: List<MediaSourceDoc> = currentSources()) {
        marketRefreshJob?.cancel()
        marketRefreshJob = viewModelScope.launch {
            _isLoadingMarket.value = true
            try {
                val snapshot = catalogRepo.marketEngine.loadMarketSnapshot(sources)
                _marketSnapshot.value = snapshot
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CorinVM", "Market refresh error: ${e.message}")
            } finally {
                _isLoadingMarket.value = false
            }
        }
    }

    fun toggleOfficialAllInOne() {
        viewModelScope.launch {
            val existing = currentSources().firstOrNull {
                it.id == ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_ID ||
                    it.url.equals(ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_URL, ignoreCase = true)
            }
            if (existing != null) {
                val next = !existing.enabled
                cloudRepo.toggleSourceEnabled(existing.id, next)
                postBanner(
                    if (next) "CorinTv Official All-in-One enabled"
                    else "CorinTv Official All-in-One turned off"
                )
            } else {
                val res = cloudRepo.addSource(
                    name = "CorinTv Official",
                    sourceType = SourceType.STREMIO_ADDON,
                    url = ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_URL,
                    description = "Official all-in-one: Open Cinema HD films, Cinemeta & AniList discovery",
                    priority = 0
                )
                if (res.isSuccess) {
                    postBanner("CorinTv Official All-in-One enabled")
                } else {
                    postBanner("Could not enable official source: ${res.exceptionOrNull()?.localizedMessage}")
                }
            }
        }
    }

    fun installMarketExtension(item: MarketExtensionItem) {
        viewModelScope.launch {
            val existing = currentSources().firstOrNull {
                ExtensionMarketEngine.matchesExactSubProvider(it, item)
            }
            if (existing != null) {
                if (!existing.enabled) {
                    cloudRepo.toggleSourceEnabled(existing.id, true)
                    postBanner("Turned on \"${item.name}\"")
                } else {
                    postBanner("\"${item.name}\" is already installed")
                }
                return@launch
            }

            if (item.sourceType != SourceType.REPO_PREVIEW && item.isPlayableNative) {
                importSmartLink(item.installUrl, item.name)
            } else {
                val cats = item.categories.take(3).joinToString(" · ")
                val desc = buildString {
                    append("${item.engine.label} · ${item.repoName} · ${item.languageCode}")
                    if (cats.isNotBlank()) append(" · $cats")
                    if (item.description.isNotBlank()) append(" — ${item.description.take(100)}")
                }
                val res = cloudRepo.addSource(
                    name = item.name,
                    sourceType = SourceType.REPO_PREVIEW,
                    url = item.installUrl,
                    description = desc,
                    priority = 60
                )
                if (res.isSuccess) {
                    postBanner("Installed \"${item.name}\" (${item.engine.label})")
                } else {
                    postBanner("Could not install \"${item.name}\": ${res.exceptionOrNull()?.localizedMessage}")
                }
            }
        }
    }

    fun uninstallMarketExtension(item: MarketExtensionItem) {
        val sources = currentSources()
        val exactMatch = sources.firstOrNull {
            ExtensionMarketEngine.matchesExactSubProvider(it, item)
        }
        val fallbackMatch = exactMatch ?: sources.firstOrNull {
            ExtensionMarketEngine.matchesMarketItem(it, item)
        }
        if (fallbackMatch != null) {
            deleteSource(fallbackMatch.id)
        }
    }

    fun installAllRepoSubProviders(items: List<MarketExtensionItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val existingUrls = currentSources()
                .filterNot { ExtensionMarketEngine.isParentRepo(it) }
                .map { NuvioJsRunner.stripScriptQueryParam(it.url).lowercase() }
                .toMutableSet()
            var addedCount = 0
            items.forEach { item ->
                val cleanInstallUrl = NuvioJsRunner.stripScriptQueryParam(item.installUrl).lowercase()
                if (cleanInstallUrl in existingUrls) return@forEach
                val cats = item.categories.take(3).joinToString(" · ")
                val desc = buildString {
                    append("${item.engine.label} · ${item.repoName} · ${item.languageCode}")
                    if (cats.isNotBlank()) append(" · $cats")
                    if (item.description.isNotBlank()) append(" — ${item.description.take(100)}")
                }
                val res = cloudRepo.addSource(
                    name = item.name,
                    sourceType = SourceType.REPO_PREVIEW,
                    url = item.installUrl,
                    description = desc,
                    priority = 60
                )
                if (res.isSuccess) {
                    existingUrls.add(cleanInstallUrl)
                    addedCount++
                }
            }
            postBanner(
                if (addedCount > 0) "Installed $addedCount sub-provider${if (addedCount == 1) "" else "s"}"
                else "All sub-providers are already installed"
            )
        }
    }

    fun uninstallAllRepoSubProviders(items: List<MarketExtensionItem>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            val installed = currentSources().filterNot { ExtensionMarketEngine.isParentRepo(it) }
            val targetUrls = items.map { NuvioJsRunner.stripScriptQueryParam(it.installUrl).lowercase() }.toSet()
            val toRemove = installed.filter {
                NuvioJsRunner.stripScriptQueryParam(it.url).lowercase() in targetUrls
            }
            if (toRemove.isEmpty()) {
                postBanner("No sub-providers from this repository are installed")
                return@launch
            }
            var removedCount = 0
            toRemove.forEach { src ->
                if (cloudRepo.removeSource(src.id).isSuccess) {
                    removedCount++
                }
            }
            postBanner("Uninstalled $removedCount sub-provider${if (removedCount == 1) "" else "s"}")
        }
    }

    fun refreshAllExtensions() {
        catalogRepo.clearAllCaches()
        probeAllSourcesHealth()
        refreshExtensionMarket()
        refreshLiveChannels()
        refreshHome(forceRefresh = true)
    }

    fun createProfile(name: String, avatarKey: String, kidsMode: Boolean, pinCode: String?, autoDeleteHours: Long) {
        viewModelScope.launch {
            val hashedPin = pinCode?.trim()?.takeIf { it.isNotBlank() }?.let { ProfilePinHasher.hashPin(it) }
            val res = cloudRepo.createProfile(name, avatarKey, kidsMode, hashedPin, autoDeleteHours)
            res.onSuccess { newId ->
                if (!hashedPin.isNullOrBlank()) {
                    preferencesManager.setProfilePinHash(newId, hashedPin)
                }
                preferencesManager.setActiveProfile(newId)
                postBanner("Switched to profile \"$name\"")
            }.onFailure { err ->
                postBanner("Could not create profile: ${err.localizedMessage}")
            }
        }
    }

    fun selectProfile(profileId: String) {
        viewModelScope.launch {
            preferencesManager.setActiveProfile(profileId)
        }
    }

    fun deleteProfile(profileId: String) {
        val currentList = (profilesState.value as? UiState.Success)?.data.orEmpty()
        if (currentList.size <= 1) {
            postBanner("At least one profile must remain")
            return
        }
        val target = currentList.firstOrNull { it.id == profileId } ?: return
        viewModelScope.launch {
            val res = cloudRepo.deleteProfile(profileId)
            res.onSuccess {
                preferencesManager.setProfilePinHash(profileId, null)
                if (preferences.value.activeProfileId == profileId) {
                    val fallback = currentList.firstOrNull { it.id != profileId }
                    if (fallback != null) {
                        preferencesManager.setActiveProfile(fallback.id)
                    }
                }
                postBanner("Removed profile \"${target.name}\"")
            }.onFailure { err ->
                postBanner("Could not remove profile: ${err.localizedMessage}")
            }
        }
    }

    fun updateAutoDeleteHours(hours: Long) {
        val activeId = preferences.value.activeProfileId
        viewModelScope.launch {
            cloudRepo.updateProfileAutoDelete(activeId, hours)
            postBanner(if (hours > 0) "Auto-delete timer set to ${hours}h" else "Auto-delete timer disabled")
        }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setDarkTheme(enabled) }
    }

    fun setAccentPreset(preset: String) {
        viewModelScope.launch { preferencesManager.setAccentPreset(preset) }
    }

    fun setPreferredAudioLanguage(code: String) {
        viewModelScope.launch {
            preferencesManager.setPreferredAudioLanguage(code)
            val label = PreferredAudioOption.fromCode(code).label
            val curDetail = _detailState.value
            if (curDetail != null && curDetail.resolvedStreams.isNotEmpty()) {
                val reranked = SmartStreamRanker.rankCandidates(
                    candidates = curDetail.resolvedStreams,
                    resolutionOrder = ResolutionOrder.fromKey(preferences.value.resolutionOrder),
                    preferredAudioCode = code
                )
                _detailState.value = curDetail.copy(resolvedStreams = reranked)
            }
            val curPlayer = _activePlayer.value
            if (curPlayer != null) {
                _activePlayer.value = curPlayer.copy(preferredAudioLanguage = code)
            }
            postBanner("Audio sequence: ${PreferredAudioOption.fromCode(code).shortChainLabel()}")
        }
    }

    fun setResolutionOrder(orderKey: String) {
        viewModelScope.launch {
            preferencesManager.setResolutionOrder(orderKey)
            val order = ResolutionOrder.fromKey(orderKey)
            val curDetail = _detailState.value
            if (curDetail != null && curDetail.resolvedStreams.isNotEmpty()) {
                val reranked = SmartStreamRanker.rankCandidates(
                    candidates = curDetail.resolvedStreams,
                    resolutionOrder = order,
                    preferredAudioCode = preferences.value.preferredAudioLanguage
                )
                _detailState.value = curDetail.copy(resolvedStreams = reranked)
            }
            val curPlayer = _activePlayer.value
            if (curPlayer != null) {
                val reranked = SmartStreamRanker.rankCandidates(
                    candidates = curPlayer.candidates,
                    resolutionOrder = order,
                    preferredAudioCode = preferences.value.preferredAudioLanguage
                )
                _activePlayer.value = curPlayer.copy(
                    resolutionOrder = order.key,
                    candidates = reranked
                )
            }
            postBanner("Quality order: ${order.label}")
        }
    }

    fun setAutoUpdateExtensions(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setAutoUpdateExtensions(enabled) }
    }

    fun exportBackupSummaryJson(): String {
        val prefs = preferences.value
        val sources = currentSources()
        val watchlist = (watchlistState.value as? UiState.Success)?.data.orEmpty()
        val profiles = (profilesState.value as? UiState.Success)?.data.orEmpty()
        return org.json.JSONObject().apply {
            put("app", "CorinTv")
            put("exportedAt", System.currentTimeMillis())
            put("darkTheme", prefs.darkTheme)
            put("accentPreset", prefs.accentPreset)
            put("preferredAudioLanguage", prefs.preferredAudioLanguage)
            put("resolutionOrder", prefs.resolutionOrder)
            put("profilesCount", profiles.size)
            put("watchlistCount", watchlist.size)
            put("sourcesCount", sources.size)
            put("collections", org.json.JSONArray(prefs.customCollections.keys.toList()))
            put(
                "sources",
                org.json.JSONArray().apply {
                    sources.forEach { s ->
                        put(
                            org.json.JSONObject()
                                .put("name", s.name)
                                .put("type", s.sourceType)
                                .put("url", SafeUrlValidator.stripCredentialsForCloudSync(s.url))
                                .put("enabled", s.enabled)
                        )
                    }
                }
            )
        }.toString(2)
    }

    fun setLiveTvSpaceEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setLiveTvSpace(enabled) }
    }

    fun setAiringCalendarEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setAiringCalendar(enabled) }
    }

    fun setAutoNextEpisode(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setAutoNext(enabled) }
    }

    fun setAutoSkipIntro(enabled: Boolean) {
        viewModelScope.launch { preferencesManager.setAutoSkipIntro(enabled) }
    }

    fun setSubtitleScale(scale: Float) {
        viewModelScope.launch { preferencesManager.setSubtitleScale(scale) }
    }

    private fun currentSources(): List<MediaSourceDoc> =
        (sourcesState.value as? UiState.Success)?.data.orEmpty()

    private fun currentActiveProfile(): UserProfileDoc? {
        val list = (profilesState.value as? UiState.Success)?.data.orEmpty()
        return list.firstOrNull { it.id == preferences.value.activeProfileId } ?: list.firstOrNull()
    }

    private fun <T> unwrapFirestoreError(error: Throwable, fallback: String): UiState<T> {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w("CorinVM", fallback, root)
        return UiState.Error(root.message ?: fallback)
    }
}
