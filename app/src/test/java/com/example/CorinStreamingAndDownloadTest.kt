package com.example

import com.example.core.data.local.OfflineDownloadManager
import com.example.core.model.SourceType
import com.example.core.model.StreamCandidate
import com.example.core.sources.IptvCountriesDirectory
import com.example.core.sources.IptvM3uParser
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ResolutionOrder
import com.example.core.sources.SmartLinkClassifier
import com.example.core.sources.SmartStreamRanker
import com.example.core.sources.StremioAddonClient
import com.example.core.sources.WiderProvidersEngine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CorinStreamingAndDownloadTest {

    @Test
    fun smartLinkSanitizesWhitespaceAndPreservesPercentEncodedStremioConfig() {
        val openSub = SmartLinkClassifier.classify("https://opensubtitles-v3.strem.io/manifest .json")
        assertNotNull(openSub)
        assertEquals("https://opensubtitles-v3.strem.io/manifest.json", openSub!!.normalizedUrl)
        assertEquals(SourceType.STREMIO_ADDON, openSub.sourceType)
        assertFalse(openSub.isUnsupportedBinaryRepo)

        val encodedConfigUrl = "https://pengu.uk/%7B%22auth_token%22%3A%22sampleToken123%22%7D/manifest.json"
        val pengu = SmartLinkClassifier.classify(encodedConfigUrl)
        assertNotNull(pengu)
        assertEquals(encodedConfigUrl, pengu!!.normalizedUrl)
        assertEquals(SourceType.STREMIO_ADDON, pengu.sourceType)
        assertFalse(pengu.isUnsupportedBinaryRepo)

        val client = StremioAddonClient()
        assertEquals(
            "https://pengu.uk/%7B%22auth_token%22%3A%22sampleToken123%22%7D",
            client.stripManifestSuffix(encodedConfigUrl)
        )
    }

    @Test
    fun smartLinkSafelyClassifiesBinaryPluginReposAsReadOnlyPreview() {
        val urls = listOf(
            "https://raw.githubusercontent.com/MrXtron/CloudStream-Extension/refs/heads/builds/repo.json",
            "https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json",
            "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json"
        )
        urls.forEach { url ->
            val classified = SmartLinkClassifier.classify(url)
            assertNotNull("Expected classification for $url", classified)
            assertTrue("Expected unsupported binary repo flag for $url", classified!!.isUnsupportedBinaryRepo)
            assertEquals(SourceType.REPO_PREVIEW, classified.sourceType)
        }
    }

    @Test
    fun smartLinkSupportsShortCodesXtreamPlexWebDavAndRadio() {
        val shortOpenSubs = SmartLinkClassifier.classify("opensubtitles")
        assertNotNull(shortOpenSubs)
        assertEquals("https://opensubtitles-v3.strem.io/manifest.json", shortOpenSubs!!.normalizedUrl)
        assertEquals(SourceType.STREMIO_ADDON, shortOpenSubs.sourceType)

        val shortRadio = SmartLinkClassifier.classify("radio")
        assertNotNull(shortRadio)
        assertEquals(SourceType.RADIO_RSS, shortRadio!!.sourceType)

        val shortIndia = SmartLinkClassifier.classify("iptv-in")
        assertNotNull(shortIndia)
        assertEquals(SourceType.IPTV_M3U, shortIndia!!.sourceType)

        val xtream = SmartLinkClassifier.classify("http://tv.example.com:8080/player_api.php?username=alice&password=secret")
        assertNotNull(xtream)
        assertEquals(SourceType.XTREAM_CODES, xtream!!.sourceType)

        val plex = SmartLinkClassifier.classify("http://192.168.1.40:32400")
        assertNotNull(plex)
        assertEquals(SourceType.PLEX, plex!!.sourceType)

        val webdav = SmartLinkClassifier.classify("https://nas.example.com/webdav/movies")
        assertNotNull(webdav)
        assertEquals(SourceType.WEBDAV, webdav!!.sourceType)
    }

    @Test
    fun smartStreamRankerSupportsUnrestrictedResolutionsUpTo8KAnd4K() {
        val candidates = listOf(
            StreamCandidate("s_8k", "Movie 8K 4320p", "https://cdn.example.com/8k.m3u8", "SrcA", "4320p"),
            StreamCandidate("s_4k", "Movie 4K UHD", "https://cdn.example.com/4k.m3u8", "SrcA", "2160p"),
            StreamCandidate("s_1440", "Movie 1440p QHD", "https://cdn.example.com/1440.m3u8", "SrcA", "1440p"),
            StreamCandidate("s_360", "Movie 360p", "https://cdn.example.com/360.m3u8", "SrcA", "360p"),
            StreamCandidate("s_480", "Movie 480p", "https://cdn.example.com/480.m3u8", "SrcA", "480p"),
            StreamCandidate("s_720", "Movie 720p", "https://cdn.example.com/720.m3u8", "SrcA", "720p"),
            StreamCandidate("s_1080", "Movie 1080p", "https://cdn.example.com/1080.m3u8", "SrcA", "1080p")
        )

        assertEquals("8K", SmartStreamRanker.normalizeQualityBadge(candidates[0]))
        assertEquals("4K", SmartStreamRanker.normalizeQualityBadge(candidates[1]))
        assertEquals("1440p", SmartStreamRanker.normalizeQualityBadge(candidates[2]))

        val highToLow = SmartStreamRanker.rankCandidates(
            candidates = candidates,
            resolutionOrder = ResolutionOrder.HIGH_TO_LOW,
            preferredAudioCode = PreferredAudioOption.ORIGINAL.code
        )
        assertEquals(
            listOf("s_8k", "s_4k", "s_1440", "s_1080", "s_720", "s_480", "s_360"),
            highToLow.map { it.id }
        )

        val lowToHigh = SmartStreamRanker.rankCandidates(
            candidates = candidates,
            resolutionOrder = ResolutionOrder.LOW_TO_HIGH,
            preferredAudioCode = PreferredAudioOption.ORIGINAL.code
        )
        assertEquals(
            listOf("s_360", "s_480", "s_720", "s_1080", "s_1440", "s_4k", "s_8k"),
            lowToHigh.map { it.id }
        )
    }

    @Test
    fun smartStreamRankerPrioritizesPreferredAudioWithinQualityWindow() {
        val candidates = listOf(
            StreamCandidate("en_1080", "Film 1080p English", "https://cdn.example.com/en1080.m3u8", "Castle", "1080p", language = "English"),
            StreamCandidate("hi_720", "Film 720p Hindi", "https://cdn.example.com/hi720.m3u8", "Castle", "720p", language = "Hindi"),
            StreamCandidate("hi_1080", "Film 1080p Hindi", "https://cdn.example.com/hi1080.m3u8", "Castle", "1080p", language = "Hindi"),
            StreamCandidate("dual_480", "Film 480p Dual Audio", "https://cdn.example.com/dual480.m3u8", "Castle", "480p", language = "Dual Audio")
        )

        val hindiHighToLow = SmartStreamRanker.rankCandidates(candidates, ResolutionOrder.HIGH_TO_LOW, PreferredAudioOption.HI.code)
        assertEquals("hi_1080", hindiHighToLow[0].id)
        assertEquals("hi_720", hindiHighToLow[1].id)

        val hindiLowToHigh = SmartStreamRanker.rankCandidates(candidates, ResolutionOrder.LOW_TO_HIGH, PreferredAudioOption.HI.code)
        assertEquals("hi_720", hindiLowToHigh[0].id)
        assertEquals("hi_1080", hindiLowToHigh[1].id)

        val dualFirst = SmartStreamRanker.rankCandidates(candidates, ResolutionOrder.HIGH_TO_LOW, PreferredAudioOption.DUAL.code)
        assertEquals("dual_480", dualFirst.first().id)
    }

    @Test
    fun stremioClientParsesStreamsProxyHeadersAudioHintsSubtitlesAndCast() {
        val client = StremioAddonClient()
        val streamJson = JSONObject(
            """
            {
              "streams": [
                {
                  "name": "Pengu 1080p",
                  "title": "Movie 1080p Hindi HLS",
                  "url": "https://cdn.example.com/hls/master.m3u8",
                  "behaviorHints": {
                    "proxyHeaders": {
                      "request": {
                        "Referer": "https://pengu.uk/",
                        "User-Agent": "CustomAgent/2.0"
                      }
                    }
                  }
                }
              ]
            }
            """.trimIndent()
        )
        val streams = client.parseStreamsJson(streamJson, "Pengu")
        assertEquals(1, streams.size)
        assertEquals("1080p", streams[0].quality)
        assertEquals("Hindi", streams[0].language)
        assertEquals("https://pengu.uk/", streams[0].headers["Referer"])
        assertEquals("CustomAgent/2.0", streams[0].headers["User-Agent"])

        val subJson = JSONObject(
            """
            {
              "subtitles": [
                {"id": "sub1", "lang": "eng", "url": "https://subs.example.com/en.srt"},
                {"id": "sub2", "lang": "hin", "url": "https://subs.example.com/hi.vtt"}
              ]
            }
            """.trimIndent()
        )
        val subs = client.parseSubtitlesJson(subJson, "OpenSubtitles v3")
        assertEquals(2, subs.size)
        assertEquals("eng", subs[0].language)
        assertEquals("https://subs.example.com/hi.vtt", subs[1].url)

        val metaWithCredits = JSONObject(
            """
            {
              "credits_cast": [
                {"name": "Salman Khan", "character": "Lead", "profile_path": "/salman.jpg"},
                {"name": "Chitrangda Singh", "character": "Co-Lead", "profile_path": "https://img.example.com/cs.jpg"}
              ]
            }
            """.trimIndent()
        )
        val cast = client.parseCastMembers(metaWithCredits)
        assertEquals(2, cast.size)
        assertEquals("Salman Khan", cast[0].name)
        assertEquals("https://image.tmdb.org/t/p/w185/salman.jpg", cast[0].photoUrl)
        assertEquals("https://img.example.com/cs.jpg", cast[1].photoUrl)
    }

    @Test
    fun widerProvidersEngineParsesXtreamRadioPodcastAddonListsAndReadOnlyRepos() {
        val creds = WiderProvidersEngine.extractXtreamCredentials(
            "http://iptv.host.net:8080/player_api.php?username=demoUser&password=demoPass"
        )
        assertNotNull(creds)
        assertEquals("http://iptv.host.net:8080", creds!!.first)
        assertEquals("demoUser", creds.second)
        assertEquals("demoPass", creds.third)

        val xtreamChannels = WiderProvidersEngine.parseXtreamLiveStreamsJson(
            rawJson = """[{"stream_id": 42, "name": "Star Sports HD", "stream_icon": "https://img.net/s.png", "category_id": "Sports"}]""",
            baseUrl = creds.first,
            username = creds.second,
            password = creds.third,
            sourceName = "My Xtream"
        )
        assertEquals(1, xtreamChannels.size)
        assertEquals("http://iptv.host.net:8080/live/demoUser/demoPass/42.m3u8", xtreamChannels[0].streamUrl)

        val radioChannels = WiderProvidersEngine.parseRadioBrowserJson(
            rawJson = """[{"name": "LoFi Beats 24/7", "url_resolved": "https://radio.example.com/lofi.mp3", "countrycode": "US", "tags": "lofi,chill"}]"""
        )
        assertEquals(1, radioChannels.size)
        assertEquals("LoFi Beats 24/7", radioChannels[0].name)

        val podcastChannels = WiderProvidersEngine.parsePodcastRssXml(
            rawXml = """<rss><channel><item><title><![CDATA[Episode 1: Pilot]]></title><enclosure url="https://pod.example.com/ep1.mp3" type="audio/mpeg"/></item></channel></rss>""",
            sourceName = "Cinema Pod"
        )
        assertEquals(1, podcastChannels.size)
        assertEquals("Episode 1: Pilot", podcastChannels[0].name)
        assertEquals("https://pod.example.com/ep1.mp3", podcastChannels[0].streamUrl)

        val addonEntries = WiderProvidersEngine.parseAddonDirectoryList(
            """{"addons":[{"name":"Cinemeta","transportUrl":"https://v3-cinemeta.strem.io/manifest.json"}]}"""
        )
        assertEquals(1, addonEntries.size)
        assertEquals("Cinemeta", addonEntries[0].name)

        val repoSummary = WiderProvidersEngine.parseReadOnlyRepoJson(
            rawJson = """{"name":"Phisher Repo","description":"Phisher Repository","pluginLists":["https://example.com/plugins.json"]}""",
            manifestUrl = "https://example.com/repo.json"
        )
        assertNotNull(repoSummary)
        assertEquals("Phisher Repo", repoSummary!!.name)
        assertEquals(1, repoSummary.extensionCount)
    }

    @Test
    fun iptvParserAndCountriesDirectoryProduceValidChannels() {
        val parser = IptvM3uParser()
        val sampleM3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="cna.sg" tvg-logo="https://example.com/cna.png" group-title="News",CNA Singapore (1080p)
            https://live.example.com/cna/index.m3u8
            #EXTINF:-1 group-title="Animation",Cartoonito Asia HD
            https://live.example.com/cartoonito/index.m3u8
        """.trimIndent()

        val channels = parser.parseM3uContent(sampleM3u, "Singapore")
        assertEquals(2, channels.size)
        assertEquals("CNA Singapore (1080p)", channels[0].name)
        assertEquals("News", channels[0].groupTitle)
        assertEquals("Singapore", channels[0].playlistName)

        val sg = IptvCountriesDirectory.countries.first { it.isoCode == "sg" }
        assertEquals("https://iptv-org.github.io/iptv/countries/sg.m3u", sg.m3uUrl)
    }

    @Test
    fun hlsOfflineHelperRespectsUnrestrictedHighToLowAndLowToHighUpTo8K() {
        val masterUrl = "https://cdn.example.com/video/master.m3u8"
        val masterM3u8 = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=600000,RESOLUTION=640x360
            v360/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=854x480
            v480/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720
            v720/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=4500000,RESOLUTION=1920x1080
            v1080/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=9000000,RESOLUTION=3840x2160
            v2160/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=22000000,RESOLUTION=7680x4320
            v4320/index.m3u8
        """.trimIndent()

        val highChoice = OfflineDownloadManager.pickBestHlsVariant(
            masterUrl,
            masterM3u8,
            ResolutionOrder.HIGH_TO_LOW.key
        )
        assertEquals("https://cdn.example.com/video/v4320/index.m3u8", highChoice)

        val lowChoice = OfflineDownloadManager.pickBestHlsVariant(
            masterUrl,
            masterM3u8,
            ResolutionOrder.LOW_TO_HIGH.key
        )
        assertEquals("https://cdn.example.com/video/v360/index.m3u8", lowChoice)

        assertEquals(
            "https://cdn.example.com/video/v4320/seg001.ts",
            OfflineDownloadManager.resolveRelativeUrl(highChoice!!, "seg001.ts")
        )
    }

    @Test
    fun providerBrand4KHDHubDoesNotMisclassify1080pAs4KAndParsesOver16Streams() {
        val client = StremioAddonClient()
        val streamsArray = org.json.JSONArray()
        // First item is an externalUrl-only donate link (no direct url) -> must be skipped
        streamsArray.put(JSONObject().put("name", "Support Us").put("externalUrl", "https://example.com/donate"))
        // Item with provider brand "4KHDHub" but actual 1080p stream + multi-line Hindi description
        streamsArray.put(
            JSONObject()
                .put("name", "PenguPlay 1080p • 4KHDHub · PixelDrain")
                .put("description", "1080p • MKV • 1.8 GB\nAudio: Hindi\nHLS")
                .put("url", "https://proxy.example.com/stream/opaqueToken123")
        )
        // Add 24 more streams to verify >16 cap (up to 50)
        for (i in 1..24) {
            streamsArray.put(
                JSONObject()
                    .put("name", "Mirror $i 720p")
                    .put("description", "720p • MP4")
                    .put("url", "https://cdn.example.com/video_$i.mp4")
            )
        }
        val parsed = client.parseStreamsJson(JSONObject().put("streams", streamsArray), "TestAddon")
        assertEquals(25, parsed.size)

        val first = parsed.first()
        assertEquals("1080p", first.quality)
        assertEquals(1080, SmartStreamRanker.parseResolutionHeight(first))
        assertEquals("1080p", SmartStreamRanker.normalizeQualityBadge(first))
        assertEquals("Hindi", first.language)
        assertTrue(SmartStreamRanker.isHlsCandidate(first))
        assertFalse(SmartStreamRanker.isDashCandidate(first))

        val ranked = SmartStreamRanker.rankCandidates(parsed, ResolutionOrder.HIGH_TO_LOW, PreferredAudioOption.HI.code)
        assertEquals(first.id, ranked.first().id)
    }

    @Test
    fun subtitlesPrioritizeEnglishAndHindiEvenBeyondIndex12() {
        val client = StremioAddonClient()
        val arr = org.json.JSONArray()
        // Add 15 non-English/non-Hindi tracks first (mirrors real OpenSubtitles v3 ordering starting with deu)
        val otherLangs = listOf("deu", "fra", "ita", "por", "rus", "pol", "tur", "nld", "swe", "ces", "ell", "ron", "hun", "ara", "heb")
        otherLangs.forEachIndexed { idx, code ->
            arr.put(JSONObject().put("id", "o_$idx").put("lang", code).put("url", "https://subs.example.com/$code.srt"))
        }
        arr.put(JSONObject().put("id", "sub_hin").put("lang", "hin").put("url", "https://subs.example.com/hin.srt").put("subtitleFileName", "Movie.Hindi.srt"))
        arr.put(JSONObject().put("id", "sub_eng").put("lang", "eng").put("url", "https://subs.example.com/eng.srt").put("subtitleFileName", "Movie.English.srt"))

        val parsed = client.parseSubtitlesJson(JSONObject().put("subtitles", arr), "OpenSubtitles v3")
        assertEquals(17, parsed.size)
        assertEquals("eng", parsed[0].language)
        assertEquals("hin", parsed[1].language)
        assertTrue(parsed[0].label.contains("Movie.English.srt"))
    }

    @Test
    fun offlineDownloadSniffersHeaderCodecAndAnimeStremioIdsWorkAccurately() {
        val headers = mapOf("Referer" to "https://origin.example.com/", "User-Agent" to "CorinCustom/1.0")
        val encoded = OfflineDownloadManager.encodeHeaders(headers)
        assertEquals(headers, OfflineDownloadManager.decodeHeaders(encoded))

        assertTrue(OfflineDownloadManager.isHlsContentType("application/vnd.apple.mpegurl"))
        assertTrue(OfflineDownloadManager.isHlsMagicText("#EXTM3U\n#EXT-X-VERSION:3\n"))
        assertTrue(OfflineDownloadManager.isDashContentType("application/dash+xml"))
        assertTrue(OfflineDownloadManager.isDashMagicText("<?xml version=\"1.0\"?><MPD xmlns=\"urn:mpeg:dash\">"))
        assertEquals("mkv", OfflineDownloadManager.inferVideoExtension("https://proxy.example.com/token", "video/x-matroska"))
        assertEquals("mp4", OfflineDownloadManager.inferVideoExtension("https://proxy.example.com/token", "video/mp4"))

        val dashCandidate = StreamCandidate("d1", "Movie 1080p DASH", "https://cdn.example.com/index.mpd", "Src", "1080p")
        assertTrue(SmartStreamRanker.isDashCandidate(dashCandidate))
        assertFalse(SmartStreamRanker.isHlsCandidate(dashCandidate))

        val repo = com.example.core.sources.MediaCatalogRepository()
        val animeWithMal = com.example.core.model.CanonicalMedia(
            id = "anilist_21",
            type = com.example.core.model.MediaType.ANIME,
            title = "One Piece",
            anilistId = 21,
            malId = 21
        )
        val ep = com.example.core.model.EpisodeItem(id = "ep1", seasonNumber = 1, episodeNumber = 5, title = "Ep 5")
        assertEquals("mal:21:5", repo.buildStremioContentId(animeWithMal, ep))

        val animeOnlyAnilist = animeWithMal.copy(malId = null)
        assertEquals("anilist:21:5", repo.buildStremioContentId(animeOnlyAnilist, ep))

        // Verify script-scraper repo JSON & CloudStream pluginList entryNames are parsed safely in read-only mode
        val jsRepo = WiderProvidersEngine.parseReadOnlyRepoJson(
            rawJson = """{"name":"Sample Scrapers","version":"1.0","scrapers":[{"id":"a","name":"HindiAlpha"},{"id":"b","name":"CineHub"},{"id":"c"}]}""",
            manifestUrl = "https://example.com/manifest.json"
        )
        assertNotNull(jsRepo)
        assertEquals("Sample Scrapers", jsRepo!!.name)
        assertEquals(3, jsRepo.extensionCount)
        assertEquals(listOf("HindiAlpha", "CineHub", "c"), jsRepo.entryNames)

        val csEntries = WiderProvidersEngine.parsePluginListEntryNames(
            """[{"name":"StreamPlay","internalName":"StreamPlay"},{"name":"CineStream"}]"""
        )
        assertEquals(listOf("StreamPlay", "CineStream"), csEntries)
    }

    @Test
    fun removingOrDisablingCinemetaReturnsZeroCatalogAndSearchPosters() = kotlinx.coroutines.runBlocking {
        val repo = com.example.core.sources.MediaCatalogRepository()

        val emptyHome = repo.loadHomeCatalog(emptyList())
        assertTrue(emptyHome.trendingMovies.isEmpty())
        assertTrue(emptyHome.popularSeries.isEmpty())
        assertTrue(emptyHome.asianDramas.isEmpty())
        assertTrue(emptyHome.trendingAnime.isEmpty())
        assertTrue(emptyHome.openCinemaPlayable.isEmpty())
        assertTrue(emptyHome.airingToday.isEmpty())

        val disabledCinemeta = com.example.core.model.MediaSourceDoc(
            id = "cinemeta_official",
            name = "Cinemeta Catalog",
            sourceType = SourceType.STREMIO_ADDON.name,
            url = "https://v3-cinemeta.strem.io/manifest.json",
            enabled = false
        )
        val openSubsOnly = com.example.core.model.MediaSourceDoc(
            id = "opensubs",
            name = "OpenSubtitles v3",
            sourceType = SourceType.STREMIO_ADDON.name,
            url = "https://opensubtitles-v3.strem.io/manifest.json",
            enabled = true
        )
        val disabledHome = repo.loadHomeCatalog(listOf(disabledCinemeta, openSubsOnly))
        assertTrue(disabledHome.trendingMovies.isEmpty())
        assertTrue(disabledHome.popularSeries.isEmpty())
        assertTrue(disabledHome.trendingAnime.isEmpty())
        assertTrue(disabledHome.openCinemaPlayable.isEmpty())

        val emptySearch = repo.unifiedSearch("batman", null, emptyList())
        assertTrue(emptySearch.isEmpty())

        val disabledSearch = repo.unifiedSearch("", null, listOf(disabledCinemeta, openSubsOnly))
        assertTrue(disabledSearch.isEmpty())
    }

    @Test
    fun extensionMarketParsesCloudStreamAndNuvioAndAggregatesRepoCounts() {
        val csJson1 = """
            [
              {"name":"StreamPlay","internalName":"StreamPlay","language":"en","description":"#1 MultiAPI extension","tvTypes":["Movie","TvSeries","AsianDrama","Anime"],"status":1,"version":42,"iconUrl":"https://img.example.com/sp.png"},
              {"name":"AdultOnly","internalName":"AdultOnly","language":"en","tvTypes":["NSFW"],"status":1,"version":1}
            ]
        """.trimIndent()
        val csJson2 = """
            [
              {"name":"StreamPlay","internalName":"StreamPlay","language":"en","description":"#1 best MultiAPI extension with mirrors","tvTypes":["Movie","TvSeries"],"status":1,"version":43}
            ]
        """.trimIndent()
        val nuvioJson = """
            {
              "name": "Hindi-Nuvio",
              "version": "1.4",
              "scrapers": [
                {"id": "hdhub", "name": "HDHub4u", "description": "Hindi & Dual Audio movies", "language": "hi", "supportedTypes": ["movie", "series"], "enabled": true}
              ]
            }
        """.trimIndent()

        val cs1 = com.example.core.sources.ExtensionMarketEngine.parseCloudStreamPluginListJson(
            csJson1, "Phisher Repo", "https://example.com/phisher/repo.json"
        )
        assertEquals(1, cs1.size) // NSFW entry excluded
        assertEquals("EN", cs1[0].languageCode)
        assertEquals("Working", cs1[0].statusLabel)
        assertTrue(cs1[0].categories.contains("Asian drama"))

        val cs2 = com.example.core.sources.ExtensionMarketEngine.parseCloudStreamPluginListJson(
            csJson2, "CNC Repo", "https://example.com/cnc/CNC.json"
        )
        val nuvio = com.example.core.sources.ExtensionMarketEngine.parseNuvioManifestJson(
            nuvioJson, "Hindi-Nuvio", "https://example.com/nuvio/manifest.json"
        )
        assertEquals(1, nuvio.size)
        assertEquals(com.example.core.sources.MarketEngineType.NUVIO, nuvio[0].engine)
        assertEquals("HI", nuvio[0].languageCode)

        val ranked = com.example.core.sources.ExtensionMarketEngine.aggregateAndRankExtensions(cs1 + cs2 + nuvio)
        assertEquals(2, ranked.size)
        // StreamPlay appears in 2 repos so it ranks #1 with repoCount == 2 and retains its icon URL
        assertEquals("StreamPlay", ranked[0].name)
        assertEquals(2, ranked[0].repoCount)
        assertEquals("https://img.example.com/sp.png", ranked[0].iconUrl)
        assertEquals("HDHub4u", ranked[1].name)
    }

    @Test
    fun phisherNuvioProvidersManifestParsesProvidersFilenameAndScriptUrl() {
        val manifestUrl = "https://raw.githubusercontent.com/phisher98/phisher-nuvio-providers/refs/heads/main/manifest.json"
        val manifestJson = """
            {
              "name": "Phisher Nuvio Providers",
              "version": "2.0.0",
              "providers": [
                {
                  "id": "hdhub4u",
                  "name": "HDHub4u",
                  "description": "Hindi & English movies and series",
                  "filename": "providers/hdhub4u.js",
                  "contentLanguage": ["hi", "en"],
                  "supportedTypes": ["movie", "tv"],
                  "logo": "https://img.example.com/hdhub4u.png",
                  "enabled": true
                },
                {
                  "id": "castle",
                  "name": "Castle TV",
                  "filename": "providers/castle.js",
                  "contentLanguage": "en",
                  "supportedTypes": ["movie", "series"]
                }
              ]
            }
        """.trimIndent()

        // Must be classified as a Nuvio extension repository, not a Stremio add-on
        val classified = SmartLinkClassifier.classify(manifestUrl)
        assertEquals(SourceType.REPO_PREVIEW, classified?.sourceType)

        val parsed = com.example.core.sources.ExtensionMarketEngine.parseNuvioManifestJson(
            manifestJson,
            "Phisher Nuvio Providers",
            manifestUrl
        )
        assertEquals(2, parsed.size)

        val hdhub = parsed[0]
        assertEquals("HDHub4u", hdhub.name)
        assertEquals("HI", hdhub.languageCode)
        assertEquals(
            "https://raw.githubusercontent.com/phisher98/phisher-nuvio-providers/refs/heads/main/providers/hdhub4u.js",
            hdhub.scriptUrl
        )
        assertTrue(hdhub.installUrl.contains("#hdhub4u"))
        assertEquals(
            hdhub.scriptUrl,
            com.example.core.sources.NuvioJsRunner.extractScriptUrlFromInstallUrl(hdhub.installUrl)
        )

        // Ensure parent repo never collides with sub-provider matching
        val parentDoc = com.example.core.model.MediaSourceDoc(
            id = "repo_1",
            name = "Phisher Nuvio Providers",
            sourceType = SourceType.REPO_PREVIEW.name,
            url = manifestUrl,
            enabled = true
        )
        val subDoc = com.example.core.model.MediaSourceDoc(
            id = "sub_1",
            name = "HDHub4u",
            sourceType = SourceType.REPO_PREVIEW.name,
            url = hdhub.installUrl,
            enabled = true
        )
        assertTrue(com.example.core.sources.ExtensionMarketEngine.isParentRepo(parentDoc))
        assertFalse(com.example.core.sources.ExtensionMarketEngine.isParentRepo(subDoc))
        assertFalse(com.example.core.sources.ExtensionMarketEngine.matchesExactSubProvider(parentDoc, hdhub))
        assertTrue(com.example.core.sources.ExtensionMarketEngine.matchesExactSubProvider(subDoc, hdhub))
        assertFalse(com.example.core.sources.ExtensionMarketEngine.matchesMarketItem(parentDoc, hdhub))
        assertTrue(com.example.core.sources.ExtensionMarketEngine.matchesMarketItem(subDoc, hdhub))
    }

    @Test
    fun nuvioJsRunnerParsesStreamsHeadersAndScriptUrls() {
        val base = "https://raw.githubusercontent.com/phisher98/phisher-nuvio-providers/refs/heads/main/manifest.json"
        assertEquals(
            "https://raw.githubusercontent.com/phisher98/phisher-nuvio-providers/refs/heads/main/providers/vega.js",
            com.example.core.sources.NuvioJsRunner.resolveScriptUrl(base, "providers/vega.js")
        )
        assertEquals(
            "https://cdn.example.com/custom.js",
            com.example.core.sources.NuvioJsRunner.resolveScriptUrl(base, "https://cdn.example.com/custom.js")
        )

        val encoded = com.example.core.sources.NuvioJsRunner.encodeInstallUrlWithScript(
            repoUrl = base,
            slug = "vega",
            scriptUrl = "https://cdn.example.com/vega.js"
        )
        assertEquals("https://cdn.example.com/vega.js", com.example.core.sources.NuvioJsRunner.extractScriptUrlFromInstallUrl(encoded))
        assertEquals("$base#vega", com.example.core.sources.NuvioJsRunner.stripScriptQueryParam(encoded))

        val rawJson = """
            [
              {
                "name": "HDHub4u",
                "title": "1080p Dual Audio Hindi-Eng",
                "url": "https://cdn.example.com/video/movie.m3u8",
                "quality": "1080p",
                "headers": {
                  "Referer": "https://hdhub4u.example/",
                  "User-Agent": "CorinTest/1.0"
                }
              },
              {
                "name": "Invalid",
                "url": "javascript:alert(1)"
              }
            ]
        """.trimIndent()
        val streams = com.example.core.sources.NuvioJsRunner.parseNuvioStreamsJson(rawJson, "HDHub4u")
        assertEquals(1, streams.size)
        assertEquals("https://cdn.example.com/video/movie.m3u8", streams[0].streamUrl)
        assertEquals("1080p", streams[0].quality)
        assertEquals("https://hdhub4u.example/", streams[0].headers["Referer"])
        assertEquals("CorinTest/1.0", streams[0].headers["User-Agent"])
    }

    @Test
    fun stremioBuildEndpointPreservesQueryTokenAndGroupedSearchRespectsDisabledSources() = kotlinx.coroutines.runBlocking {
        val client = StremioAddonClient()
        val tokenized = "https://addon.example.com/manifest.json?token=secret123&lang=hi"
        val endpoint = client.buildEndpointUrl(tokenized, "stream/movie/tt1375666.json")
        assertEquals(
            "https://addon.example.com/stream/movie/tt1375666.json?token=secret123&lang=hi",
            endpoint
        )

        val repo = com.example.core.sources.MediaCatalogRepository()
        val emptyBundle = repo.groupedSearch(
            query = "doraemon",
            categoryFilter = null,
            userSources = emptyList(),
            liveChannels = emptyList()
        )
        assertEquals(0, emptyBundle.searchedSourceCount)
        assertTrue(emptyBundle.groups.isEmpty())
        assertFalse(emptyBundle.isSearchingMore)
    }

    @Test
    fun resolveStreamsNeverReturnsFakeBlenderFallbackUrls() = kotlinx.coroutines.runBlocking {
        val repo = com.example.core.sources.MediaCatalogRepository()
        val offlineAddon = com.example.core.model.MediaSourceDoc(
            id = "src_offline_test",
            name = "Offline Addon",
            sourceType = SourceType.STREMIO_ADDON.name,
            url = "http://127.0.0.1:9/manifest.json",
            enabled = true
        )
        val offlineProvider = com.example.core.model.MediaSourceDoc(
            id = "src_offline_nuvio",
            name = "CustomJSProvider",
            sourceType = SourceType.REPO_PREVIEW.name,
            url = "http://127.0.0.1:9/repo.json#custom",
            enabled = true
        )
        val media = com.example.core.model.CanonicalMedia(
            id = "tt9999999",
            type = com.example.core.model.MediaType.MOVIE,
            title = "Nonexistent Test Title",
            sourceOrigin = "Offline Addon"
        )
        val result = repo.resolveStreamsWithDiagnostics(
            media = media,
            episode = null,
            userSources = listOf(offlineAddon, offlineProvider)
        )
        assertTrue(
            "Expected zero fake fallback streams, got: ${result.candidates.map { it.streamUrl }}",
            result.candidates.none {
                it.streamUrl.contains("sintel", ignoreCase = true) ||
                    it.streamUrl.contains("tears-of-steel", ignoreCase = true) ||
                    it.streamUrl.contains("ElephantsDream", ignoreCase = true) ||
                    it.streamUrl.contains("x36xhzz", ignoreCase = true)
            }
        )
        assertTrue(result.candidates.isEmpty())
    }

    @Test
    fun homeCatalogAndGroupedSearchStrictlyIsolateDisabledProviders() = kotlinx.coroutines.runBlocking {
        val repo = com.example.core.sources.MediaCatalogRepository()
        val disabledCinemeta = com.example.core.model.MediaSourceDoc(
            id = "src_cinemeta",
            name = "Cinemeta",
            sourceType = SourceType.STREMIO_ADDON.name,
            url = "https://v3-cinemeta.strem.io/manifest.json",
            enabled = false
        )
        val home = repo.loadHomeCatalog(userSources = listOf(disabledCinemeta), forceRefresh = true)
        assertTrue(home.spotlight.isEmpty())
        assertTrue(home.trendingMovies.isEmpty())
        assertTrue(home.popularSeries.isEmpty())
        assertTrue(home.trendingAnime.isEmpty())

        val channel = com.example.core.model.IptvChannel(
            id = "ch_news_1",
            name = "Corin World News",
            streamUrl = "https://stream.example.com/live/news.m3u8",
            groupTitle = "News",
            playlistName = "Global IPTV"
        )
        val emissions = mutableListOf<com.example.core.model.GroupedSearchBundle>()
        val finalBundle = repo.groupedSearchProgressive(
            query = "Corin World",
            categoryFilter = com.example.core.model.MediaType.LIVETV,
            userSources = listOf(disabledCinemeta),
            liveChannels = listOf(channel),
            onPartialUpdate = { emissions.add(it) }
        )
        assertFalse(finalBundle.isSearchingMore)
        assertEquals(1, finalBundle.groups.size)
        assertEquals("Live TV", finalBundle.groups[0].sourceName)
        assertTrue(finalBundle.groups[0].isStreamReady)
        assertFalse(finalBundle.groups[0].isCatalogOnly)
        assertTrue(emissions.isNotEmpty())
        assertFalse(emissions.last().isSearchingMore)
    }
}


