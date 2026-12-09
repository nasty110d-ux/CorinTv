package com.example.core.sources

import android.util.Log
import com.example.core.model.AiringItem
import com.example.core.model.CanonicalMedia
import com.example.core.model.EpisodeItem
import com.example.core.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AniListService {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val endpoint = "https://graphql.anilist.co"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchTrendingAnime(page: Int = 1, perPage: Int = 16): List<CanonicalMedia> =
        withContext(Dispatchers.IO) {
            val query = """
                query (${'$'}page: Int, ${'$'}perPage: Int) {
                  Page(page: ${'$'}page, perPage: ${'$'}perPage) {
                    media(type: ANIME, sort: TRENDING_DESC, isAdult: false) {
                      id
                      idMal
                      title { english romaji native }
                      description(asHtml: false)
                      coverImage { extraLarge large }
                      bannerImage
                      seasonYear
                      averageScore
                      genres
                      episodes
                      duration
                      status
                      studios(isMain: true) { nodes { name } }
                    }
                  }
                }
            """.trimIndent()
            val variables = JSONObject().put("page", page).put("perPage", perPage)
            parseMediaPage(executeGraphQl(query, variables))
        }

    suspend fun fetchPopularAnime(perPage: Int = 16): List<CanonicalMedia> =
        withContext(Dispatchers.IO) {
            val query = """
                query (${'$'}perPage: Int) {
                  Page(page: 1, perPage: ${'$'}perPage) {
                    media(type: ANIME, sort: POPULARITY_DESC, isAdult: false) {
                      id
                      idMal
                      title { english romaji native }
                      description(asHtml: false)
                      coverImage { extraLarge large }
                      bannerImage
                      seasonYear
                      averageScore
                      genres
                      episodes
                      duration
                      status
                      studios(isMain: true) { nodes { name } }
                    }
                  }
                }
            """.trimIndent()
            val variables = JSONObject().put("perPage", perPage)
            parseMediaPage(executeGraphQl(query, variables))
        }

    suspend fun searchAnime(term: String, perPage: Int = 16): List<CanonicalMedia> =
        withContext(Dispatchers.IO) {
            if (term.isBlank()) return@withContext emptyList()
            val query = """
                query (${'$'}search: String, ${'$'}perPage: Int) {
                  Page(page: 1, perPage: ${'$'}perPage) {
                    media(type: ANIME, search: ${'$'}search, sort: POPULARITY_DESC, isAdult: false) {
                      id
                      idMal
                      title { english romaji native }
                      description(asHtml: false)
                      coverImage { extraLarge large }
                      bannerImage
                      seasonYear
                      averageScore
                      genres
                      episodes
                      duration
                      status
                      studios(isMain: true) { nodes { name } }
                    }
                  }
                }
            """.trimIndent()
            val variables = JSONObject().put("search", term.trim()).put("perPage", perPage)
            parseMediaPage(executeGraphQl(query, variables))
        }

    suspend fun fetchAiringSchedule(perPage: Int = 14): List<AiringItem> =
        withContext(Dispatchers.IO) {
            val nowSec = System.currentTimeMillis() / 1000L
            val query = """
                query (${'$'}now: Int, ${'$'}perPage: Int) {
                  Page(page: 1, perPage: ${'$'}perPage) {
                    airingSchedules(airingAt_greater: ${'$'}now, sort: TIME) {
                      episode
                      airingAt
                      timeUntilAiring
                      media {
                        id
                        idMal
                        isAdult
                        title { english romaji native }
                        description(asHtml: false)
                        coverImage { extraLarge large }
                        bannerImage
                        seasonYear
                        averageScore
                        genres
                        episodes
                        duration
                        status
                        studios(isMain: true) { nodes { name } }
                      }
                    }
                  }
                }
            """.trimIndent()
            val variables = JSONObject().put("now", nowSec).put("perPage", perPage)
            val root = executeGraphQl(query, variables) ?: return@withContext emptyList()
            val schedules = root.optJSONObject("data")
                ?.optJSONObject("Page")
                ?.optJSONArray("airingSchedules")
                ?: return@withContext emptyList()
            val list = mutableListOf<AiringItem>()
            for (i in 0 until schedules.length()) {
                val item = schedules.optJSONObject(i) ?: continue
                val mediaObj = item.optJSONObject("media") ?: continue
                if (mediaObj.optBoolean("isAdult", false)) continue
                val canonical = parseSingleMedia(mediaObj) ?: continue
                list.add(
                    AiringItem(
                        media = canonical,
                        nextEpisode = item.optInt("episode", 1),
                        airingAtEpochSec = item.optLong("airingAt", 0L),
                        timeUntilSeconds = item.optLong("timeUntilAiring", 0L)
                    )
                )
            }
            list
        }

    suspend fun fetchAnimeDetail(anilistId: Int): CanonicalMedia? =
        withContext(Dispatchers.IO) {
            val query = """
                query (${'$'}id: Int) {
                  Media(id: ${'$'}id, type: ANIME) {
                    id
                    idMal
                    title { english romaji native }
                    description(asHtml: false)
                    coverImage { extraLarge large }
                    bannerImage
                    seasonYear
                    averageScore
                    genres
                    episodes
                    duration
                    status
                    studios(isMain: true) { nodes { name } }
                    streamingEpisodes { title thumbnail }
                  }
                }
            """.trimIndent()
            val variables = JSONObject().put("id", anilistId)
            val root = executeGraphQl(query, variables) ?: return@withContext null
            val mediaObj = root.optJSONObject("data")?.optJSONObject("Media") ?: return@withContext null
            parseSingleMedia(mediaObj)
        }

    private fun executeGraphQl(query: String, variables: JSONObject): JSONObject? {
        return try {
            val payload = JSONObject()
                .put("query", query)
                .put("variables", variables)
            val request = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Accept", "application/json")
                .header("User-Agent", "CorinTv/1.0")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                JSONObject(body)
            }
        } catch (e: Exception) {
            Log.w("AniListService", "GraphQL request failed: ${e.message}")
            null
        }
    }

    private fun parseMediaPage(root: JSONObject?): List<CanonicalMedia> {
        val arr = root?.optJSONObject("data")
            ?.optJSONObject("Page")
            ?.optJSONArray("media")
            ?: return emptyList()
        val results = mutableListOf<CanonicalMedia>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            parseSingleMedia(obj)?.let { results.add(it) }
        }
        return results
    }

    private fun parseSingleMedia(obj: JSONObject): CanonicalMedia? {
        val id = obj.optInt("id", 0)
        if (id == 0) return null
        val malId = obj.optInt("idMal", 0).takeIf { it > 0 }
        val titleObj = obj.optJSONObject("title")
        val title = titleObj?.optString("english").takeIf { !it.isNullOrBlank() && it != "null" }
            ?: titleObj?.optString("romaji").takeIf { !it.isNullOrBlank() && it != "null" }
            ?: titleObj?.optString("native").orEmpty()
        if (title.isBlank()) return null

        val coverObj = obj.optJSONObject("coverImage")
        val poster = coverObj?.optString("extraLarge").takeIf { !it.isNullOrBlank() && it != "null" }
            ?: coverObj?.optString("large").orEmpty()
        val banner = obj.optString("bannerImage").takeIf { it.isNotBlank() && it != "null" } ?: poster
        val rawDesc = obj.optString("description", "")
            .replace(Regex("<[^>]*>"), " ")
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace(Regex("\\s+"), " ")
            .trim()
        val score = obj.optInt("averageScore", 0) / 10.0
        val year = obj.optInt("seasonYear", 0).takeIf { it > 0 }?.toString().orEmpty()
        val epCount = obj.optInt("episodes", 0)
        val duration = obj.optInt("duration", 0)
        val runtime = if (duration > 0) "${duration}m / ep" else ""
        val genres = mutableListOf<String>()
        val gArr: JSONArray? = obj.optJSONArray("genres")
        if (gArr != null) {
            for (i in 0 until gArr.length()) {
                val g = gArr.optString(i)
                if (g.isNotBlank()) genres.add(g)
            }
        }
        val studio = obj.optJSONObject("studios")
            ?.optJSONArray("nodes")
            ?.optJSONObject(0)
            ?.optString("name")
            .orEmpty()

        val episodes = mutableListOf<EpisodeItem>()
        val streamEps = obj.optJSONArray("streamingEpisodes")
        if (streamEps != null && streamEps.length() > 0) {
            for (i in 0 until minOf(streamEps.length(), 48)) {
                val epObj = streamEps.optJSONObject(i) ?: continue
                episodes.add(
                    EpisodeItem(
                        id = "anilist_${id}_ep_${i + 1}",
                        seasonNumber = 1,
                        episodeNumber = i + 1,
                        title = epObj.optString("title", "Episode ${i + 1}"),
                        thumbnailUrl = epObj.optString("thumbnail", banner)
                    )
                )
            }
        } else if (epCount > 0) {
            for (ep in 1..minOf(epCount, 24)) {
                episodes.add(
                    EpisodeItem(
                        id = "anilist_${id}_ep_$ep",
                        seasonNumber = 1,
                        episodeNumber = ep,
                        title = "Episode $ep",
                        thumbnailUrl = banner
                    )
                )
            }
        }

        return CanonicalMedia(
            id = "anilist_$id",
            type = MediaType.ANIME,
            title = title,
            subtitle = studio.ifBlank { "Anime" },
            overview = rawDesc,
            posterUrl = poster,
            backdropUrl = banner,
            year = year,
            rating = score,
            genres = genres,
            runtime = runtime,
            anilistId = id,
            malId = malId,
            totalEpisodes = epCount,
            status = obj.optString("status", ""),
            sourceOrigin = "AniList",
            episodes = episodes,
            studioOrCountry = studio
        )
    }
}
