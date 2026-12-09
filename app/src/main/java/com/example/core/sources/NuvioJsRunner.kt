package com.example.core.sources

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import com.example.core.model.StreamCandidate
import com.example.core.model.StreamHealthStatus
import com.example.core.security.SafeUrlValidator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardened WebView JavaScript runner for Nuvio provider modules (`providers/<name>.js`).
 * - Blocks private, loopback, and link-local destinations across initial requests and redirects.
 * - Enforces request timeouts, response-size limits, and per-call network fetch quotas.
 * - Uses isolated per-call JS scopes (no shared mutable global arguments across concurrent calls).
 */
class NuvioJsRunner(
    private val appContext: Context? = null,
    private val allowLegacyHttpProvider: () -> Boolean = { false }
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(6, 2, TimeUnit.MINUTES))
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scriptCache = ConcurrentHashMap<String, String>()
    private val streamCache = ConcurrentHashMap<String, List<StreamCandidate>>()
    private val pendingCalls = ConcurrentHashMap<String, CompletableDeferred<String>>()
    private val callFetchCounts = ConcurrentHashMap<String, AtomicInteger>()

    @Volatile
    private var webView: WebView? = null

    @Volatile
    private var isBootstrapped = false

    private val mainHandler = Handler(Looper.getMainLooper())

    fun warmUp() {
        bridgeScope.launch {
            ensureWebViewReady()
        }
    }

    fun clearCaches() {
        scriptCache.clear()
        streamCache.clear()
    }

    companion object {
        private const val TAG = "NuvioJsRunner"
        const val MAX_FETCHES_PER_CALL = 20
        const val MAX_SCRIPT_BYTES = 2_000_000L
        const val MAX_FETCH_BODY_BYTES = 1_500_000L
        const val MAX_EXECUTION_TIMEOUT_MS = 10_000L

        fun resolveScriptUrl(manifestUrl: String, rawFilename: String): String {
            val cleanFile = rawFilename.trim()
            if (cleanFile.isBlank()) return ""
            if (cleanFile.startsWith("http://", true) || cleanFile.startsWith("https://", true)) {
                return cleanFile
            }
            val cleanManifest = SmartLinkClassifier.sanitizeUrl(manifestUrl)
            val baseDir = cleanManifest.substringBefore("?").substringBeforeLast('/')
            return "$baseDir/${cleanFile.trimStart('/')}"
        }

        fun encodeInstallUrlWithScript(repoUrl: String, slug: String, scriptUrl: String): String {
            val cleanRepo = SmartLinkClassifier.sanitizeUrl(repoUrl)
            return if (scriptUrl.startsWith("http://", true) || scriptUrl.startsWith("https://", true)) {
                val encoded = URLEncoder.encode(scriptUrl, "UTF-8")
                "$cleanRepo#$slug?js=$encoded"
            } else {
                "$cleanRepo#$slug"
            }
        }

        fun extractScriptUrlFromInstallUrl(installUrl: String): String? {
            val idx = if (installUrl.contains("?js=")) installUrl.indexOf("?js=") + 4
            else if (installUrl.contains("?script=")) installUrl.indexOf("?script=") + 8
            else -1
            if (idx < 0) return null
            val raw = installUrl.substring(idx).substringBefore("&")
            return runCatching { URLDecoder.decode(raw, "UTF-8") }
                .getOrNull()
                ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }

        fun stripScriptQueryParam(installUrl: String): String {
            return installUrl.substringBefore("?js=").substringBefore("?script=").trim().trimEnd('/')
        }

        fun parseNuvioStreamsJson(
            rawJson: String,
            providerName: String,
            latencyMs: Long = 100L
        ): List<StreamCandidate> {
            val trimmed = rawJson.trim()
            if (trimmed.isBlank() || trimmed == "null" || trimmed == "undefined") return emptyList()
            val arr = runCatching {
                when {
                    trimmed.startsWith("[") -> JSONArray(trimmed)
                    trimmed.startsWith("{") -> {
                        val obj = JSONObject(trimmed)
                        obj.optJSONArray("streams") ?: JSONArray().put(obj)
                    }
                    else -> null
                }
            }.getOrNull() ?: return emptyList()

            val results = mutableListOf<StreamCandidate>()
            for (i in 0 until minOf(arr.length(), 40)) {
                val obj = arr.optJSONObject(i) ?: continue
                val directUrl = listOf(
                    obj.optString("url", ""),
                    obj.optString("link", ""),
                    obj.optString("streamUrl", ""),
                    obj.optString("file", ""),
                    obj.optString("src", "")
                ).firstOrNull { it.trim().startsWith("http://", true) || it.trim().startsWith("https://", true) }
                    ?.trim()
                    ?: continue

                val rawName = obj.optString("name", "").trim()
                val rawTitle = obj.optString("title", obj.optString("description", "")).trim()
                val rawQuality = obj.optString("quality", "").trim()
                val displayTitle = listOf(rawName, rawTitle, rawQuality)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" • ")
                    .replace("\n", " • ")
                    .ifBlank { "$providerName Stream ${i + 1}" }

                val detectedHeight = SmartStreamRanker.detectResolutionHeight("$rawQuality $displayTitle", directUrl)
                val quality = when {
                    detectedHeight >= 4000 -> "8K UHD"
                    detectedHeight >= 2160 -> "4K UHD"
                    detectedHeight >= 1440 -> "1440p"
                    detectedHeight >= 1080 -> "1080p"
                    detectedHeight >= 720 -> "720p"
                    detectedHeight >= 480 -> "480p"
                    detectedHeight > 0 -> "${detectedHeight}p"
                    rawQuality.isNotBlank() && !rawQuality.equals("auto", true) -> rawQuality.take(12)
                    directUrl.contains(".m3u8", true) -> "HLS"
                    directUrl.contains(".mpd", true) -> "DASH"
                    else -> "Unknown"
                }

                val headers = mutableMapOf<String, String>()
                val headersObj = obj.optJSONObject("headers")
                    ?: obj.optJSONObject("behaviorHints")?.optJSONObject("proxyHeaders")?.optJSONObject("request")
                if (headersObj != null) {
                    val keys = headersObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = headersObj.optString(k).trim()
                        if (k.isNotBlank() && v.isNotBlank()) headers[k] = v
                    }
                }

                var subUrl: String? = null
                val subsArr = obj.optJSONArray("subtitles")
                if (subsArr != null && subsArr.length() > 0) {
                    subUrl = subsArr.optJSONObject(0)?.optString("url")?.trim()
                        ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                }

                val detectedLang = when {
                    displayTitle.contains("dual", true) || displayTitle.contains("multi", true) -> "Dual Audio"
                    displayTitle.contains("hindi", true) || Regex("(?<![a-z])hin(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "Hindi"
                    displayTitle.contains("tamil", true) -> "Tamil"
                    displayTitle.contains("telugu", true) -> "Telugu"
                    displayTitle.contains("japanese", true) || Regex("(?<![a-z])jpn(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "Japanese"
                    displayTitle.contains("korean", true) || Regex("(?<![a-z])kor(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "Korean"
                    displayTitle.contains("english", true) || Regex("(?<![a-z])eng(?![a-z])", RegexOption.IGNORE_CASE).containsMatchIn(displayTitle) -> "English"
                    else -> "Unknown"
                }

                results.add(
                    StreamCandidate(
                        id = "nuvio_${providerName.hashCode()}_${i}_${directUrl.hashCode()}",
                        title = displayTitle,
                        streamUrl = directUrl,
                        sourceName = providerName,
                        quality = quality,
                        language = detectedLang,
                        subtitleUrl = subUrl,
                        headers = headers,
                        latencyMs = latencyMs,
                        isHealthy = false,
                        healthStatus = StreamHealthStatus.UNVERIFIED
                    )
                )
            }
            return results.distinctBy { it.streamUrl }
        }
    }

    suspend fun runProviderGetStreams(
        providerName: String,
        scriptUrl: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        imdbId: String? = null,
        title: String = "",
        year: String = "",
        timeoutMs: Long = 7_000L
    ): List<StreamCandidate> {
        if (appContext == null) return emptyList()
        val allowHttp = allowLegacyHttpProvider()
        val scriptValidation = SafeUrlValidator.validateRemoteUrl(scriptUrl, allowCleartextHttp = allowHttp)
        if (!scriptValidation.allowed) {
            Log.w(TAG, "Blocked provider script URL: ${scriptValidation.reason}")
            return emptyList()
        }
        val safeTimeoutMs = timeoutMs.coerceIn(1_500L, MAX_EXECUTION_TIMEOUT_MS)
        val cacheKey = "${scriptUrl}_${tmdbId}_${imdbId.orEmpty()}_${title}_${mediaType}_${season ?: 0}_${episode ?: 0}"
        streamCache[cacheKey]?.let { if (it.isNotEmpty()) return it }

        val start = System.currentTimeMillis()
        val jsCode = fetchScriptText(scriptUrl) ?: return emptyList()
        ensureWebViewReady()

        val callId = "call_${UUID.randomUUID().toString().replace("-", "")}"
        val deferred = CompletableDeferred<String>()
        pendingCalls[callId] = deferred
        callFetchCounts[callId] = AtomicInteger(0)

        val codeB64 = Base64.encodeToString(jsCode.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val argsJson = JSONObject().apply {
            put("callId", callId)
            put("tmdbId", tmdbId)
            put("imdbId", imdbId ?: "")
            put("title", title)
            put("year", year)
            put("mediaType", mediaType)
            if (season != null) put("season", season) else put("season", JSONObject.NULL)
            if (episode != null) put("episode", episode) else put("episode", JSONObject.NULL)
        }.toString()

        val invokeJs = "window.__corinRunNuvio('$codeB64', $argsJson);"
        mainHandler.post {
            try {
                webView?.evaluateJavascript(invokeJs, null)
            } catch (e: Exception) {
                pendingCalls.remove(callId)?.complete("[]")
                Log.w(TAG, "evaluateJavascript failed: ${e.message}")
            }
        }

        val rawJson = try {
            withTimeoutOrNull(safeTimeoutMs) { deferred.await() } ?: "[]"
        } finally {
            pendingCalls.remove(callId)
            callFetchCounts.remove(callId)
        }
        val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        val parsed = parseNuvioStreamsJson(rawJson, providerName, latency)
        if (parsed.isNotEmpty()) {
            if (streamCache.size > 40) streamCache.clear()
            streamCache[cacheKey] = parsed
        }
        return parsed
    }

    private suspend fun fetchScriptText(scriptUrl: String): String? = withContext(Dispatchers.IO) {
        scriptCache[scriptUrl]?.let { return@withContext it }
        val allowHttp = allowLegacyHttpProvider()
        val validation = SafeUrlValidator.validateRemoteUrl(scriptUrl, allowCleartextHttp = allowHttp)
        if (!validation.allowed) {
            Log.w(TAG, "Blocked script fetch: ${validation.reason}")
            return@withContext null
        }
        try {
            val req = Request.Builder()
                .url(validation.normalizedUrl)
                .header("User-Agent", "CorinTv/1.0 (Android)")
                .build()
            SafeUrlValidator.executeWithValidatedRedirects(
                client = httpClient,
                initialRequest = req,
                allowCleartextHttp = allowHttp
            ).use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val text = SafeUrlValidator.readBoundedBodyString(resp.body, MAX_SCRIPT_BYTES)
                if (text.isNotBlank()) {
                    if (scriptCache.size > 24) scriptCache.clear()
                    scriptCache[scriptUrl] = text
                    return@withContext text
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching Nuvio script ${SafeUrlValidator.redactUrlForLogging(scriptUrl)}: ${e.message}")
        }
        null
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureWebViewReady() {
        if (isBootstrapped && webView != null) return
        val ctx = appContext ?: return
        val ready = CompletableDeferred<Unit>()
        mainHandler.post {
            try {
                if (webView == null) {
                    val wv = WebView(ctx.applicationContext)
                    wv.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = false
                        allowFileAccess = false
                        allowContentAccess = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        blockNetworkImage = true
                    }
                    wv.addJavascriptInterface(JsBridge(), "CorinBridge")
                    wv.loadDataWithBaseURL(
                        "https://corintv.local/",
                        BOOTSTRAP_HTML,
                        "text/html",
                        "UTF-8",
                        null
                    )
                    webView = wv
                }
                mainHandler.postDelayed({
                    isBootstrapped = true
                    if (!ready.isCompleted) ready.complete(Unit)
                }, 70L)
            } catch (e: Exception) {
                Log.w(TAG, "WebView init failed: ${e.message}")
                if (!ready.isCompleted) ready.complete(Unit)
            }
        }
        withTimeoutOrNull(2500L) { ready.await() }
    }

    private inner class JsBridge {
        @JavascriptInterface
        fun onResult(callId: String, json: String) {
            pendingCalls.remove(callId)?.complete(json)
        }

        @JavascriptInterface
        fun onError(callId: String, message: String) {
            Log.w(TAG, "Nuvio script error [$callId]: $message")
            pendingCalls.remove(callId)?.complete("[]")
        }

        @JavascriptInterface
        fun httpFetch(callId: String, reqId: String, url: String, method: String, headersJson: String, body: String) {
            bridgeScope.launch {
                val responsePayload = executeHttpFetch(callId, url, method, headersJson, body)
                val b64 = Base64.encodeToString(responsePayload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                mainHandler.post {
                    try {
                        val safeReqId = reqId.replace(Regex("[^a-zA-Z0-9_]"), "")
                        webView?.evaluateJavascript("window.__corinResolveFetch('$safeReqId', '$b64');", null)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        @JavascriptInterface
        fun md5Hex(inputB64: String): String {
            return runCatching {
                val bytes = Base64.decode(inputB64, Base64.DEFAULT)
                MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun sha256Hex(inputB64: String): String {
            return runCatching {
                val bytes = Base64.decode(inputB64, Base64.DEFAULT)
                MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun hmacMd5B64(dataB64: String, keyB64: String): String {
            return runCatching {
                val data = Base64.decode(dataB64, Base64.DEFAULT)
                val key = Base64.decode(keyB64, Base64.DEFAULT)
                val mac = Mac.getInstance("HmacMD5")
                mac.init(SecretKeySpec(key, "HmacMD5"))
                Base64.encodeToString(mac.doFinal(data), Base64.NO_WRAP)
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun hmacSha256B64(dataB64: String, keyB64: String): String {
            return runCatching {
                val data = Base64.decode(dataB64, Base64.DEFAULT)
                val key = Base64.decode(keyB64, Base64.DEFAULT)
                val mac = Mac.getInstance("HmacSHA256")
                mac.init(SecretKeySpec(key, "HmacSHA256"))
                Base64.encodeToString(mac.doFinal(data), Base64.NO_WRAP)
            }.getOrDefault("")
        }

        @JavascriptInterface
        fun aesCbcDecryptB64(cipherB64: String, keyB64: String, ivB64: String): String {
            return runCatching {
                val cipherBytes = Base64.decode(cipherB64.trim(), Base64.DEFAULT)
                val rawKey = Base64.decode(keyB64.trim(), Base64.DEFAULT)
                val keyBytes = when {
                    rawKey.size in setOf(16, 24, 32) -> rawKey
                    rawKey.size > 32 -> rawKey.copyOf(32)
                    rawKey.size > 16 -> rawKey.copyOf(16)
                    else -> ByteArray(16) { i -> if (i < rawKey.size) rawKey[i] else 0 }
                }
                val rawIv = if (ivB64.isNotBlank()) Base64.decode(ivB64.trim(), Base64.DEFAULT) else keyBytes
                val ivBytes = ByteArray(16) { i -> if (i < rawIv.size) rawIv[i] else 0 }
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(ivBytes))
                val out = cipher.doFinal(cipherBytes)
                Base64.encodeToString(out, Base64.NO_WRAP)
            }.getOrDefault("")
        }
    }

    internal fun executeHttpFetch(
        callId: String,
        url: String,
        method: String,
        headersJson: String,
        body: String
    ): String {
        val out = JSONObject()
        val counter = callFetchCounts[callId]
        if (callId.isBlank() || (counter != null && counter.incrementAndGet() > MAX_FETCHES_PER_CALL)) {
            out.put("ok", false)
            out.put("status", 429)
            out.put("error", "Per-provider fetch quota exceeded")
            out.put("body", "")
            return out.toString()
        }
        val allowHttp = allowLegacyHttpProvider()
        val validation = SafeUrlValidator.validateRemoteUrl(url, allowCleartextHttp = allowHttp)
        if (!validation.allowed) {
            out.put("ok", false)
            out.put("status", 403)
            out.put("error", validation.reason ?: "Blocked URL")
            out.put("body", "")
            return out.toString()
        }
        return try {
            val reqBuilder = Request.Builder().url(validation.normalizedUrl)
            var hasUa = false
            var contentType = "application/json"
            val hdrObj = runCatching { JSONObject(headersJson) }.getOrNull()
            if (hdrObj != null) {
                val keys = hdrObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = hdrObj.optString(k)
                    if (k.equals("User-Agent", true)) hasUa = true
                    if (k.equals("Content-Type", true)) contentType = v
                    if (k.isNotBlank() && v.isNotBlank()) reqBuilder.header(k, v)
                }
            }
            if (!hasUa) {
                reqBuilder.header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
            }
            val verb = method.uppercase().ifBlank { "GET" }
            if (verb == "POST" || verb == "PUT" || verb == "PATCH") {
                reqBuilder.method(verb, body.take(256_000).toRequestBody(contentType.toMediaTypeOrNull()))
            } else if (verb == "HEAD") {
                reqBuilder.head()
            } else {
                reqBuilder.get()
            }
            SafeUrlValidator.executeWithValidatedRedirects(
                client = httpClient,
                initialRequest = reqBuilder.build(),
                allowCleartextHttp = allowHttp
            ).use { resp ->
                val respBody = SafeUrlValidator.readBoundedBodyString(resp.body, MAX_FETCH_BODY_BYTES)
                val respHeaders = JSONObject()
                resp.headers.names().forEach { name ->
                    respHeaders.put(name.lowercase(), resp.headers[name].orEmpty())
                }
                out.put("ok", resp.isSuccessful)
                out.put("status", resp.code)
                out.put("url", resp.request.url.toString())
                out.put("headers", respHeaders)
                out.put("body", respBody)
                out.toString()
            }
        } catch (e: Exception) {
            out.put("ok", false)
            out.put("status", 0)
            out.put("error", e.message ?: "Network error")
            out.put("body", "")
            out.toString()
        }
    }
}

private const val BOOTSTRAP_HTML = """<!DOCTYPE html>
<html><head><meta charset="utf-8"><script>
(function() {
  var pendingFetches = {};
  var fetchSeq = 1;

  function bytesToB64(bytes) {
    var bin = '';
    for (var i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i] & 0xff);
    return btoa(bin);
  }

  function b64ToBytes(b64) {
    var clean = String(b64 || '').replace(/[^A-Za-z0-9+/=]/g, '');
    while (clean.length % 4 !== 0) clean += '=';
    var bin = atob(clean);
    var bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes;
  }

  function decodeB64Utf8(b64) {
    return new TextDecoder('utf-8').decode(b64ToBytes(b64));
  }

  function encodeUtf8B64(str) {
    return bytesToB64(new TextEncoder().encode(String(str || '')));
  }

  function bytesToHex(bytes) {
    var hex = '';
    for (var i = 0; i < bytes.length; i++) {
      var h = (bytes[i] & 0xff).toString(16);
      hex += (h.length === 1 ? '0' + h : h);
    }
    return hex;
  }

  function hexToBytes(hex) {
    var s = String(hex || '').replace(/[^0-9a-fA-F]/g, '');
    var out = new Uint8Array(Math.floor(s.length / 2));
    for (var i = 0; i < out.length; i++) {
      out[i] = parseInt(s.substr(i * 2, 2), 16);
    }
    return out;
  }

  window.Buffer = {
    from: function(input, enc) {
      var e = String(enc || 'utf8').toLowerCase();
      var bytes = (e === 'base64') ? b64ToBytes(input) : (e === 'hex' ? hexToBytes(input) : new TextEncoder().encode(String(input || '')));
      return {
        toString: function(targetEnc) {
          var te = String(targetEnc || 'utf8').toLowerCase();
          if (te === 'base64') return bytesToB64(bytes);
          if (te === 'hex') return bytesToHex(bytes);
          return new TextDecoder('utf-8').decode(bytes);
        }
      };
    }
  };

  function makeFakeResponse(status, url, bodyStr, headersMap) {
    var hdrs = headersMap || {};
    return {
      ok: status >= 200 && status < 300,
      status: status,
      url: url,
      headers: {
        get: function(k) { return hdrs[String(k || '').toLowerCase()] || null; },
        has: function(k) { return String(k || '').toLowerCase() in hdrs; }
      },
      text: function() { return Promise.resolve(bodyStr); },
      json: function() {
        try { return Promise.resolve(JSON.parse(bodyStr || 'null')); }
        catch (err) { return Promise.reject(err); }
      }
    };
  }

  window.__corinResolveFetch = function(reqId, b64Payload) {
    var cb = pendingFetches[reqId];
    if (!cb) return;
    delete pendingFetches[reqId];
    try {
      var data = JSON.parse(decodeB64Utf8(b64Payload));
      cb.resolve(makeFakeResponse(data.status || 0, data.url || '', data.body || '', data.headers || {}));
    } catch (e) {
      cb.reject(e);
    }
  };

  function makeScopedFetch(callId) {
    return function(url, opts) {
      var uStr = String(url || '');
      return new Promise(function(resolve, reject) {
        var reqId = 'f_' + (fetchSeq++);
        pendingFetches[reqId] = { resolve: resolve, reject: reject };
        var o = opts || {};
        var method = (o.method || 'GET').toUpperCase();
        var hdrs = {};
        if (o.headers) {
          if (typeof o.headers.forEach === 'function') {
            o.headers.forEach(function(v, k) { hdrs[k] = String(v); });
          } else {
            Object.keys(o.headers).forEach(function(k) { hdrs[k] = String(o.headers[k]); });
          }
        }
        var body = o.body != null ? (typeof o.body === 'string' ? o.body : JSON.stringify(o.body)) : '';
        CorinBridge.httpFetch(String(callId || ''), reqId, uStr, method, JSON.stringify(hdrs), body);
      });
    };
  }
  window.fetch = function() {
    return Promise.reject(new Error('Global fetch disabled; use scoped provider fetch'));
  };

  function makeCheerioShim() {
    function wrap(nodes) {
      var arr = Array.isArray(nodes) ? nodes.filter(Boolean) : (nodes ? [nodes] : []);
      var obj = {
        length: arr.length,
        get: function(idx) { return idx === undefined ? arr.slice() : arr[idx]; },
        toArray: function() { return arr.slice(); },
        each: function(fn) { arr.forEach(function(el, i) { fn.call(el, i, el); }); return obj; },
        map: function(fn) { return wrap(arr.map(function(el, i) { return fn.call(el, i, el); })); },
        find: function(sel) {
          var out = [];
          arr.forEach(function(el) {
            if (el && el.querySelectorAll) {
              try { el.querySelectorAll(sel).forEach(function(n) { out.push(n); }); } catch (_) {}
            }
          });
          return wrap(out);
        },
        first: function() { return wrap(arr[0] ? [arr[0]] : []); },
        last: function() { return wrap(arr.length ? [arr[arr.length - 1]] : []); },
        eq: function(i) { var idx = i < 0 ? arr.length + i : i; return wrap(arr[idx] ? [arr[idx]] : []); },
        parent: function() { return wrap(arr.map(function(el) { return el && el.parentElement; }).filter(Boolean)); },
        children: function(sel) {
          var out = [];
          arr.forEach(function(el) {
            if (el && el.children) {
              Array.from(el.children).forEach(function(c) {
                if (!sel || (c.matches && c.matches(sel))) out.push(c);
              });
            }
          });
          return wrap(out);
        },
        next: function() { return wrap(arr.map(function(el) { return el && el.nextElementSibling; }).filter(Boolean)); },
        prev: function() { return wrap(arr.map(function(el) { return el && el.previousElementSibling; }).filter(Boolean)); },
        attr: function(name) { return arr[0] && arr[0].getAttribute ? arr[0].getAttribute(name) : undefined; },
        text: function() { return arr.map(function(el) { return el ? (el.textContent || '') : ''; }).join(''); },
        html: function() { return arr[0] && arr[0].innerHTML != null ? arr[0].innerHTML : ''; },
        filter: function(sel) {
          if (typeof sel === 'function') return wrap(arr.filter(function(el, i) { return sel.call(el, i, el); }));
          return wrap(arr.filter(function(el) { try { return el && el.matches && el.matches(sel); } catch (_) { return false; } }));
        }
      };
      for (var i = 0; i < arr.length; i++) obj[i] = arr[i];
      return obj;
    }
    return {
      load: function(html) {
        var doc = new DOMParser().parseFromString(String(html || ''), 'text/html');
        var fn = function(sel, ctx) {
          if (!sel) return wrap([]);
          if (typeof sel === 'string') {
            var root = ctx && ctx.querySelectorAll ? ctx : doc;
            try { return wrap(Array.from(root.querySelectorAll(sel))); } catch (_) { return wrap([]); }
          }
          if (sel.length !== undefined && sel.each) return sel;
          return wrap([sel]);
        };
        fn.html = function() { return doc.documentElement ? doc.documentElement.outerHTML : ''; };
        fn.root = function() { return wrap([doc.documentElement]); };
        return fn;
      }
    };
  }

  function makeAxiosShim(defaults, fetchFn) {
    var base = defaults || {};
    var activeFetch = fetchFn || window.fetch;
    function req(cfg) {
      var c = typeof cfg === 'string' ? { url: cfg } : (cfg || {});
      var fullUrl = (base.baseURL && !/^https?:\/\//i.test(c.url || '')) ? (base.baseURL.replace(/\/$/, '') + '/' + String(c.url || '').replace(/^\//, '')) : (c.url || '');
      if (c.params) {
        var qs = new URLSearchParams(c.params).toString();
        if (qs) fullUrl += (fullUrl.indexOf('?') >= 0 ? '&' : '?') + qs;
      }
      var hdrs = Object.assign({}, base.headers || {}, c.headers || {});
      return activeFetch(fullUrl, { method: c.method || 'GET', headers: hdrs, body: c.data }).then(function(res) {
        return res.text().then(function(txt) {
          var parsed = txt;
          try { parsed = JSON.parse(txt); } catch (_) {}
          return { data: parsed, status: res.status, headers: hdrs, ok: res.ok };
        });
      });
    }
    req.get = function(u, c) { return req(Object.assign({}, c || {}, { url: u, method: 'GET' })); };
    req.post = function(u, d, c) { return req(Object.assign({}, c || {}, { url: u, data: d, method: 'POST' })); };
    req.create = function(d) { return makeAxiosShim(d, activeFetch); };
    req.default = req;
    return req;
  }

  // Full native Android-backed CryptoJS implementation (WordArray, Base64, Utf8, Hex, MD5, HmacMD5, AES-CBC)
  function bytesToWords(bytes) {
    var words = [];
    for (var i = 0; i < bytes.length; i++) {
      words[i >>> 2] = (words[i >>> 2] || 0) | ((bytes[i] & 0xff) << (24 - (i % 4) * 8));
    }
    return words;
  }

  function wordsToBytes(words, sigBytes) {
    var len = typeof sigBytes === 'number' ? sigBytes : (words.length * 4);
    var out = new Uint8Array(Math.max(0, len));
    for (var i = 0; i < out.length; i++) {
      out[i] = ((words[i >>> 2] || 0) >>> (24 - (i % 4) * 8)) & 0xff;
    }
    return out;
  }

  function createWordArray(wordsOrBytes, sigBytes) {
    var bytes;
    if (wordsOrBytes instanceof Uint8Array) {
      bytes = typeof sigBytes === 'number' ? wordsOrBytes.slice(0, sigBytes) : wordsOrBytes;
    } else if (Array.isArray(wordsOrBytes)) {
      var allZero = wordsOrBytes.length > 4 && typeof sigBytes !== 'number' && wordsOrBytes.every(function(x) { return x === 0; });
      if (allZero) {
        bytes = new Uint8Array(wordsOrBytes.length);
      } else {
        bytes = wordsToBytes(wordsOrBytes, typeof sigBytes === 'number' ? sigBytes : wordsOrBytes.length * 4);
      }
    } else {
      bytes = new Uint8Array(0);
    }
    var wa = {
      words: bytesToWords(bytes),
      sigBytes: bytes.length,
      _bytes: function() { return wordsToBytes(this.words, this.sigBytes); },
      concat: function(other) {
        var b1 = this._bytes();
        var b2 = other && typeof other._bytes === 'function' ? other._bytes() : wordsToBytes((other && other.words) || [], other && other.sigBytes);
        var merged = new Uint8Array(b1.length + b2.length);
        merged.set(b1, 0);
        merged.set(b2, b1.length);
        this.words = bytesToWords(merged);
        this.sigBytes = merged.length;
        return this;
      },
      clone: function() {
        return createWordArray(this._bytes());
      },
      toString: function(encoder) {
        var enc = encoder || cryptoShim.enc.Hex;
        if (enc && typeof enc.stringify === 'function') return enc.stringify(this);
        return bytesToHex(this._bytes());
      }
    };
    return wa;
  }

  function inputToB64(val) {
    if (val && typeof val._bytes === 'function') return bytesToB64(val._bytes());
    if (val && Array.isArray(val.words)) return bytesToB64(wordsToBytes(val.words, val.sigBytes));
    return encodeUtf8B64(String(val == null ? '' : val));
  }

  var cryptoShim = {
    lib: {
      WordArray: {
        create: function(words, sigBytes) { return createWordArray(words, sigBytes); }
      }
    },
    enc: {
      Utf8: {
        stringify: function(wa) {
          if (typeof wa === 'string') return wa;
          var b = wa && typeof wa._bytes === 'function' ? wa._bytes() : wordsToBytes((wa && wa.words) || [], wa && wa.sigBytes);
          return new TextDecoder('utf-8').decode(b);
        },
        parse: function(str) {
          return createWordArray(new TextEncoder().encode(String(str || '')));
        }
      },
      Base64: {
        stringify: function(wa) {
          if (typeof wa === 'string') return encodeUtf8B64(wa);
          var b = wa && typeof wa._bytes === 'function' ? wa._bytes() : wordsToBytes((wa && wa.words) || [], wa && wa.sigBytes);
          return bytesToB64(b);
        },
        parse: function(b64) {
          return createWordArray(b64ToBytes(b64));
        }
      },
      Hex: {
        stringify: function(wa) {
          if (typeof wa === 'string') return wa;
          var b = wa && typeof wa._bytes === 'function' ? wa._bytes() : wordsToBytes((wa && wa.words) || [], wa && wa.sigBytes);
          return bytesToHex(b);
        },
        parse: function(hex) {
          return createWordArray(hexToBytes(hex));
        }
      }
    },
    mode: { CBC: 'CBC', ECB: 'ECB' },
    pad: { Pkcs7: 'Pkcs7', NoPadding: 'NoPadding' },
    MD5: function(input) {
      var hex = CorinBridge.md5Hex(inputToB64(input));
      return createWordArray(hexToBytes(hex));
    },
    SHA256: function(input) {
      var hex = CorinBridge.sha256Hex(inputToB64(input));
      return createWordArray(hexToBytes(hex));
    },
    HmacMD5: function(data, key) {
      var outB64 = CorinBridge.hmacMd5B64(inputToB64(data), inputToB64(key));
      return createWordArray(b64ToBytes(outB64));
    },
    HmacSHA256: function(data, key) {
      var outB64 = CorinBridge.hmacSha256B64(inputToB64(data), inputToB64(key));
      return createWordArray(b64ToBytes(outB64));
    },
    AES: {
      decrypt: function(cipher, key, cfg) {
        var cipherB64 = typeof cipher === 'string' ? cipher : (cipher && cipher.ciphertext ? cryptoShim.enc.Base64.stringify(cipher.ciphertext) : inputToB64(cipher));
        var keyB64 = inputToB64(key);
        var ivB64 = (cfg && cfg.iv) ? inputToB64(cfg.iv) : keyB64;
        var plainB64 = CorinBridge.aesCbcDecryptB64(cipherB64, keyB64, ivB64);
        if (!plainB64) return createWordArray(new Uint8Array(0));
        return createWordArray(b64ToBytes(plainB64));
      },
      encrypt: function(plain) {
        return { toString: function() { return String(plain || ''); } };
      }
    }
  };
  cryptoShim.default = cryptoShim;

  var cheerioShim = makeCheerioShim();

  function makeScopedRequire(scopedFetch, scopedAxios) {
    return function corinRequire(modName) {
      var n = String(modName || '').toLowerCase();
      if (n.indexOf('cheerio') >= 0) return cheerioShim;
      if (n.indexOf('axios') >= 0) return scopedAxios;
      if (n.indexOf('fetch') >= 0) return scopedFetch;
      if (n.indexOf('crypto') >= 0) return cryptoShim;
      if (n === 'buffer') return { Buffer: window.Buffer };
      if (n === 'url') return { URL: URL, URLSearchParams: URLSearchParams };
      if (n === 'querystring') return {
        stringify: function(o) { return new URLSearchParams(o || {}).toString(); },
        parse: function(s) { var r = {}; new URLSearchParams(s || '').forEach(function(v, k) { r[k] = v; }); return r; }
      };
      return {};
    };
  }

  window.__corinRunNuvio = function(codeB64, args) {
    var callId = args.callId;
    var scopedFetch = makeScopedFetch(callId);
    var scopedAxios = makeAxiosShim({}, scopedFetch);
    var scopedRequire = makeScopedRequire(scopedFetch, scopedAxios);
    try {
      var code = decodeB64Utf8(codeB64);
      var mod = { exports: {} };
      var runner = new Function('module', 'exports', 'require', 'fetch', 'Buffer', code + '\n;return { mod: module.exports, fn: (typeof getStreams === "function" ? getStreams : null) };');
      var res = runner(mod, mod.exports, scopedRequire, scopedFetch, window.Buffer);
      var getStreamsFn = (res.mod && typeof res.mod.getStreams === 'function' && res.mod.getStreams)
        || (res.mod && res.mod.default && typeof res.mod.default.getStreams === 'function' && res.mod.default.getStreams)
        || (typeof res.mod === 'function' && res.mod)
        || res.fn;
      if (typeof getStreamsFn !== 'function') {
        CorinBridge.onResult(callId, '[]');
        return;
      }
      var primaryId = String(args.tmdbId || args.imdbId || '');
      if (!primaryId) {
        CorinBridge.onResult(callId, '[]');
        return;
      }
      var extraMeta = { imdbId: args.imdbId, title: args.title, year: args.year, tmdbId: args.tmdbId, type: args.mediaType, season: args.season, episode: args.episode };
      Promise.resolve(getStreamsFn(primaryId, String(args.mediaType), args.season, args.episode, extraMeta))
        .catch(function() { return []; })
        .then(function(streams) {
          var arr = Array.isArray(streams) ? streams : (streams && Array.isArray(streams.streams) ? streams.streams : (streams ? [streams] : []));
          if (arr.length === 0 && args.imdbId && args.imdbId !== primaryId) {
            return Promise.resolve(getStreamsFn(String(args.imdbId), String(args.mediaType), args.season, args.episode, extraMeta))
              .catch(function() { return []; });
          }
          return arr;
        })
        .then(function(finalStreams) {
          var outArr = Array.isArray(finalStreams) ? finalStreams : (finalStreams && Array.isArray(finalStreams.streams) ? finalStreams.streams : (finalStreams ? [finalStreams] : []));
          CorinBridge.onResult(callId, JSON.stringify(outArr));
        })
        .catch(function(err) {
          CorinBridge.onError(callId, String(err && err.message ? err.message : err));
        });
    } catch (e) {
      CorinBridge.onError(callId, String(e && e.message ? e.message : e));
    }
  };
})();
</script></head><body></body></html>"""

