package com.example.core.sources

import android.util.Log
import com.example.core.model.SkipInterval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Live AniSkip API client (Yumeiro DNA) to fetch Intro (OP) and Outro (ED) skip intervals.
 */
class AniSkipClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun fetchSkipIntervals(malId: Int, episodeNumber: Int): List<SkipInterval> =
        withContext(Dispatchers.IO) {
            if (malId <= 0 || episodeNumber <= 0) return@withContext emptyList()
            val url = "https://api.aniskip.com/v2/skip-times/$malId/$episodeNumber?types[]=op&types[]=ed&episodeLength=0"
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", "CorinTv/1.0")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext emptyList()
                    val body = response.body?.string() ?: return@withContext emptyList()
                    val root = JSONObject(body)
                    if (!root.optBoolean("found", false)) return@withContext emptyList()
                    val results = root.optJSONArray("results") ?: return@withContext emptyList()
                    val intervals = mutableListOf<SkipInterval>()
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val skipType = item.optString("skipType", "op")
                        val interval = item.optJSONObject("interval") ?: continue
                        val startSec = interval.optDouble("startTime", -1.0)
                        val endSec = interval.optDouble("endTime", -1.0)
                        if (startSec >= 0 && endSec > startSec) {
                            intervals.add(
                                SkipInterval(
                                    type = skipType,
                                    startMs = (startSec * 1000.0).toLong(),
                                    endMs = (endSec * 1000.0).toLong()
                                )
                            )
                        }
                    }
                    intervals
                }
            } catch (e: Exception) {
                Log.w("AniSkipClient", "AniSkip fetch skipped: ${e.message}")
                emptyList()
            }
        }
}
