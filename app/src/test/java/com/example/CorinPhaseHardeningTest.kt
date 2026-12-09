package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.data.local.CorinDatabase
import com.example.core.data.local.HlsKeySupport
import com.example.core.data.local.OfflineDownloadEntity
import com.example.core.data.local.OfflineDownloadManager
import com.example.core.model.CanonicalMedia
import com.example.core.model.MediaType
import com.example.core.model.StreamCandidate
import com.example.core.model.StreamHealthStatus
import com.example.core.security.ProfilePinHasher
import com.example.core.security.SafeUrlValidator
import com.example.core.sources.CatalogMetadataMatcher
import com.example.core.sources.ExtensionMarketEngine
import com.example.core.sources.NuvioJsRunner
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ProviderHealthTracker
import com.example.core.sources.ResolutionOrder
import com.example.core.sources.SmartStreamRanker
import com.example.core.sources.StremioAddonClient
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CorinPhaseHardeningTest {

    // -------------------------------------------------------------------------
    // Phase 1: Critical Security & Stability
    // -------------------------------------------------------------------------

    @Test
    fun safeUrlValidatorBlocksPrivateLocalMetadataAndDefaultCleartextHttp() {
        val blockedUrls = listOf(
            "http://127.0.0.1/admin",
            "https://127.0.0.1/secret",
            "https://10.0.0.1/internal",
            "https://172.16.5.2/api",
            "https://192.168.1.1/router",
            "https://169.254.169.254/latest/meta-data/",
            "https://localhost/test",
            "https://[::1]/loopback",
            "https://metadata.google.internal/computeMetadata/v1/",
            "file:///etc/passwd",
            "javascript:alert(1)"
        )
        blockedUrls.forEach { url ->
            val res = SafeUrlValidator.validateRemoteUrl(url, allowCleartextHttp = true, resolveDns = false)
            assertFalse("Expected URL to be blocked: $url", res.allowed)
        }

        // Cleartext HTTP blocked by default, allowed only when opted-in
        val httpDefault = SafeUrlValidator.validateRemoteUrl(
            "http://example.com/stream.m3u8",
            allowCleartextHttp = false,
            resolveDns = false
        )
        assertFalse("Cleartext HTTP must be blocked by default", httpDefault.allowed)

        val httpOptIn = SafeUrlValidator.validateRemoteUrl(
            "http://example.com/stream.m3u8",
            allowCleartextHttp = true,
            resolveDns = false
        )
        assertTrue("Cleartext HTTP should be allowed when explicitly opted-in", httpOptIn.allowed)

        val httpsOk = SafeUrlValidator.validateRemoteUrl(
            "https://v3-cinemeta.strem.io/manifest.json",
            allowCleartextHttp = false,
            resolveDns = false
        )
        assertTrue("Public HTTPS URL must be allowed", httpsOk.allowed)
    }

    @Test
    fun safeUrlValidatorRedactsLogsAndStripsCloudSyncCredentials() {
        val sensitive = "https://alice:superSecret@tv.example.com:8443/player_api.php?username=alice&password=superSecret&lang=en"
        assertTrue(SafeUrlValidator.containsCredentialsOrTokens(sensitive))

        val logged = SafeUrlValidator.redactUrlForLogging(sensitive)
        assertFalse("Log redaction must hide password", logged.contains("superSecret"))
        assertFalse("Log redaction must hide query string", logged.contains("password="))
        assertTrue(logged.contains("tv.example.com"))

        val cloudSafe = SafeUrlValidator.stripCredentialsForCloudSync(sensitive)
        assertFalse("Cloud sync URL must strip userinfo", cloudSafe.contains("alice:superSecret"))
        assertFalse("Cloud sync URL must strip password param", cloudSafe.contains("superSecret"))
        assertFalse("Cloud sync URL must strip username param", cloudSafe.contains("username="))
        assertTrue("Non-sensitive query param can remain", cloudSafe.contains("lang=en"))
    }

    @Test
    fun profilePinHasherUsesSaltedPbkdf2AndVerifiesWithoutPlaintext() {
        val hash1 = ProfilePinHasher.hashPin("4829")
        val hash2 = ProfilePinHasher.hashPin("4829")
        assertNotNull(hash1)
        assertNotNull(hash2)
        assertTrue(ProfilePinHasher.isHashed(hash1))
        assertNotEquals("Each hash must have a unique random salt", hash1, hash2)
        assertFalse("Hash must never contain raw PIN", hash1!!.contains("4829"))

        assertTrue(ProfilePinHasher.verifyPin("4829", hash1))
        assertTrue(ProfilePinHasher.verifyPin("4829", hash2))
        assertFalse(ProfilePinHasher.verifyPin("0000", hash1))
        assertFalse(ProfilePinHasher.verifyPin("", hash1))

        // Legacy plaintext migration verification still works
        assertTrue(ProfilePinHasher.verifyPin("1234", "1234"))
        assertFalse(ProfilePinHasher.verifyPin("9999", "1234"))
    }

    @Test
    fun nuvioJsRunnerRejectsPrivateScriptUrlCleanly() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val runner = NuvioJsRunner(appContext = ctx)
        val streams = runner.runProviderGetStreams(
            providerName = "UntrustedLocal",
            scriptUrl = "http://127.0.0.1:8080/evil.js",
            tmdbId = "27205",
            mediaType = "movie",
            season = null,
            episode = null,
            imdbId = "tt1375666",
            title = "Inception",
            year = "2010"
        )
        assertTrue("Private script URL must return zero streams", streams.isEmpty())
    }

    // -------------------------------------------------------------------------
    // Phase 2: Provider Isolation, Identity & Auto-Pause Recovery
    // -------------------------------------------------------------------------

    @Test
    fun unknownCloudStreamPluginNeverAutoMapsToVidsrcAndMarksBinaryAsCatalogOnly() {
        assertNull(
            "Unknown providers must not silently map to vidsrc.js",
            ExtensionMarketEngine.resolveBridgedNuvioScriptForProvider("CompletelyUnknownCustomProviderXYZ")
        )

        val binaryOnlyJson = """
            [
              {
                "name": "CustomBinaryOnlyCS3",
                "internalName": "CustomBinaryOnlyCS3",
                "language": "en",
                "tvTypes": ["Movie"],
                "status": 1,
                "version": 3
              }
            ]
        """.trimIndent()
        val parsed = ExtensionMarketEngine.parseCloudStreamPluginListJson(
            rawJson = binaryOnlyJson,
            repoName = "Community CS3 Repo",
            repoUrl = "https://example.com/repo.json"
        )
        assertEquals(1, parsed.size)
        assertFalse("Binary .cs3 plugin without JS bridge must not claim native playability", parsed[0].isPlayableNative)
        assertEquals("", parsed[0].scriptUrl)
        assertEquals("Catalog Only", parsed[0].statusLabel)
    }

    @Test
    fun providerHealthTrackerIsolatesFailingProviderAndSupportsResetRecovery() {
        val tracker = ProviderHealthTracker()

        // Failing provider hits threshold (3 failures) -> auto-paused
        repeat(ProviderHealthTracker.FAILURE_THRESHOLD) {
            tracker.recordFailure("prov_bad", "BadProvider", "HTTP 503")
        }
        assertTrue(tracker.isAutoPaused("prov_bad"))

        // Healthy provider remains completely unaffected
        tracker.recordSuccess("prov_good", "GoodProvider")
        assertFalse(tracker.isAutoPaused("prov_good"))

        // Recovery via explicit reset
        tracker.resetProvider("prov_bad")
        assertFalse("Reset must clear auto-paused state", tracker.isAutoPaused("prov_bad"))
    }

    // -------------------------------------------------------------------------
    // Phase 3: Catalogue Deduplication & Accurate Metadata Synchronization
    // -------------------------------------------------------------------------

    @Test
    fun catalogMetadataMatcherDeduplicatesSameTitleAcrossProvidersAndPreventsFalseMerges() {
        val cinemetaInception = CanonicalMedia(
            id = "imdb_tt1375666",
            type = MediaType.MOVIE,
            title = "Inception",
            posterUrl = "https://img.example.com/inception.jpg",
            overview = "A thief who steals corporate secrets through dream-sharing technology.",
            year = "2010",
            rating = 8.8,
            imdbId = "tt1375666",
            sourceOrigin = "Cinemeta"
        )
        val movieBoxInception = CanonicalMedia(
            id = "mb_inception_1",
            type = MediaType.MOVIE,
            title = "Inception",
            posterUrl = "",
            overview = "",
            year = "2010",
            rating = 0.0,
            imdbId = "tt1375666",
            sourceOrigin = "MovieBox"
        )
        val castleInceptionByTitleYear = CanonicalMedia(
            id = "castle_inc_2010",
            type = MediaType.MOVIE,
            title = "Inception",
            year = "2010",
            rating = 0.0,
            sourceOrigin = "CastleTV"
        )
        // Must NOT merge with original Inception: different year, different edition, different language version
        val remakeDifferentYear = CanonicalMedia(
            id = "other_inc_2024",
            type = MediaType.MOVIE,
            title = "Inception",
            year = "2024",
            sourceOrigin = "ProviderX"
        )
        val directorsCutEdition = CanonicalMedia(
            id = "other_inc_dc",
            type = MediaType.MOVIE,
            title = "Inception (Director's Cut)",
            year = "2010",
            sourceOrigin = "ProviderY"
        )
        val hindiDubVariant = CanonicalMedia(
            id = "other_inc_hi",
            type = MediaType.MOVIE,
            title = "Inception (Hindi Dubbed)",
            year = "2010",
            sourceOrigin = "ProviderZ"
        )
        // Different seasons must never merge
        val season1 = CanonicalMedia(
            id = "show_s1",
            type = MediaType.SERIES,
            title = "Dark Season 1",
            year = "2017",
            sourceOrigin = "MovieBox"
        )
        val season2 = CanonicalMedia(
            id = "show_s2",
            type = MediaType.SERIES,
            title = "Dark Season 2",
            year = "2019",
            sourceOrigin = "MovieBox"
        )

        val merged = CatalogMetadataMatcher.deduplicateAndSynchronize(
            listOf(
                movieBoxInception,
                cinemetaInception,
                castleInceptionByTitleYear,
                remakeDifferentYear,
                directorsCutEdition,
                hindiDubVariant,
                season1,
                season2
            )
        )

        // Expect 6 distinct entries: 1 unified Inception (3 providers) + 2024 remake + Director's Cut + Hindi Dub + Dark S1 + Dark S2
        assertEquals(6, merged.size)

        val unifiedInception = merged.first { it.imdbId == "tt1375666" }
        assertEquals("https://img.example.com/inception.jpg", unifiedInception.posterUrl)
        assertEquals(8.8, unifiedInception.rating, 0.001)
        assertTrue(unifiedInception.availableSources.containsAll(listOf("Cinemeta", "MovieBox", "CastleTV")))

        // Unrated item must stay 0.0 (never fabricated)
        val unratedRemake = merged.first { it.id == "other_inc_2024" }
        assertEquals(0.0, unratedRemake.rating, 0.001)
    }

    // -------------------------------------------------------------------------
    // Phase 4: Honest Stream Metadata & Verified Health Ranking
    // -------------------------------------------------------------------------

    @Test
    fun untaggedStreamsDefaultToUnknownAndRankVerifiedOverReachableOverUnverifiedOverFailed() {
        val stremio = StremioAddonClient()
        val untaggedStremio = stremio.parseStreamsJson(
            JSONObject("""{"streams":[{"name":"Mirror A","url":"https://cdn.example.com/stream/abc123"}]}"""),
            "MirrorAddon"
        )
        assertEquals(1, untaggedStremio.size)
        assertEquals("Unknown", untaggedStremio[0].quality)
        assertEquals("Unknown", untaggedStremio[0].language)
        assertEquals(StreamHealthStatus.UNVERIFIED, untaggedStremio[0].healthStatus)
        assertFalse(untaggedStremio[0].isHealthy)
        assertEquals(0, SmartStreamRanker.parseResolutionHeight(untaggedStremio[0]))
        assertEquals("Unknown", SmartStreamRanker.normalizeQualityBadge(untaggedStremio[0]))

        val untaggedNuvio = NuvioJsRunner.parseNuvioStreamsJson(
            """[{"name":"JS Provider","url":"https://cdn.example.com/video/opaque"}]""",
            "JS Provider"
        )
        assertEquals(1, untaggedNuvio.size)
        assertEquals("Unknown", untaggedNuvio[0].quality)
        assertEquals("Unknown", untaggedNuvio[0].language)
        assertEquals(StreamHealthStatus.UNVERIFIED, untaggedNuvio[0].healthStatus)
        assertFalse(untaggedNuvio[0].isHealthy)

        val candidates = listOf(
            StreamCandidate("c_failed", "4K Broken", "https://cdn.example.com/4k.m3u8", "A", "2160p", isHealthy = false, healthStatus = StreamHealthStatus.FAILED),
            StreamCandidate("c_unverified", "1080p Unchecked", "https://cdn.example.com/1080.m3u8", "B", "1080p", isHealthy = false, healthStatus = StreamHealthStatus.UNVERIFIED),
            StreamCandidate("c_reachable", "720p Reachable", "https://cdn.example.com/720.m3u8", "C", "720p", isHealthy = true, healthStatus = StreamHealthStatus.REACHABLE),
            StreamCandidate("c_verified", "480p Verified", "https://cdn.example.com/480.m3u8", "D", "480p", isHealthy = true, healthStatus = StreamHealthStatus.VERIFIED_PLAYABLE)
        )
        val ranked = SmartStreamRanker.rankCandidates(candidates, ResolutionOrder.HIGH_TO_LOW, PreferredAudioOption.ORIGINAL.code)
        assertEquals(listOf("c_verified", "c_reachable", "c_unverified", "c_failed"), ranked.map { it.id })
    }

    // -------------------------------------------------------------------------
    // Phase 5: Background Downloads Safety, HLS Key Inspection & Integrity Check
    // -------------------------------------------------------------------------

    @Test
    fun offlineDownloadInspectsHlsKeysFinalizesAtomicallyAndVerifiesPlayability() {
        assertEquals(HlsKeySupport.NONE, OfflineDownloadManager.inspectHlsKeyLine("#EXT-X-KEY:METHOD=NONE"))
        assertEquals(
            HlsKeySupport.AES_128_LOCALIZABLE,
            OfflineDownloadManager.inspectHlsKeyLine("""#EXT-X-KEY:METHOD=AES-128,URI="key.bin"""")
        )
        assertEquals(
            HlsKeySupport.DRM_UNSUPPORTED,
            OfflineDownloadManager.inspectHlsKeyLine("""#EXT-X-KEY:METHOD=SAMPLE-AES,KEYFORMAT="urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed"""")
        )

        val tempDir = File(System.getProperty("java.io.tmpdir"), "corin_dl_test_${System.nanoTime()}").apply { mkdirs() }
        try {
            // Atomic .part finalization
            val partFile = File(tempDir, "movie.mp4.part").apply { writeBytes(ByteArray(2048) { 0x1A }) }
            val finalMp4 = File(tempDir, "movie.mp4")
            assertTrue(OfflineDownloadManager.finalizeTempFile(partFile, finalMp4))
            assertFalse(partFile.exists())
            assertTrue(finalMp4.exists())
            assertTrue("Valid >1KB binary MP4 should pass verification", OfflineDownloadManager.verifyOfflinePlayable(finalMp4))

            // Reject HTML error page masquerading as .mp4
            val fakeHtmlMp4 = File(tempDir, "fake.mp4").apply {
                writeText("<!DOCTYPE html><html><body>403 Forbidden" + " ".repeat(1500) + "</body></html>")
            }
            assertFalse("HTML page must fail offline playability verification", OfflineDownloadManager.verifyOfflinePlayable(fakeHtmlMp4))

            // Reject tiny truncated file
            val tinyFile = File(tempDir, "tiny.mp4").apply { writeBytes(ByteArray(128)) }
            assertFalse("Tiny <1KB file must fail verification", OfflineDownloadManager.verifyOfflinePlayable(tinyFile))

            // Valid local HLS folder with local key + local segment
            val hlsDir = File(tempDir, "hls_ok").apply { mkdirs() }
            File(hlsDir, "key_0.key").writeBytes(ByteArray(16) { 0x05 })
            File(hlsDir, "seg_00001.ts").writeBytes(ByteArray(4096) { 0x47 })
            val okManifest = File(hlsDir, "index.m3u8").apply {
                writeText(
                    """
                    #EXTM3U
                    #EXT-X-VERSION:3
                    #EXT-X-KEY:METHOD=AES-128,URI="key_0.key"
                    #EXTINF:6.0,
                    seg_00001.ts
                    #EXT-X-ENDLIST
                    """.trimIndent()
                )
            }
            assertTrue("Complete local HLS bundle should pass verification", OfflineDownloadManager.verifyOfflinePlayable(okManifest))

            // Broken HLS still pointing to remote HTTP key must fail offline check
            val remoteManifest = File(hlsDir, "broken_index.m3u8")
            val brokenDir = File(tempDir, "hls_broken").apply { mkdirs() }
            File(brokenDir, "seg_00001.ts").writeBytes(ByteArray(4096))
            val brokenIdx = File(brokenDir, "index.m3u8").apply {
                writeText(
                    """
                    #EXTM3U
                    #EXT-X-KEY:METHOD=AES-128,URI="https://cdn.example.com/key.bin"
                    #EXTINF:6.0,
                    seg_00001.ts
                    """.trimIndent()
                )
            }
            assertFalse("HLS with remote key URI must fail offline verification", OfflineDownloadManager.verifyOfflinePlayable(brokenIdx))
            remoteManifest.delete()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // -------------------------------------------------------------------------
    // Phase 6: Non-Destructive Room v3 -> v4 Migration & Stale Download Recovery
    // -------------------------------------------------------------------------

    @Test
    fun roomMigration3To4PreservesUserDataAndReconcilesOrphanedDownloads() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "corin_migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // 1. Seed a real Room v3 SQLite database on disk with existing user records
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `offline_downloads` (
                `id` TEXT NOT NULL,
                `profileId` TEXT NOT NULL,
                `mediaId` TEXT NOT NULL,
                `mediaType` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `episodeTitle` TEXT NOT NULL,
                `posterUrl` TEXT NOT NULL,
                `streamUrl` TEXT NOT NULL,
                `localFilePath` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `progressPercent` INTEGER NOT NULL,
                `sizeBytes` INTEGER NOT NULL,
                `createdAtMs` INTEGER NOT NULL,
                `autoDeleteAtMs` INTEGER NOT NULL,
                `headersJson` TEXT NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `guest_profiles` (
                `id` TEXT NOT NULL, `name` TEXT NOT NULL, `avatarKey` TEXT NOT NULL,
                `kidsMode` INTEGER NOT NULL, `pinCode` TEXT, `preferredAudioLang` TEXT NOT NULL,
                `preferredSubLang` TEXT NOT NULL, `autoDeleteHours` INTEGER NOT NULL,
                `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `guest_watchlist` (
                `id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `mediaId` TEXT NOT NULL,
                `mediaType` TEXT NOT NULL, `title` TEXT NOT NULL, `posterUrl` TEXT NOT NULL,
                `backdropUrl` TEXT NOT NULL, `year` TEXT NOT NULL, `rating` REAL NOT NULL,
                `trackingStatus` TEXT NOT NULL, `favorite` INTEGER NOT NULL,
                `episodesWatched` INTEGER NOT NULL, `totalEpisodes` INTEGER NOT NULL,
                `createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `guest_progress` (
                `id` TEXT NOT NULL, `profileId` TEXT NOT NULL, `mediaId` TEXT NOT NULL,
                `mediaType` TEXT NOT NULL, `title` TEXT NOT NULL, `episodeTitle` TEXT NOT NULL,
                `posterUrl` TEXT NOT NULL, `backdropUrl` TEXT NOT NULL,
                `seasonNumber` INTEGER NOT NULL, `episodeNumber` INTEGER NOT NULL,
                `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL,
                `streamUrl` TEXT NOT NULL, `sourceLabel` TEXT NOT NULL,
                `completed` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL,
                `updatedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `guest_sources` (
                `id` TEXT NOT NULL, `name` TEXT NOT NULL, `sourceType` TEXT NOT NULL,
                `url` TEXT NOT NULL, `description` TEXT NOT NULL, `enabled` INTEGER NOT NULL,
                `priority` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL,
                `updatedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO offline_downloads VALUES (
                'dl_v3_1', 'main_profile', 'imdb_tt1375666', 'MOVIE', 'Inception', '2010',
                'https://img.example.com/p.jpg', 'https://cdn.example.com/v.mp4', '',
                'DOWNLOADING', 42, 1048576, 1700000000000, 0, ''
            )
            """.trimIndent()
        )
        rawDb.execSQL(
            """
            INSERT INTO guest_profiles VALUES (
                'main_profile', 'Cinema Fan', 'cyan_bot', 0, NULL, 'hi', 'en', 48, 1700000000000, 1700000000000
            )
            """.trimIndent()
        )
        rawDb.version = 3
        rawDb.close()

        // 2. Open with Room v4 using ALL_MIGRATIONS (no fallbackToDestructiveMigration!)
        val migratedDb = Room.databaseBuilder(context, CorinDatabase::class.java, dbName)
            .addMigrations(*CorinDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val migratedDownload: OfflineDownloadEntity? = migratedDb.offlineDownloadDao().getById("dl_v3_1")
            assertNotNull("v3 download row must survive v3->v4 migration", migratedDownload)
            assertEquals("Inception", migratedDownload!!.title)
            assertEquals(42, migratedDownload.progressPercent)
            assertEquals("", migratedDownload.errorMessage)
            assertEquals(0L, migratedDownload.totalBytes)

            // 3. Reconcile stale orphaned DOWNLOADING row cleanly without crashing
            val manager = OfflineDownloadManager(context, migratedDb.offlineDownloadDao())
            manager.reconcileStaleDownloads()
            val afterReconcile = migratedDb.offlineDownloadDao().getById("dl_v3_1")
            assertEquals("FAILED", afterReconcile?.status)
            assertTrue(afterReconcile?.errorMessage.orEmpty().contains("interrupted", ignoreCase = true))
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }
}
