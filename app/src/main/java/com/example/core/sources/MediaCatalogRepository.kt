package com.example.core.sources

import com.example.core.model.AiringItem
import com.example.core.model.CanonicalMedia
import com.example.core.model.EpisodeItem
import com.example.core.model.GroupedSearchBundle
import com.example.core.model.IptvChannel
import com.example.core.model.MediaSourceDoc
import com.example.core.model.MediaType
import com.example.core.model.SearchSourceGroup
import com.example.core.model.SourceStreamDiagnostic
import com.example.core.model.SourceType
import com.example.core.model.StreamCandidate
import com.example.core.model.StreamHealthStatus
import com.example.core.model.StreamResolutionResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

data class HomeCatalogBundle(
    val spotlight: List<CanonicalMedia> = emptyList(),
    val openCinemaPlayable: List<CanonicalMedia> = emptyList(),
    val trendingMovies: List<CanonicalMedia> = emptyList(),
    val popularSeries: List<CanonicalMedia> = emptyList(),
    val asianDramas: List<CanonicalMedia> = emptyList(),
    val trendingAnime: List<CanonicalMedia> = emptyList(),
    val airingToday: List<AiringItem> = emptyList()
)

class MediaCatalogRepository(
    val aniList: AniListService = AniListService(),
    val stremio: StremioAddonClient = StremioAddonClient(),
    val iptvParser: IptvM3uParser = IptvM3uParser(),
    val aniSkip: AniSkipClient = AniSkipClient(),
    val widerProviders: WiderProvidersEngine = WiderProvidersEngine(),
    val marketEngine: ExtensionMarketEngine = ExtensionMarketEngine(),
    val nuvioRunner: NuvioJsRunner = NuvioJsRunner(null),
    val realTimeProviders: RealTimeProviderClient = RealTimeProviderClient(),
    val providerHealth: ProviderHealthTracker = ProviderHealthTracker()
) {

    private data class CachedHome(
        val bundle: HomeCatalogBundle,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private data class CachedResolution(
        val result: StreamResolutionResult,
        val timestampMs: Long = System.currentTimeMillis()
    )

    private val homeCache = ConcurrentHashMap<String, CachedHome>()
    private val streamCache = ConcurrentHashMap<String, CachedResolution>()

    fun clearAllCaches() {
        homeCache.clear()
        streamCache.clear()
        realTimeProviders.clearCaches()
        nuvioRunner.clearCaches()
    }

    /**
     * Built-in open-license cinema showcase (Blender Foundation Open Movies) with real,
     * reliable HD HLS & MP4 streams so CorinTv's Media3 Cinema Player works with 1 tap immediately.
     */
    fun openCinemaCatalog(): List<CanonicalMedia> = listOf(
        CanonicalMedia(
            id = "open_sintel",
            type = MediaType.MOVIE,
            title = "Sintel",
            subtitle = "Blender Open Cinema • Instant HD HLS",
            overview = "A lonely young woman, Sintel, helps and befriends a dragon whom she calls Scales. When he is kidnapped by an adult dragon, Sintel embarks on a perilous quest to find him.",
            posterUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/8/8f/Sintel_poster.jpg/640px-Sintel_poster.jpg",
            backdropUrl = "https://durian.blender.org/wp-content/uploads/2010/06/05.8b_comp_000272.jpg",
            year = "2010",
            rating = 8.4,
            genres = listOf("Fantasy", "Action", "Animation"),
            runtime = "15m",
            sourceOrigin = "Open Cinema",
            cast = listOf(
                com.example.core.model.CastMember("Halina Reijn", role = "Sintel"),
                com.example.core.model.CastMember("Thom Hoffman", role = "Shaman"),
                com.example.core.model.CastMember("Colin Levy", role = "Director"),
                com.example.core.model.CastMember("Ton Roosendaal", role = "Producer")
            ),
            directStreamUrl = "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8",
            studioOrCountry = "Blender Institute"
        ),
        CanonicalMedia(
            id = "open_tears_of_steel",
            type = MediaType.MOVIE,
            title = "Tears of Steel",
            subtitle = "Sci-Fi Open Cinema • Adaptive HLS",
            overview = "In an apocalyptic Amsterdam, a group of warriors and scientists gather at the Oude Kerk to stage a desperate technological event from the past to save the world from destructive robots.",
            posterUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4e/Tears_of_Steel_poster.jpg/640px-Tears_of_Steel_poster.jpg",
            backdropUrl = "https://mango.blender.org/wp-content/uploads/2012/09/02_thom_celia_bridge.jpg",
            year = "2012",
            rating = 8.1,
            genres = listOf("Sci-Fi", "Action", "Drama"),
            runtime = "12m",
            sourceOrigin = "Open Cinema",
            cast = listOf(
                com.example.core.model.CastMember("Derek de Lint", role = "Old Thom"),
                com.example.core.model.CastMember("Sergio Hasselbaink", role = "Barley"),
                com.example.core.model.CastMember("Rogier Schippers", role = "Captain"),
                com.example.core.model.CastMember("Ian Hubert", role = "Director")
            ),
            directStreamUrl = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
            studioOrCountry = "Blender Institute"
        ),
        CanonicalMedia(
            id = "open_big_buck_bunny",
            type = MediaType.MOVIE,
            title = "Big Buck Bunny",
            subtitle = "Open Animation • 1080p HLS + MP4",
            overview = "A gentle giant rabbit's peaceful morning in the forest is disrupted by three mischievous rodents, leading to an unforgettable woodland showdown.",
            posterUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c5/Big_buck_bunny_poster_big.jpg/640px-Big_buck_bunny_poster_big.jpg",
            backdropUrl = "https://peach.blender.org/wp-content/uploads/bbb-splash.png",
            year = "2008",
            rating = 8.2,
            genres = listOf("Comedy", "Animation", "Family"),
            runtime = "10m",
            sourceOrigin = "Open Cinema",
            cast = listOf(
                com.example.core.model.CastMember("Sacha Goedegebure", role = "Director"),
                com.example.core.model.CastMember("Jan Morgenstern", role = "Composer"),
                com.example.core.model.CastMember("Ton Roosendaal", role = "Producer")
            ),
            directStreamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            studioOrCountry = "Blender Institute"
        ),
        CanonicalMedia(
            id = "open_elephants_dream",
            type = MediaType.MOVIE,
            title = "Elephants Dream",
            subtitle = "Surreal Sci-Fi • Direct MP4",
            overview = "Two strange characters, Proog and Emo, explore a cavernous, seemingly infinite mechanical world where reality shifts with perception.",
            posterUrl = "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0c/Elephants_Dream_poster.jpg/640px-Elephants_Dream_poster.jpg",
            backdropUrl = "https://orange.blender.org/wp-content/themes/orange/images/media/gallery/s1_proog.jpg",
            year = "2006",
            rating = 7.8,
            genres = listOf("Sci-Fi", "Mystery", "Animation"),
            runtime = "11m",
            sourceOrigin = "Open Cinema",
            cast = listOf(
                com.example.core.model.CastMember("Tygo Gernandt", role = "Proog"),
                com.example.core.model.CastMember("Cas Jansen", role = "Emo"),
                com.example.core.model.CastMember("Bassam Kurdali", role = "Director")
            ),
            directStreamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
            studioOrCountry = "Orange Open Movie"
        )
    )

    fun isOfficialAllInOneSource(source: MediaSourceDoc): Boolean {
        return source.enabled && (
            source.id == ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_ID ||
                source.url.equals(ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_URL, ignoreCase = true)
            )
    }

    fun isCinemetaSource(source: MediaSourceDoc): Boolean {
        return source.enabled &&
            SourceType.fromRaw(source.sourceType) == SourceType.STREMIO_ADDON &&
            (source.url.contains("cinemeta", ignoreCase = true) ||
                source.id.contains("cinemeta", ignoreCase = true))
    }

    fun enabledCatalogAddons(userSources: List<MediaSourceDoc>): List<MediaSourceDoc> {
        return userSources.filter { src ->
            if (!src.enabled) return@filter false
            val type = SourceType.fromRaw(src.sourceType)
            isOfficialAllInOneSource(src) ||
                type == SourceType.REPO_PREVIEW ||
                (type == SourceType.STREMIO_ADDON && !src.url.contains("opensubtitles", ignoreCase = true))
        }
    }

    suspend fun loadHomeCatalog(
        userSources: List<MediaSourceDoc> = emptyList(),
        forceRefresh: Boolean = false
    ): HomeCatalogBundle = coroutineScope {
        val catalogAddons = enabledCatalogAddons(userSources)
        if (catalogAddons.isEmpty()) {
            return@coroutineScope HomeCatalogBundle()
        }

        val cacheKey = catalogAddons
            .sortedBy { it.id }
            .joinToString("|") { "${it.id}:${it.url}:${it.name}" }
        if (!forceRefresh) {
            homeCache[cacheKey]?.let { cached ->
                if (System.currentTimeMillis() - cached.timestampMs <= 90_000L) {
                    return@coroutineScope cached.bundle
                }
                homeCache.remove(cacheKey)
            }
        } else {
            homeCache.remove(cacheKey)
        }

        val hasCinemeta = catalogAddons.any { isCinemetaSource(it) || isOfficialAllInOneSource(it) }
        val customAddons = catalogAddons.filter {
            SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON &&
                !isCinemetaSource(it) &&
                !isOfficialAllInOneSource(it)
        }
        val activeRepoSubProviders = userSources.filter {
            it.enabled &&
                SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW &&
                !ExtensionMarketEngine.isParentRepo(it)
        }

        val moviesDeferred = if (hasCinemeta) {
            async {
                withTimeoutOrNull(7_000L) {
                    runCatching { stremio.fetchCinemetaCatalog("movie", "top", mediaTypeOverride = MediaType.MOVIE) }
                        .getOrDefault(emptyList())
                }.orEmpty()
            }
        } else null
        val seriesDeferred = if (hasCinemeta) {
            async {
                withTimeoutOrNull(7_000L) {
                    runCatching { stremio.fetchCinemetaCatalog("series", "top", mediaTypeOverride = MediaType.SERIES) }
                        .getOrDefault(emptyList())
                }.orEmpty()
            }
        } else null
        val dramaDeferred = if (hasCinemeta) {
            async {
                withTimeoutOrNull(7_000L) {
                    runCatching { stremio.fetchCinemetaCatalog("series", "top", "genre=Drama", MediaType.DRAMA) }
                        .getOrDefault(emptyList())
                }.orEmpty()
            }
        } else null
        val animeDeferred = if (hasCinemeta) {
            async {
                withTimeoutOrNull(7_000L) {
                    runCatching { aniList.fetchTrendingAnime(perPage = 16) }
                        .getOrDefault(emptyList())
                }.orEmpty()
            }
        } else null

        val customCatalogDeferred = customAddons.map { src ->
            async {
                withTimeoutOrNull(7_000L) {
                    runCatching { stremio.fetchCatalogsFromAddon(src.name, src.url) }
                        .getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        // Real-time Nuvio & CloudStream Home catalogs strictly isolated per matching provider (zero spoofing)
        val repoHomeDeferred = activeRepoSubProviders.map { src ->
            async {
                withTimeoutOrNull(7_000L) {
                    runCatching {
                        when {
                            RealTimeProviderClient.isMovieBoxProvider(src.name) ->
                                realTimeProviders.fetchMovieBoxHomeCatalog(src.name)
                            RealTimeProviderClient.isCastleProvider(src.name) ->
                                realTimeProviders.fetchCastleHomeCatalog(src.name)
                            RealTimeProviderClient.isAnimeProvider(src.name) ->
                                realTimeProviders.searchJikanAnime("", src.name)
                            else -> emptyList()
                        }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
        }

        val cinemetaMovies = moviesDeferred?.await().orEmpty()
        val cinemetaSeries = seriesDeferred?.await().orEmpty()
        val cinemetaDramas = dramaDeferred?.await().orEmpty()
        val cinemetaAnime = animeDeferred?.await().orEmpty()
        val customItems = customCatalogDeferred.awaitAll().flatten()
        val repoItems = repoHomeDeferred.awaitAll().flatten()

        val allExtraItems = customItems + repoItems
        val extraMovies = allExtraItems.filter { it.type == MediaType.MOVIE }
        val extraSeries = allExtraItems.filter { it.type == MediaType.SERIES }
        val extraDramas = allExtraItems.filter { it.type == MediaType.DRAMA }

        val movies = CatalogMetadataMatcher.deduplicateAndSynchronize(
            repoItems.filter { it.type == MediaType.MOVIE } + cinemetaMovies + customItems.filter { it.type == MediaType.MOVIE }
        )
        val series = CatalogMetadataMatcher.deduplicateAndSynchronize(
            repoItems.filter { it.type == MediaType.SERIES } + cinemetaSeries + customItems.filter { it.type == MediaType.SERIES }
        )
        val dramas = CatalogMetadataMatcher.deduplicateAndSynchronize(extraDramas + cinemetaDramas)
        val anime = CatalogMetadataMatcher.deduplicateAndSynchronize(
            repoItems.filter { it.type == MediaType.ANIME } + cinemetaAnime + customItems.filter { it.type == MediaType.ANIME }
        )

        val spotlight = CatalogMetadataMatcher.deduplicateAndSynchronize(
            buildList {
                repoItems.groupBy { it.sourceOrigin.lowercase() }.values.forEach { list ->
                    list.firstOrNull()?.let { add(it) }
                    list.getOrNull(1)?.let { add(it) }
                }
                customItems.groupBy { it.sourceOrigin.lowercase() }.values.forEach { list ->
                    list.firstOrNull()?.let { add(it) }
                }
                movies.firstOrNull()?.let { add(it) }
                series.firstOrNull()?.let { add(it) }
                anime.firstOrNull()?.let { add(it) }
                dramas.firstOrNull()?.let { add(it) }
            }
        ).take(14)

        val bundle = HomeCatalogBundle(
            spotlight = spotlight,
            openCinemaPlayable = emptyList(),
            trendingMovies = movies.ifEmpty { extraMovies },
            popularSeries = series.ifEmpty { extraSeries },
            asianDramas = dramas,
            trendingAnime = anime,
            airingToday = emptyList()
        )
        if (bundle.trendingMovies.isNotEmpty() || bundle.popularSeries.isNotEmpty() || bundle.trendingAnime.isNotEmpty() || bundle.asianDramas.isNotEmpty()) {
            if (homeCache.size > 16) homeCache.clear()
            homeCache[cacheKey] = CachedHome(bundle)
        }
        bundle
    }

    suspend fun unifiedSearch(
        query: String,
        categoryFilter: MediaType?,
        userSources: List<MediaSourceDoc> = emptyList()
    ): List<CanonicalMedia> = coroutineScope {
        val catalogAddons = enabledCatalogAddons(userSources)
        if (catalogAddons.isEmpty()) {
            return@coroutineScope emptyList()
        }

        val hasCinemeta = catalogAddons.any { isCinemetaSource(it) || isOfficialAllInOneSource(it) }
        val customAddons = catalogAddons.filter {
            SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON &&
                !isCinemetaSource(it) &&
                !isOfficialAllInOneSource(it)
        }
        val clean = query.trim()

        if (clean.isBlank()) {
            val moviesDeferred = if (hasCinemeta) {
                async { stremio.fetchCinemetaCatalog("movie", "top", mediaTypeOverride = MediaType.MOVIE) }
            } else null
            val animeDeferred = if (hasCinemeta) {
                async { aniList.fetchPopularAnime(14) }
            } else null
            val customDeferred = customAddons.map { src ->
                async { stremio.fetchCatalogsFromAddon(src.name, src.url) }
            }
            val combined = deduplicate(
                moviesDeferred?.await().orEmpty() +
                    animeDeferred?.await().orEmpty() +
                    customDeferred.awaitAll().flatten()
            )
            return@coroutineScope if (categoryFilter != null) {
                combined.filter { it.type == categoryFilter }
            } else {
                combined
            }
        }

        val cinemetaDeferred = if (hasCinemeta) async { stremio.searchCinemeta(clean) } else null
        val animeDeferred = if (hasCinemeta) async { aniList.searchAnime(clean) } else null
        val customDeferred = customAddons.map { src ->
            async { stremio.searchAddonCatalogs(src.name, src.url, clean) }
        }
        val merged = deduplicate(
            cinemetaDeferred?.await().orEmpty() +
                animeDeferred?.await().orEmpty() +
                customDeferred.awaitAll().flatten()
        )
        if (categoryFilter != null) {
            merged.filter { it.type == categoryFilter }
        } else {
            merged
        }
    }

    suspend fun groupedSearch(
        query: String,
        categoryFilter: MediaType?,
        userSources: List<MediaSourceDoc> = emptyList(),
        liveChannels: List<IptvChannel> = emptyList()
    ): GroupedSearchBundle = groupedSearchProgressive(
        query = query,
        categoryFilter = categoryFilter,
        userSources = userSources,
        liveChannels = liveChannels,
        onPartialUpdate = {}
    )

    suspend fun groupedSearchProgressive(
        query: String,
        categoryFilter: MediaType?,
        userSources: List<MediaSourceDoc> = emptyList(),
        liveChannels: List<IptvChannel> = emptyList(),
        onPartialUpdate: (GroupedSearchBundle) -> Unit
    ): GroupedSearchBundle = coroutineScope {
        val clean = query.trim()
        val catalogAddons = enabledCatalogAddons(userSources)

        val matchingChannels = if (clean.isNotBlank() && (categoryFilter == null || categoryFilter == MediaType.LIVETV)) {
            liveChannels.filter { ch ->
                ch.name.contains(clean, ignoreCase = true) ||
                    ch.groupTitle.contains(clean, ignoreCase = true) ||
                    ch.playlistName.contains(clean, ignoreCase = true)
            }.take(18).map { ch ->
                CanonicalMedia(
                    id = "live_${ch.id}",
                    type = MediaType.LIVETV,
                    title = ch.name,
                    subtitle = ch.groupTitle.ifBlank { ch.playlistName },
                    posterUrl = ch.logoUrl,
                    backdropUrl = ch.logoUrl,
                    sourceOrigin = ch.playlistName.ifBlank { "Live TV" },
                    directStreamUrl = ch.streamUrl
                )
            }
        } else {
            emptyList()
        }

        if (catalogAddons.isEmpty() && matchingChannels.isEmpty()) {
            val emptyBundle = GroupedSearchBundle(
                query = clean,
                searchedSourceCount = 0,
                matchedSourceCount = 0,
                groups = emptyList(),
                browseOnlyRepoNames = emptyList(),
                isSearchingMore = false
            )
            onPartialUpdate(emptyBundle)
            return@coroutineScope emptyBundle
        }

        val hasCinemeta = catalogAddons.any { isCinemetaSource(it) || isOfficialAllInOneSource(it) }
        val customAddons = catalogAddons.filter {
            SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON &&
                !isCinemetaSource(it) &&
                !isOfficialAllInOneSource(it)
        }

        val repoSubProviders = userSources.filter {
            it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW &&
                !ExtensionMarketEngine.isParentRepo(it)
        }.sortedBy { src ->
            when {
                RealTimeProviderClient.isMovieBoxProvider(src.name) -> 0
                RealTimeProviderClient.isCastleProvider(src.name) -> 1
                else -> 2
            }
        }
        val activeRepoProviders: List<Pair<String, String>> = repoSubProviders.map { src ->
            val engineLabel = if (src.url.contains("nuvio", true) || src.description.contains("nuvio", true)) "Nuvio" else "CloudStream"
            src.name to engineLabel
        }.distinctBy { it.first.lowercase() }

        var searchedCount = 0
        val searchTasks = mutableListOf<suspend () -> SearchSourceGroup?>()

        // 1. Independent search tasks per enabled Nuvio/CloudStream provider (no fake Cinemeta cloning)
        activeRepoProviders.forEach { (providerName, engineLabel) ->
            val supportsDirectSearch = RealTimeProviderClient.isMovieBoxProvider(providerName) ||
                RealTimeProviderClient.isCastleProvider(providerName) ||
                RealTimeProviderClient.isAnimeProvider(providerName)
            if (supportsDirectSearch) {
                searchedCount++
                val sourceId = "repo_${providerName.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
                searchTasks.add {
                    var errorNote: String? = null
                    val fetched = withTimeoutOrNull(7_000L) {
                        try {
                            when {
                                clean.isBlank() -> when {
                                    RealTimeProviderClient.isMovieBoxProvider(providerName) ->
                                        realTimeProviders.fetchMovieBoxHomeCatalog(providerName)
                                            .let { list -> if (categoryFilter != null) list.filter { it.type == categoryFilter } else list }
                                    RealTimeProviderClient.isCastleProvider(providerName) ->
                                        realTimeProviders.fetchCastleHomeCatalog(providerName)
                                            .let { list -> if (categoryFilter != null) list.filter { it.type == categoryFilter } else list }
                                    RealTimeProviderClient.isAnimeProvider(providerName) ->
                                        realTimeProviders.searchJikanAnime("", providerName)
                                            .let { list -> if (categoryFilter != null) list.filter { it.type == categoryFilter } else list }
                                    else -> emptyList()
                                }
                                RealTimeProviderClient.isMovieBoxProvider(providerName) ->
                                    realTimeProviders.searchMovieBox(clean, providerName, categoryFilter)
                                RealTimeProviderClient.isCastleProvider(providerName) ->
                                    realTimeProviders.searchCastle(clean, providerName, categoryFilter)
                                RealTimeProviderClient.isAnimeProvider(providerName) ->
                                    realTimeProviders.searchJikanAnime(clean, providerName)
                                        .let { list -> if (categoryFilter != null) list.filter { it.type == categoryFilter } else list }
                                else -> emptyList()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorNote = e.localizedMessage ?: "Provider unavailable"
                            emptyList()
                        }
                    }
                    if (fetched == null && errorNote == null) {
                        errorNote = "Timed out"
                    }
                    val items = fetched.orEmpty().take(18)
                    when {
                        items.isNotEmpty() -> SearchSourceGroup(
                            sourceId = sourceId,
                            sourceName = providerName,
                            engineLabel = engineLabel,
                            isStreamReady = true,
                            isCatalogOnly = false,
                            items = items
                        )
                        errorNote != null -> SearchSourceGroup(
                            sourceId = sourceId,
                            sourceName = providerName,
                            engineLabel = engineLabel,
                            isStreamReady = true,
                            isCatalogOnly = false,
                            errorMessage = errorNote,
                            items = emptyList()
                        )
                        else -> null
                    }
                }
            }
        }

        // 2. Custom Stremio add-ons
        customAddons.forEach { src ->
            searchedCount++
            searchTasks.add {
                var errorNote: String? = null
                val raw = withTimeoutOrNull(7_000L) {
                    try {
                        if (clean.isBlank()) stremio.fetchCatalogsFromAddon(src.name, src.url)
                        else stremio.searchAddonCatalogs(src.name, src.url, clean)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorNote = e.localizedMessage ?: "Add-on unavailable"
                        emptyList()
                    }
                }
                if (raw == null && errorNote == null) errorNote = "Timed out"
                val filtered = if (categoryFilter != null) raw.orEmpty().filter { it.type == categoryFilter } else raw.orEmpty()
                val deduped = deduplicate(filtered)
                when {
                    deduped.isNotEmpty() -> SearchSourceGroup(
                        sourceId = src.id,
                        sourceName = src.name,
                        engineLabel = "Stremio",
                        isStreamReady = true,
                        isCatalogOnly = false,
                        items = deduped
                    )
                    errorNote != null -> SearchSourceGroup(
                        sourceId = src.id,
                        sourceName = src.name,
                        engineLabel = "Stremio",
                        isStreamReady = true,
                        isCatalogOnly = false,
                        errorMessage = errorNote,
                        items = emptyList()
                    )
                    else -> null
                }
            }
        }

        // 3. Metadata Catalog sources (strictly marked isCatalogOnly = true so they never mix with stream sources)
        if (hasCinemeta) {
            searchedCount++
            searchTasks.add {
                var errorNote: String? = null
                val raw = withTimeoutOrNull(7_000L) {
                    try {
                        if (clean.isBlank()) {
                            stremio.fetchCinemetaCatalog("movie", "top", mediaTypeOverride = MediaType.MOVIE) +
                                stremio.fetchCinemetaCatalog("series", "top", mediaTypeOverride = MediaType.SERIES)
                        } else {
                            stremio.searchCinemeta(clean)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorNote = e.localizedMessage ?: "Cinemeta unavailable"
                        emptyList()
                    }
                }
                if (raw == null && errorNote == null) errorNote = "Timed out"
                val filtered = if (categoryFilter != null) raw.orEmpty().filter { it.type == categoryFilter } else raw.orEmpty()
                val deduped = deduplicate(filtered)
                when {
                    deduped.isNotEmpty() -> SearchSourceGroup(
                        sourceId = "src_cinemeta",
                        sourceName = "Cinemeta",
                        engineLabel = "Catalog",
                        isStreamReady = false,
                        isCatalogOnly = true,
                        items = deduped
                    )
                    errorNote != null -> SearchSourceGroup(
                        sourceId = "src_cinemeta",
                        sourceName = "Cinemeta",
                        engineLabel = "Catalog",
                        isStreamReady = false,
                        isCatalogOnly = true,
                        errorMessage = errorNote,
                        items = emptyList()
                    )
                    else -> null
                }
            }

            searchedCount++
            searchTasks.add {
                var errorNote: String? = null
                val raw = withTimeoutOrNull(7_000L) {
                    try {
                        if (clean.isBlank()) aniList.fetchPopularAnime(16) else aniList.searchAnime(clean)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorNote = e.localizedMessage ?: "AniList unavailable"
                        emptyList()
                    }
                }
                if (raw == null && errorNote == null) errorNote = "Timed out"
                val filtered = if (categoryFilter != null) raw.orEmpty().filter { it.type == categoryFilter } else raw.orEmpty()
                val deduped = deduplicate(filtered)
                when {
                    deduped.isNotEmpty() -> SearchSourceGroup(
                        sourceId = "src_anilist",
                        sourceName = "AniList",
                        engineLabel = "Catalog",
                        isStreamReady = false,
                        isCatalogOnly = true,
                        items = deduped
                    )
                    errorNote != null -> SearchSourceGroup(
                        sourceId = "src_anilist",
                        sourceName = "AniList",
                        engineLabel = "Catalog",
                        isStreamReady = false,
                        isCatalogOnly = true,
                        errorMessage = errorNote,
                        items = emptyList()
                    )
                    else -> null
                }
            }
        }

        if (liveChannels.isNotEmpty() && clean.isNotBlank()) {
            searchedCount++
        }

        val initialGroups = buildList {
            if (matchingChannels.isNotEmpty()) {
                add(
                    SearchSourceGroup(
                        sourceId = "src_live_tv",
                        sourceName = "Live TV",
                        engineLabel = "Live",
                        isStreamReady = true,
                        isCatalogOnly = false,
                        items = matchingChannels
                    )
                )
            }
        }

        val mutex = Mutex()
        val collectedGroups = initialGroups.toMutableList()
        if (collectedGroups.isNotEmpty() && searchTasks.isNotEmpty()) {
            onPartialUpdate(
                GroupedSearchBundle(
                    query = clean,
                    searchedSourceCount = searchedCount,
                    matchedSourceCount = collectedGroups.count { it.items.isNotEmpty() },
                    groups = collectedGroups.toList(),
                    browseOnlyRepoNames = emptyList(),
                    isSearchingMore = true
                )
            )
        }

        val jobs = searchTasks.mapIndexed { idx, task ->
            launch {
                val group = task()
                if (group != null) {
                    mutex.withLock {
                        collectedGroups.add(group)
                        val ordered = orderSearchGroups(collectedGroups)
                        onPartialUpdate(
                            GroupedSearchBundle(
                                query = clean,
                                searchedSourceCount = searchedCount,
                                matchedSourceCount = ordered.count { it.items.isNotEmpty() },
                                groups = ordered,
                                browseOnlyRepoNames = emptyList(),
                                isSearchingMore = true
                            )
                        )
                    }
                }
            }
        }
        jobs.forEach { it.join() }

        val finalGroups = orderSearchGroups(collectedGroups)
        val finalBundle = GroupedSearchBundle(
            query = clean,
            searchedSourceCount = searchedCount,
            matchedSourceCount = finalGroups.count { it.items.isNotEmpty() },
            groups = finalGroups,
            browseOnlyRepoNames = emptyList(),
            isSearchingMore = false
        )
        onPartialUpdate(finalBundle)
        finalBundle
    }

    private fun orderSearchGroups(groups: List<SearchSourceGroup>): List<SearchSourceGroup> {
        return groups.sortedWith(
            compareBy<SearchSourceGroup> { it.isCatalogOnly }
                .thenBy { it.items.isEmpty() }
                .thenBy {
                    when {
                        RealTimeProviderClient.isMovieBoxProvider(it.sourceName) -> 0
                        RealTimeProviderClient.isCastleProvider(it.sourceName) -> 1
                        it.sourceId == "src_live_tv" -> 2
                        !it.isCatalogOnly -> 3
                        it.sourceId == "src_cinemeta" -> 4
                        else -> 5
                    }
                }
        )
    }

    fun isExecutableNuvioSubProvider(source: MediaSourceDoc): Boolean {
        if (ExtensionMarketEngine.isParentRepo(source)) return false
        if (SourceType.fromRaw(source.sourceType) != SourceType.REPO_PREVIEW) return false
        return NuvioJsRunner.extractScriptUrlFromInstallUrl(source.url) != null ||
            ExtensionMarketEngine.resolveBridgedNuvioScriptForProvider(source.name) != null ||
            source.url.contains("nuvio", ignoreCase = true) ||
            source.description.startsWith("Nuvio", ignoreCase = true)
    }

    private fun isEnabledNuvioOrCloudStreamParentRepo(source: MediaSourceDoc): Boolean {
        if (!source.enabled) return false
        return ExtensionMarketEngine.isParentRepo(source)
    }

    suspend fun loadFullDetail(
        media: CanonicalMedia,
        userSources: List<MediaSourceDoc> = emptyList()
    ): CanonicalMedia {
        val hasCinemeta = userSources.isEmpty() || enabledCatalogAddons(userSources).isNotEmpty()
        return when {
            media.id.startsWith("open_") -> media
            media.id.startsWith("mb_") -> realTimeProviders.fetchMovieBoxDetail(media)
            media.id.startsWith("castle_") -> realTimeProviders.fetchCastleDetail(media)
            media.anilistId != null -> aniList.fetchAnimeDetail(media.anilistId) ?: media
            media.imdbId != null && hasCinemeta -> {
                val stremioType = if (media.type == MediaType.MOVIE) "movie" else "series"
                stremio.fetchCinemetaDetail(stremioType, media.imdbId)?.copy(type = media.type) ?: media
            }
            else -> media
        }
    }

    suspend fun resolveStreams(
        media: CanonicalMedia,
        episode: EpisodeItem?,
        userSources: List<MediaSourceDoc>
    ): List<StreamCandidate> = resolveStreamsWithDiagnostics(media, episode, userSources).candidates

    /**
     * Parallel Stream Resolver across ALL active streaming engines:
     * 1. Built-in Direct / Open Cinema streams
     * 2. Native Real-Time Provider Clients (MovieBox Web & Castle TV with native crypto & multi-audio tracks)
     * 3. User-configured Stremio HTTP+JSON stream add-ons (with query-token preservation + anime IMDb bridge + auto S1E1)
     * 4. Installed Nuvio & CloudStream sub-providers OR enabled Nuvio/CloudStream parent repos executed safely in CorinTv's sandboxed WebView JS runner
     * 5. User-saved Direct Stream links
     * Returns both ranked StreamCandidates and transparent per-source diagnostics.
     */
    suspend fun resolveStreamsWithDiagnostics(
        media: CanonicalMedia,
        episode: EpisodeItem?,
        userSources: List<MediaSourceDoc>
    ): StreamResolutionResult = coroutineScope {
        val enabledSignature = userSources
            .filter { it.enabled }
            .sortedBy { it.id }
            .joinToString("|") { it.id }
        val streamCacheKey = "${media.id}_${episode?.seasonNumber ?: 0}_${episode?.episodeNumber ?: 0}_$enabledSignature"
        streamCache[streamCacheKey]?.let { cached ->
            if (System.currentTimeMillis() - cached.timestampMs <= 120_000L && cached.result.candidates.isNotEmpty()) {
                return@coroutineScope cached.result
            }
            streamCache.remove(streamCacheKey)
        }

        val candidates = mutableListOf<StreamCandidate>()
        val diagnostics = mutableListOf<SourceStreamDiagnostic>()

        val isSeriesLike = media.type == MediaType.SERIES || media.type == MediaType.DRAMA || media.type == MediaType.ANIME
        val effectiveEpisode = episode ?: if (isSeriesLike) {
            media.episodes.firstOrNull() ?: EpisodeItem(
                id = "${media.id}:1:1",
                seasonNumber = 1,
                episodeNumber = 1,
                title = "Episode 1"
            )
        } else null

        // 1. Direct built-in or local stream
        val directUrl = effectiveEpisode?.streamUrl ?: media.directStreamUrl
        if (!directUrl.isNullOrBlank()) {
            val directQuality = when {
                directUrl.contains(".m3u8", ignoreCase = true) -> "HLS"
                directUrl.contains(".mpd", ignoreCase = true) -> "DASH"
                else -> "Unknown"
            }
            candidates.add(
                StreamCandidate(
                    id = "direct_${media.id}",
                    title = "${media.title} • Direct Stream",
                    streamUrl = directUrl,
                    sourceName = media.sourceOrigin,
                    quality = directQuality,
                    language = "Unknown",
                    latencyMs = 18L,
                    isHealthy = true,
                    healthStatus = StreamHealthStatus.REACHABLE
                )
            )
            diagnostics.add(
                SourceStreamDiagnostic(
                    sourceName = media.sourceOrigin,
                    engineLabel = "Direct",
                    streamCount = candidates.size,
                    statusNote = "Ready to play & download"
                )
            )
        }

        val enabledStremioAddons = userSources.filter {
            it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON &&
                !isOfficialAllInOneSource(it) &&
                !it.url.contains("v3-cinemeta.strem.io", ignoreCase = true) &&
                !it.url.contains("opensubtitles", ignoreCase = true)
        }.distinctBy { it.url.trim().lowercase() }

        val explicitSubProviders = userSources.filter {
            it.enabled && !ExtensionMarketEngine.isParentRepo(it) &&
                SourceType.fromRaw(it.sourceType) == SourceType.REPO_PREVIEW
        }.distinctBy { NuvioJsRunner.stripScriptQueryParam(it.url).trim().lowercase() }
        val parentRepos = userSources.filter { isEnabledNuvioOrCloudStreamParentRepo(it) }

        val movieBoxSubProvider = explicitSubProviders.firstOrNull { RealTimeProviderClient.isMovieBoxProvider(it.name) }
        val castleSubProvider = explicitSubProviders.firstOrNull { RealTimeProviderClient.isCastleProvider(it.name) }

        // Keep native-handled providers (MovieBox & Castle) strictly on their native route;
        // do NOT duplicate them through WebView JS execution.
        val resolvedSubTargets = explicitSubProviders
            .filterNot {
                RealTimeProviderClient.isMovieBoxProvider(it.name) ||
                    RealTimeProviderClient.isCastleProvider(it.name)
            }
            .mapNotNull { src ->
                val script = resolveNuvioProviderScriptUrl(src)
                if (script != null) {
                    val engineTag = if (src.url.contains("nuvio", true) || src.description.contains("nuvio", true)) "Nuvio" else "CloudStream"
                    Triple(src.name, script, engineTag)
                } else {
                    null
                }
            }
            .distinctBy { it.second.lowercase() }

        val parentRepoDiscoveredEntries = if (explicitSubProviders.isEmpty() && parentRepos.isNotEmpty()) {
            parentRepos.flatMap { repo ->
                val (repoInfo, entries) = runCatching { marketEngine.fetchSingleRepoEntries(repo) }
                    .getOrDefault(null to emptyList())
                val engineTag = if (repoInfo?.engine == MarketEngineType.CLOUDSTREAM) "CloudStream" else "Nuvio"
                entries
                    .filter { it.scriptUrl.startsWith("http://", true) || it.scriptUrl.startsWith("https://", true) }
                    .take(6)
                    .map { Triple(it.name, it.scriptUrl, engineTag) }
            }.distinctBy { it.second.lowercase() }
        } else {
            emptyList()
        }

        val hasMovieBoxActive = movieBoxSubProvider != null ||
            parentRepoDiscoveredEntries.any { RealTimeProviderClient.isMovieBoxProvider(it.first) }
        val hasCastleActive = castleSubProvider != null ||
            parentRepoDiscoveredEntries.any { RealTimeProviderClient.isCastleProvider(it.first) }

        val activeNuvioTargets: List<Triple<String, String, String>> = when {
            resolvedSubTargets.isNotEmpty() -> resolvedSubTargets.take(8)
            parentRepoDiscoveredEntries.isNotEmpty() -> parentRepoDiscoveredEntries
                .filterNot {
                    RealTimeProviderClient.isMovieBoxProvider(it.first) ||
                        RealTimeProviderClient.isCastleProvider(it.first)
                }
                .take(8)
            else -> emptyList()
        }

        // Start ID resolution concurrently so MovieBox & Castle never wait on IMDb/TMDB lookup
        val needsIdLookup = (enabledStremioAddons.isNotEmpty() && media.imdbId.isNullOrBlank()) ||
            (activeNuvioTargets.isNotEmpty() && (media.tmdbId.isNullOrBlank() || media.imdbId.isNullOrBlank()))
        val idLookupJob = if (needsIdLookup) {
            async {
                withTimeoutOrNull(4_500L) {
                    runCatching {
                        stremio.resolveImdbAndTmdbIds(
                            title = media.title,
                            isSeries = isSeriesLike,
                            existingImdbId = media.imdbId
                        )
                    }.getOrNull()
                } ?: (media.imdbId to media.tmdbId)
            }
        } else null

        val movieBoxLabel = movieBoxSubProvider?.name ?: "MovieBox (Web)"
        val castleLabel = castleSubProvider?.name ?: "Castle TV"

        val nativeMovieBoxJob = if (hasMovieBoxActive) {
            async {
                val providerKey = "native_moviebox"
                if (providerHealth.isAutoPaused(providerKey)) {
                    return@async emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = movieBoxLabel,
                        engineLabel = "Native",
                        streamCount = 0,
                        statusNote = "Paused after repeated failures — tap Retry in Extensions",
                        isAutoPaused = true
                    )
                }
                var errorMsg: String? = null
                val streams = withTimeoutOrNull(8_500L) {
                    try {
                        realTimeProviders.resolveMovieBoxStreams(
                            media = media,
                            episode = effectiveEpisode,
                            providerLabel = movieBoxLabel
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorMsg = e.localizedMessage ?: "Provider error"
                        null
                    }
                }
                if (streams == null) {
                    val reason = errorMsg ?: "Timed out"
                    val state = providerHealth.recordFailure(providerKey, movieBoxLabel, reason)
                    val note = if (state.autoPaused) "Paused after repeated failures — tap Retry in Extensions" else reason
                    emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = movieBoxLabel,
                        engineLabel = "Native",
                        streamCount = 0,
                        statusNote = note,
                        isAutoPaused = state.autoPaused
                    )
                } else {
                    providerHealth.recordSuccess(providerKey, movieBoxLabel)
                    streams to SourceStreamDiagnostic(
                        sourceName = movieBoxLabel,
                        engineLabel = "Native",
                        streamCount = streams.size,
                        statusNote = if (streams.isNotEmpty()) "${streams.size} stream(s) found" else "No matching streams found"
                    )
                }
            }
        } else null

        val nativeCastleJob = if (hasCastleActive) {
            async {
                val providerKey = "native_castle"
                if (providerHealth.isAutoPaused(providerKey)) {
                    return@async emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = castleLabel,
                        engineLabel = "Native",
                        streamCount = 0,
                        statusNote = "Paused after repeated failures — tap Retry in Extensions",
                        isAutoPaused = true
                    )
                }
                var errorMsg: String? = null
                val streams = withTimeoutOrNull(8_500L) {
                    try {
                        realTimeProviders.resolveCastleStreams(
                            media = media,
                            episode = effectiveEpisode,
                            providerLabel = castleLabel
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorMsg = e.localizedMessage ?: "Provider error"
                        null
                    }
                }
                if (streams == null) {
                    val reason = errorMsg ?: "Timed out"
                    val state = providerHealth.recordFailure(providerKey, castleLabel, reason)
                    val note = if (state.autoPaused) "Paused after repeated failures — tap Retry in Extensions" else reason
                    emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = castleLabel,
                        engineLabel = "Native",
                        streamCount = 0,
                        statusNote = note,
                        isAutoPaused = state.autoPaused
                    )
                } else {
                    providerHealth.recordSuccess(providerKey, castleLabel)
                    streams to SourceStreamDiagnostic(
                        sourceName = castleLabel,
                        engineLabel = "Native",
                        streamCount = streams.size,
                        statusNote = if (streams.isNotEmpty()) "${streams.size} stream(s) found" else "No matching streams found"
                    )
                }
            }
        } else null

        val (foundImdb, foundTmdb) = idLookupJob?.await() ?: (media.imdbId to media.tmdbId)
        val resolvedImdbId = media.imdbId?.takeIf { it.isNotBlank() } ?: foundImdb
        val resolvedTmdbId = media.tmdbId?.takeIf { it.isNotBlank() } ?: foundTmdb
        val enrichedMedia = media.copy(imdbId = resolvedImdbId, tmdbId = resolvedTmdbId)
        val contentId = buildStremioContentId(enrichedMedia, effectiveEpisode)
        val stremioType = if (isSeriesLike) "series" else "movie"

        // 3. Query user-configured Stremio HTTP+JSON add-ons in parallel
        val stremioJobs = enabledStremioAddons.map { source ->
            async {
                val providerKey = "stremio_${source.id.ifBlank { source.url.hashCode().toString() }}"
                if (providerHealth.isAutoPaused(providerKey)) {
                    return@async emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = source.name,
                        engineLabel = "Stremio",
                        streamCount = 0,
                        statusNote = "Paused after repeated failures — tap Retry in Extensions",
                        isAutoPaused = true
                    )
                }
                var errorMsg: String? = null
                val streams = withTimeoutOrNull(8_500L) {
                    try {
                        stremio.resolveStreamsFromAddon(
                            addonName = source.name,
                            manifestUrl = source.url,
                            type = stremioType,
                            contentId = contentId
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorMsg = e.localizedMessage ?: "Add-on error"
                        null
                    }
                }
                if (streams == null) {
                    val reason = errorMsg ?: "Timed out"
                    val state = providerHealth.recordFailure(providerKey, source.name, reason)
                    val note = if (state.autoPaused) "Paused after repeated failures — tap Retry in Extensions" else reason
                    emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = source.name,
                        engineLabel = "Stremio",
                        streamCount = 0,
                        statusNote = note,
                        isAutoPaused = state.autoPaused
                    )
                } else {
                    providerHealth.recordSuccess(providerKey, source.name)
                    streams to SourceStreamDiagnostic(
                        sourceName = source.name,
                        engineLabel = "Stremio",
                        streamCount = streams.size,
                        statusNote = if (streams.isNotEmpty()) "${streams.size} stream(s) found" else "No stream found for this title"
                    )
                }
            }
        }

        // 4. Query active Nuvio & bridged CloudStream providers in parallel via sandboxed WebView JS runner
        val nuvioMediaType = if (isSeriesLike) "tv" else "movie"
        val effectiveTmdbOrImdb = resolvedTmdbId?.takeIf { it.isNotBlank() } ?: resolvedImdbId.orEmpty()
        val nuvioJobs = activeNuvioTargets.map { (providerLabel, scriptUrl, engineTag) ->
            async {
                val providerKey = "nuvio_${scriptUrl.lowercase()}"
                if (providerHealth.isAutoPaused(providerKey)) {
                    return@async emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = providerLabel,
                        engineLabel = engineTag,
                        streamCount = 0,
                        statusNote = "Paused after repeated failures — tap Retry in Extensions",
                        isAutoPaused = true
                    )
                }
                var errorMsg: String? = null
                val streams = withTimeoutOrNull(8_500L) {
                    try {
                        if (effectiveTmdbOrImdb.isBlank() && media.title.isBlank()) {
                            emptyList()
                        } else {
                            nuvioRunner.runProviderGetStreams(
                                providerName = providerLabel,
                                scriptUrl = scriptUrl,
                                tmdbId = effectiveTmdbOrImdb.ifBlank { media.title },
                                mediaType = nuvioMediaType,
                                season = if (isSeriesLike) (effectiveEpisode?.seasonNumber ?: 1) else null,
                                episode = if (isSeriesLike) (effectiveEpisode?.episodeNumber ?: 1) else null,
                                imdbId = resolvedImdbId,
                                title = media.title,
                                year = media.year
                            )
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorMsg = e.localizedMessage ?: "Provider error"
                        null
                    }
                }
                if (streams == null) {
                    val reason = errorMsg ?: "Timed out"
                    val state = providerHealth.recordFailure(providerKey, providerLabel, reason)
                    val note = if (state.autoPaused) "Paused after repeated failures — tap Retry in Extensions" else reason
                    emptyList<StreamCandidate>() to SourceStreamDiagnostic(
                        sourceName = providerLabel,
                        engineLabel = engineTag,
                        streamCount = 0,
                        statusNote = note,
                        isAutoPaused = state.autoPaused
                    )
                } else {
                    providerHealth.recordSuccess(providerKey, providerLabel)
                    streams to SourceStreamDiagnostic(
                        sourceName = providerLabel,
                        engineLabel = engineTag,
                        streamCount = streams.size,
                        statusNote = if (streams.isNotEmpty()) "${streams.size} stream(s) found" else "No matching streams found"
                    )
                }
            }
        }

        val allJobResults = buildList {
            nativeMovieBoxJob?.await()?.let { add(it) }
            nativeCastleJob?.await()?.let { add(it) }
            addAll(stremioJobs.awaitAll())
            addAll(nuvioJobs.awaitAll())
        }

        val mergedDiagnostics = linkedMapOf<String, SourceStreamDiagnostic>()
        allJobResults.forEach { (list, diag) ->
            candidates.addAll(list)
            val prev = mergedDiagnostics[diag.sourceName]
            if (prev == null || diag.streamCount > prev.streamCount) {
                mergedDiagnostics[diag.sourceName] = diag
            }
        }
        diagnostics.addAll(mergedDiagnostics.values)

        // 5. Include any user-saved Direct Stream URLs
        userSources
            .filter { it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.DIRECT_STREAM }
            .forEach { src ->
                candidates.add(
                    StreamCandidate(
                        id = "user_direct_${src.id}",
                        title = src.name,
                        streamUrl = src.url,
                        sourceName = "Direct Link",
                        quality = when {
                            src.url.contains(".m3u8", ignoreCase = true) -> "HLS"
                            src.url.contains(".mpd", ignoreCase = true) -> "DASH"
                            else -> "Unknown"
                        },
                        language = "Unknown",
                        latencyMs = 25L,
                        isHealthy = false,
                        healthStatus = StreamHealthStatus.UNVERIFIED
                    )
                )
                diagnostics.add(
                    SourceStreamDiagnostic(
                        sourceName = src.name,
                        engineLabel = "Direct",
                        streamCount = 1,
                        statusNote = "Checking availability"
                    )
                )
            }

        val dedupedCandidates = candidates.distinctBy { "${it.streamUrl.trim()}_${it.sourceName.lowercase()}" }
        val verifiedCandidates = probeTopCandidates(dedupedCandidates)

        val finalResult = StreamResolutionResult(
            candidates = verifiedCandidates,
            diagnostics = diagnostics
        )
        if (finalResult.candidates.isNotEmpty()) {
            if (streamCache.size > 40) streamCache.clear()
            streamCache[streamCacheKey] = CachedResolution(finalResult)
        }
        finalResult
    }

    /**
     * Checks HTTP reachability on up to the top 8 unverified remote candidates concurrently
     * so dead links or HTML error pages are demoted before presenting streams to the user.
     */
    private suspend fun probeTopCandidates(
        candidates: List<StreamCandidate>,
        maxToProbe: Int = 8
    ): List<StreamCandidate> = coroutineScope {
        val unverifiedIndices = candidates.indices
            .filter { idx ->
                val c = candidates[idx]
                c.healthStatus == StreamHealthStatus.UNVERIFIED &&
                    (c.streamUrl.startsWith("http://", true) || c.streamUrl.startsWith("https://", true))
            }
            .take(maxToProbe)
            .toSet()

        if (unverifiedIndices.isEmpty()) return@coroutineScope candidates

        val probeResults = unverifiedIndices.map { idx ->
            async {
                val cand = candidates[idx]
                val probed = withTimeoutOrNull(3_500L) {
                    stremio.probeUrlHealth(cand.streamUrl, cand.headers, expectMedia = true)
                }
                idx to probed
            }
        }.awaitAll().toMap()

        candidates.mapIndexed { idx, cand ->
            if (idx !in unverifiedIndices) {
                cand
            } else {
                val res = probeResults[idx]
                if (res != null && res.first) {
                    cand.copy(
                        isHealthy = true,
                        healthStatus = StreamHealthStatus.REACHABLE,
                        latencyMs = res.second
                    )
                } else {
                    cand.copy(
                        isHealthy = false,
                        healthStatus = StreamHealthStatus.FAILED,
                        latencyMs = res?.second ?: 3_500L
                    )
                }
            }
        }
    }

    private suspend fun resolveNuvioProviderScriptUrl(source: MediaSourceDoc): String? {
        NuvioJsRunner.extractScriptUrlFromInstallUrl(source.url)?.let { return it }
        ExtensionMarketEngine.resolveBridgedNuvioScriptForProvider(source.name)?.let { return it }
        val slugAfterHash = source.url.substringAfter("#", "").substringBefore("?")
        if (slugAfterHash.isNotBlank()) {
            ExtensionMarketEngine.resolveBridgedNuvioScriptForProvider(slugAfterHash)?.let { return it }
        }
        val parentUrl = source.url.substringBefore("#").trim()
        if (!parentUrl.startsWith("http://", true) && !parentUrl.startsWith("https://", true)) return null
        val (_, entries) = marketEngine.fetchSingleRepoEntries(
            source.copy(url = parentUrl)
        )
        val matched = entries.firstOrNull {
            ExtensionMarketEngine.matchesExactSubProvider(source, it) ||
                it.name.equals(source.name, ignoreCase = true)
        }
        return matched?.scriptUrl?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    /**
     * Resolves external subtitles (e.g., OpenSubtitles v3) across all enabled Stremio HTTP+JSON add-ons.
     */
    suspend fun resolveExternalSubtitles(
        media: CanonicalMedia,
        episode: EpisodeItem?,
        userSources: List<MediaSourceDoc>
    ): List<com.example.core.model.ExternalSubtitleTrack> = coroutineScope {
        val enabledAddons = userSources.filter {
            it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON &&
                !isOfficialAllInOneSource(it) &&
                !it.url.contains("v3-cinemeta.strem.io", ignoreCase = true)
        }
        if (enabledAddons.isEmpty()) return@coroutineScope emptyList()
        val contentId = buildStremioContentId(media, episode)
        val stremioType = if (media.type == MediaType.MOVIE) "movie" else "series"
        enabledAddons.map { source ->
            async {
                stremio.resolveSubtitlesFromAddon(
                    addonName = source.name,
                    manifestUrl = source.url,
                    type = stremioType,
                    contentId = contentId
                )
            }
        }.awaitAll().flatten().distinctBy { it.url }
    }

    suspend fun loadLiveChannels(userSources: List<MediaSourceDoc>): List<IptvChannel> = coroutineScope {
        val builtIn = iptvParser.builtInOpenChannels()
        val m3uSources = userSources.filter {
            it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.IPTV_M3U
        }
        val xtreamSources = userSources.filter {
            it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.XTREAM_CODES
        }
        val radioSources = userSources.filter {
            it.enabled && SourceType.fromRaw(it.sourceType) == SourceType.RADIO_RSS
        }
        val m3uDeferred = m3uSources.map { src ->
            async { iptvParser.fetchAndParsePlaylist(src.url, src.name) }
        }
        val xtreamDeferred = xtreamSources.map { src ->
            async { widerProviders.fetchXtreamChannels(src.url, src.name) }
        }
        val radioDeferred = radioSources.map { src ->
            async { widerProviders.fetchRadioOrPodcast(src.url, src.name) }
        }
        val external = (m3uDeferred + xtreamDeferred + radioDeferred).awaitAll().flatten()
        (external + builtIn).distinctBy { it.streamUrl }
    }

    suspend fun probeStreamReachability(candidate: StreamCandidate): Pair<Boolean, Long> {
        if (candidate.streamUrl.startsWith("file://") || candidate.streamUrl.startsWith("content://")) {
            return true to 5L
        }
        return stremio.probeUrlHealth(candidate.streamUrl, candidate.headers, expectMedia = true)
    }

    internal fun buildStremioContentId(media: CanonicalMedia, episode: EpisodeItem?): String {
        return when {
            media.imdbId != null && episode != null -> "${media.imdbId}:${episode.seasonNumber}:${episode.episodeNumber}"
            media.imdbId != null -> media.imdbId
            media.malId != null && episode != null -> "mal:${media.malId}:${episode.episodeNumber}"
            media.malId != null -> "mal:${media.malId}"
            media.anilistId != null && episode != null -> "anilist:${media.anilistId}:${episode.episodeNumber}"
            media.anilistId != null -> "anilist:${media.anilistId}"
            else -> media.id
        }
    }

    private fun deduplicate(items: List<CanonicalMedia>): List<CanonicalMedia> {
        return CatalogMetadataMatcher.deduplicateAndSynchronize(items)
    }
}
