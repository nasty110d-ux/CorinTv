package com.example.core.data.firebase

import android.content.Context
import com.example.R
import com.example.core.data.CorinUserStore
import com.example.core.model.CanonicalMedia
import com.example.core.model.MediaSourceDoc
import com.example.core.model.MediaType
import com.example.core.model.SourceType
import com.example.core.model.TrackingStatus
import com.example.core.model.UserProfileDoc
import com.example.core.model.WatchProgressDoc
import com.example.core.model.WatchlistItemDoc
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CorinCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : CorinUserStore {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "doc_${System.currentTimeMillis()}" }
    }

    override fun observeProfiles(userId: String): Flow<List<UserProfileDoc>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/profiles"
        emitAll(
            db.collection("users").document(userId).collection("profiles")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(UserProfileDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    override fun observeWatchlist(userId: String): Flow<List<WatchlistItemDoc>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/watchlist"
        emitAll(
            db.collection("users").document(userId).collection("watchlist")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(WatchlistItemDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    override fun observeProgress(userId: String): Flow<List<WatchProgressDoc>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/progress"
        emitAll(
            db.collection("users").document(userId).collection("progress")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(WatchProgressDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: 0L }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    override fun observeSources(userId: String): Flow<List<MediaSourceDoc>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/sources"
        emitAll(
            db.collection("users").document(userId).collection("sources")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(MediaSourceDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.priority }
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    override suspend fun ensureDefaultData(userId: String, seedDefaultCatalog: Boolean): Result<Unit> {
        val profilePath = "users/$userId/profiles/main_profile"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }

            val mainProfileRef = db.collection("users").document(uid)
                .collection("profiles").document("main_profile")
            val mainSnap = mainProfileRef.get().await()
            if (!mainSnap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "name" to "Cinema Main",
                    "avatarKey" to "coral_cinema",
                    "kidsMode" to false,
                    "preferredAudioLang" to "hi",
                    "preferredSubLang" to "en",
                    "autoDeleteHours" to 48L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                mainProfileRef.set(payload).await()
            }

            val starterSources = listOf(
                Triple(
                    "cinemeta_official",
                    "Cinemeta Catalog",
                    mapOf(
                        "userId" to uid,
                        "name" to "Cinemeta Catalog",
                        "sourceType" to SourceType.STREMIO_ADDON.name,
                        "url" to "https://v3-cinemeta.strem.io/manifest.json",
                        "description" to "Built-in Stremio HTTP+JSON movies & series metadata catalog",
                        "enabled" to true,
                        "priority" to 10L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ),
                Triple(
                    "starter_nuvio_moviebox",
                    "MovieBox (Web)",
                    mapOf(
                        "userId" to uid,
                        "name" to "MovieBox (Web)",
                        "sourceType" to SourceType.REPO_PREVIEW.name,
                        "url" to "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json#moviebox?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fmoviebox.js",
                        "description" to "Nuvio • Real-time multi-audio movies, series, anime & Asian dramas",
                        "enabled" to true,
                        "priority" to 11L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ),
                Triple(
                    "starter_nuvio_castletv",
                    "Castle TV",
                    mapOf(
                        "userId" to uid,
                        "name" to "Castle TV",
                        "sourceType" to SourceType.REPO_PREVIEW.name,
                        "url" to "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json#castle?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fcastle.js",
                        "description" to "Nuvio • Real-time HD movies, series & multi-audio streams",
                        "enabled" to true,
                        "priority" to 12L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ),
                Triple(
                    "starter_cs_streamplay",
                    "StreamPlay",
                    mapOf(
                        "userId" to uid,
                        "name" to "StreamPlay",
                        "sourceType" to SourceType.REPO_PREVIEW.name,
                        "url" to "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json#streamplay?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fvidsrc.js",
                        "description" to "CloudStream • Multi-server 4K/1080p movies, series & anime",
                        "enabled" to true,
                        "priority" to 14L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ),
                Triple(
                    "starter_nuvio_anivortex",
                    "AniVortex",
                    mapOf(
                        "userId" to uid,
                        "name" to "AniVortex",
                        "sourceType" to SourceType.REPO_PREVIEW.name,
                        "url" to "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json#hianime?script=https%3A%2F%2Fraw.githubusercontent.com%2FNuvioPlugin%2FAll-in-One-Nuvio%2Frefs%2Fheads%2Fmain%2Fproviders%2Fhianime.js",
                        "description" to "Nuvio • Fast sub & dub anime streaming & downloads",
                        "enabled" to true,
                        "priority" to 16L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ),
                Triple(
                    "nuvioplugin_repo",
                    "NuvioPlugin (nuvioplugin.com)",
                    mapOf(
                        "userId" to uid,
                        "name" to "NuvioPlugin (nuvioplugin.com)",
                        "sourceType" to SourceType.REPO_PREVIEW.name,
                        "url" to "https://raw.githubusercontent.com/NuvioPlugin/All-in-One-Nuvio/refs/heads/main/manifest.json",
                        "description" to "Nuvio Repository • Browse & install Nuvio JS providers",
                        "enabled" to true,
                        "priority" to 95L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ),
                Triple(
                    "cloudstream_phisher_repo",
                    "CloudStreamRepo (cloudstreamrepo.com)",
                    mapOf(
                        "userId" to uid,
                        "name" to "CloudStreamRepo (cloudstreamrepo.com)",
                        "sourceType" to SourceType.REPO_PREVIEW.name,
                        "url" to "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/refs/heads/builds/repo.json",
                        "description" to "CloudStream Repository • Browse & install CloudStream sub-providers",
                        "enabled" to true,
                        "priority" to 96L,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            )

            if (seedDefaultCatalog) {
                starterSources.forEach { (docId, _, payload) ->
                    val ref = db.collection("users").document(uid).collection("sources").document(docId)
                    val snap = ref.get().await()
                    if (!snap.exists()) {
                        ref.set(payload).await()
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, profilePath)
            Result.failure(e)
        }
    }

    override suspend fun createProfile(
        name: String,
        avatarKey: String,
        kidsMode: Boolean,
        pinCode: String?,
        autoDeleteHours: Long
    ): Result<String> {
        val cleanName = name.trim().take(30)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles"
        return try {
            require(cleanName.isNotEmpty()) { "Profile name is required" }
            val uid = requireUserId()
            val docId = sanitizeDocId("profile_${cleanName.lowercase()}_${System.currentTimeMillis() % 10000}")
            val docRef = db.collection("users").document(uid).collection("profiles").document(docId)
            docPath = docRef.path
            // Keep profile PIN hashes strictly on-device; never upload PINs to Firebase
            val payload = mapOf<String, Any>(
                "userId" to uid,
                "name" to cleanName,
                "avatarKey" to avatarKey.take(40).ifBlank { "coral_cinema" },
                "kidsMode" to kidsMode,
                "preferredAudioLang" to "hi",
                "preferredSubLang" to "en",
                "autoDeleteHours" to autoDeleteHours.coerceIn(0L, 720L),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateProfileAutoDelete(profileId: String, autoDeleteHours: Long): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeDocId(profileId)
            val docRef = db.collection("users").document(uid).collection("profiles").document(safeId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "autoDeleteHours" to autoDeleteHours.coerceIn(0L, 720L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteProfile(profileId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/profiles/$profileId"
        return try {
            val uid = requireUserId()
            val safeId = sanitizeDocId(profileId)
            val docRef = db.collection("users").document(uid).collection("profiles").document(safeId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun upsertWatchlistItem(
        profileId: String,
        media: CanonicalMedia,
        status: TrackingStatus,
        favorite: Boolean,
        episodesWatched: Int
    ): Result<Unit> {
        val docId = sanitizeDocId("${profileId}_${media.id}")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("watchlist").document(docId)
            docPath = docRef.path
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "title" to media.title.take(200).ifBlank { "Untitled" },
                        "posterUrl" to media.posterUrl.take(1000),
                        "backdropUrl" to media.backdropUrl.take(1000),
                        "year" to media.year.take(16),
                        "rating" to media.rating.coerceIn(0.0, 10.0),
                        "trackingStatus" to status.name,
                        "favorite" to favorite,
                        "episodesWatched" to episodesWatched.coerceIn(0, 10000).toLong(),
                        "totalEpisodes" to media.totalEpisodes.coerceIn(0, 10000).toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "profileId" to profileId.take(128).ifBlank { "main_profile" },
                    "mediaId" to media.id.take(128),
                    "mediaType" to media.type.name,
                    "title" to media.title.take(200).ifBlank { "Untitled" },
                    "posterUrl" to media.posterUrl.take(1000),
                    "backdropUrl" to media.backdropUrl.take(1000),
                    "year" to media.year.take(16),
                    "rating" to media.rating.coerceIn(0.0, 10.0),
                    "trackingStatus" to status.name,
                    "favorite" to favorite,
                    "episodesWatched" to episodesWatched.coerceIn(0, 10000).toLong(),
                    "totalEpisodes" to media.totalEpisodes.coerceIn(0, 10000).toLong(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun removeWatchlistItem(itemId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/watchlist/$itemId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("watchlist").document(itemId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun saveWatchProgress(
        profileId: String,
        mediaId: String,
        mediaType: MediaType,
        title: String,
        episodeTitle: String,
        posterUrl: String,
        backdropUrl: String,
        seasonNumber: Int,
        episodeNumber: Int,
        positionMs: Long,
        durationMs: Long,
        streamUrl: String,
        sourceLabel: String
    ): Result<Unit> {
        val docId = sanitizeDocId("${profileId}_${mediaId}")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/progress/$docId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("progress").document(docId)
            docPath = docRef.path
            val safePos = positionMs.coerceIn(0L, 86400000L)
            val safeDur = durationMs.coerceIn(0L, 86400000L)
            val completed = safeDur > 0L && (safePos.toDouble() / safeDur.toDouble()) >= 0.88
            val existingSnap = docRef.get().await()
            // Never sync private or tokenized stream URLs to Firebase; store mediaId + episode + safe sourceLabel only
            val safeCloudStreamUrl = ""
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "title" to title.take(200).ifBlank { "Untitled" },
                        "episodeTitle" to episodeTitle.take(200),
                        "posterUrl" to posterUrl.take(1000),
                        "backdropUrl" to backdropUrl.take(1000),
                        "seasonNumber" to seasonNumber.coerceIn(0, 500).toLong(),
                        "episodeNumber" to episodeNumber.coerceIn(0, 10000).toLong(),
                        "positionMs" to safePos,
                        "durationMs" to safeDur,
                        "streamUrl" to safeCloudStreamUrl,
                        "sourceLabel" to sourceLabel.take(120),
                        "completed" to completed,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "userId" to uid,
                    "profileId" to profileId.take(128).ifBlank { "main_profile" },
                    "mediaId" to mediaId.take(128),
                    "mediaType" to mediaType.name,
                    "title" to title.take(200).ifBlank { "Untitled" },
                    "episodeTitle" to episodeTitle.take(200),
                    "posterUrl" to posterUrl.take(1000),
                    "backdropUrl" to backdropUrl.take(1000),
                    "seasonNumber" to seasonNumber.coerceIn(0, 500).toLong(),
                    "episodeNumber" to episodeNumber.coerceIn(0, 10000).toLong(),
                    "positionMs" to safePos,
                    "durationMs" to safeDur,
                    "streamUrl" to safeCloudStreamUrl,
                    "sourceLabel" to sourceLabel.take(120),
                    "completed" to completed,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun removeProgress(progressId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/progress/$progressId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("progress").document(progressId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun addSource(
        name: String,
        sourceType: SourceType,
        url: String,
        description: String,
        priority: Int
    ): Result<Unit> {
        val cleanName = name.trim().take(120)
        val cloudSafeUrl = com.example.core.security.SafeUrlValidator.stripCredentialsForCloudSync(url).take(2000)
        val docId = sanitizeDocId("src_${cleanName.lowercase()}_${System.currentTimeMillis() % 100000}")
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sources/$docId"
        return try {
            require(cleanName.isNotEmpty() && cloudSafeUrl.isNotEmpty()) { "Source name and URL are required" }
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("sources").document(docId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to cleanName,
                "sourceType" to sourceType.name,
                "url" to cloudSafeUrl,
                "description" to description.trim().take(300),
                "enabled" to true,
                "priority" to priority.coerceIn(0, 100).toLong(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun toggleSourceEnabled(sourceId: String, enabled: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sources/$sourceId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("sources").document(sourceId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "enabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun removeSource(sourceId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/sources/$sourceId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("sources").document(sourceId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private fun handleFlowError(error: Throwable, op: OperationType, path: String, uid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
