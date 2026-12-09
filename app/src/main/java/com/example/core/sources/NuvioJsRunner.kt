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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Sandboxed WebView JavaScript runner for Nuvio provider modules (`providers/<name>.js`).
 * - Strictly Play-policy compliant: uses Android's built-in WebView JavaScript interpreter
 *   with file/content/geo access disabled and zero native .dex/.jar/.so binary loading.
 * - Provides a CORS-free OkHttp `fetch()` bridge plus lightweight `cheerio` (DOMParser)
 *   and `axios` shims so community Nuvio providers execute `getStreams(tmdbId, mediaType, season, episode)`.
 */
class NuvioJsRunner(
    private val appContext: Context? = null
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scriptCache = ConcurrentHashMap<String, String>()
    private val streamCache = ConcurrentHashMap<String, List<StreamCandidate>>()
    private val pendingCalls = ConcurrentHashMap<String, CompletableDeferred<String>>()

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

    companion object {
        private const val TAG = "NuvioJsRunner"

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
            val idx = installUrl.indexOf("?js=")
            if (idx < 0) return null
            val raw = installUrl.substring(idx + 4).substringBefore("&")
            return runCatching { URLDecoder.decode(raw, "UTF-8") }
                .getOrNull()
                ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        }

        fun stripScriptQueryParam(installUrl: String): String {
            return installUrl.substringBefore("?js=").trim().trimEnd('/')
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
                    rawQuality.isNotBlank() -> rawQuality.take(12)
                    directUrl.contains(".m3u8", true) -> "HLS"
                    directUrl.contains(".mpd", true) -> "DASH"
                    else -> "HD"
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
                    else -> "Original"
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
                        isHealthy = true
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
        timeoutMs: Long = 7_500L
    ): List<StreamCandidate> {
        if (appContext == null) return emptyList()
        if (!scriptUrl.startsWith("http://", true) && !scriptUrl.startsWith("https://", true)) {
            return emptyList()
        }
        val cacheKey = "${scriptUrl}_${tmdbId}_${imdbId.orEmpty()}_${mediaType}_${season ?: 0}_${episode ?: 0}"
        streamCache[cacheKey]?.let { if (it.isNotEmpty()) return it }

        val start = System.currentTimeMillis()
        val jsCode = fetchScriptText(scriptUrl) ?: return emptyList()
        ensureWebViewReady()

        val callId = "call_${UUID.randomUUID().toString().replace("-", "")}"
        val deferred = CompletableDeferred<String>()
        pendingCalls[callId] = deferred

        val codeB64 = Base64.encodeToString(jsCode.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val argsJson = JSONObject().apply {
            put("callId", callId)
            put("tmdbId", tmdbId)
            put("imdbId", imdbId ?: "")
            put("title", title)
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
            withTimeoutOrNull(timeoutMs) { deferred.await() } ?: "[]"
        } finally {
            pendingCalls.remove(callId)
        }
        val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        val parsed = parseNuvioStreamsJson(rawJson, providerName, latency)
        if (parsed.isNotEmpty()) {
            streamCache[cacheKey] = parsed
        }
        return parsed
    }

    private suspend fun fetchScriptText(scriptUrl: String): String? = withContext(Dispatchers.IO) {
        scriptCache[scriptUrl]?.let { return@withContext it }
        try {
            val req = Request.Builder()
                .url(scriptUrl)
                .header("User-Agent", "CorinTv/1.0 (Android)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val text = resp.body?.string() ?: return@withContext null
                if (text.isNotBlank() && text.length <= 2_500_000) {
                    scriptCache[scriptUrl] = text
                }
                text
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching Nuvio script $scriptUrl: ${e.message}")
            null
        }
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
        fun httpFetch(reqId: String, url: String, method: String, headersJson: String, body: String) {
            bridgeScope.launch {
                val responsePayload = executeHttpFetch(url, method, headersJson, body)
                val b64 = Base64.encodeToString(responsePayload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                mainHandler.post {
                    try {
                        webView?.evaluateJavascript("window.__corinResolveFetch('$reqId', '$b64');", null)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun executeHttpFetch(
        url: String,
        method: String,
        headersJson: String,
        body: String
    ): String {
        val out = JSONObject()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            out.put("ok", false)
            out.put("status", 400)
            out.put("body", "")
            return out.toString()
        }
        return try {
            val reqBuilder = Request.Builder().url(url)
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
                reqBuilder.method(verb, body.toRequestBody(contentType.toMediaTypeOrNull()))
            } else if (verb == "HEAD") {
                reqBuilder.head()
            } else {
                reqBuilder.get()
            }
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty().take(1_500_000)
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

  function decodeB64Utf8(b64) {
    var bin = atob(b64);
    var bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return new TextDecoder('utf-8').decode(bytes);
  }

  function encodeUtf8B64(str) {
    var bytes = new TextEncoder().encode(String(str || ''));
    var bin = '';
    for (var i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
    return btoa(bin);
  }

  window.Buffer = {
    from: function(input, enc) {
      var e = String(enc || 'utf8').toLowerCase();
      var raw = e === 'base64' ? decodeB64Utf8(String(input || '')) : String(input || '');
      return {
        toString: function(targetEnc) {
          var te = String(targetEnc || 'utf8').toLowerCase();
          if (te === 'base64') return encodeUtf8B64(raw);
          return raw;
        }
      };
    }
  };

  window.__corinResolveFetch = function(reqId, b64Payload) {
    var cb = pendingFetches[reqId];
    if (!cb) return;
    delete pendingFetches[reqId];
    try {
      var data = JSON.parse(decodeB64Utf8(b64Payload));
      var hdrMap = data.headers || {};
      cb.resolve({
        ok: !!data.ok,
        status: data.status || 0,
        url: data.url || '',
        headers: {
          get: function(k) { return hdrMap[String(k || '').toLowerCase()] || null; },
          has: function(k) { return String(k || '').toLowerCase() in hdrMap; }
        },
        text: function() { return Promise.resolve(data.body || ''); },
        json: function() {
          try { return Promise.resolve(JSON.parse(data.body || 'null')); }
          catch (err) { return Promise.reject(err); }
        }
      });
    } catch (e) {
      cb.reject(e);
    }
  };

  window.fetch = function(url, opts) {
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
      CorinBridge.httpFetch(reqId, String(url), method, JSON.stringify(hdrs), body);
    });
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

  function makeAxiosShim(defaults) {
    var base = defaults || {};
    function req(cfg) {
      var c = typeof cfg === 'string' ? { url: cfg } : (cfg || {});
      var fullUrl = (base.baseURL && !/^https?:\/\//i.test(c.url || '')) ? (base.baseURL.replace(/\/$/, '') + '/' + String(c.url || '').replace(/^\//, '')) : (c.url || '');
      if (c.params) {
        var qs = new URLSearchParams(c.params).toString();
        if (qs) fullUrl += (fullUrl.indexOf('?') >= 0 ? '&' : '?') + qs;
      }
      var hdrs = Object.assign({}, base.headers || {}, c.headers || {});
      return window.fetch(fullUrl, { method: c.method || 'GET', headers: hdrs, body: c.data }).then(function(res) {
        return res.text().then(function(txt) {
          var parsed = txt;
          try { parsed = JSON.parse(txt); } catch (_) {}
          return { data: parsed, status: res.status, headers: hdrs, ok: res.ok };
        });
      });
    }
    req.get = function(u, c) { return req(Object.assign({}, c || {}, { url: u, method: 'GET' })); };
    req.post = function(u, d, c) { return req(Object.assign({}, c || {}, { url: u, data: d, method: 'POST' })); };
    req.create = function(d) { return makeAxiosShim(d); };
    req.default = req;
    return req;
  }

  var cheerioShim = makeCheerioShim();
  var axiosShim = makeAxiosShim({});
  var cryptoShim = {
    enc: {
      Utf8: { stringify: function(v) { return String(v || ''); }, parse: function(v) { return String(v || ''); } },
      Base64: { stringify: function(v) { return encodeUtf8B64(v); }, parse: function(v) { return decodeB64Utf8(v); } }
    },
    AES: {
      decrypt: function(cipher) { return { toString: function() { return String(cipher || ''); } }; },
      encrypt: function(plain) { return { toString: function() { return String(plain || ''); } }; }
    }
  };

  function corinRequire(modName) {
    var n = String(modName || '').toLowerCase();
    if (n.indexOf('cheerio') >= 0) return cheerioShim;
    if (n.indexOf('axios') >= 0) return axiosShim;
    if (n.indexOf('fetch') >= 0) return window.fetch;
    if (n.indexOf('crypto') >= 0) return cryptoShim;
    if (n === 'buffer') return { Buffer: window.Buffer };
    if (n === 'url') return { URL: URL, URLSearchParams: URLSearchParams };
    if (n === 'querystring') return {
      stringify: function(o) { return new URLSearchParams(o || {}).toString(); },
      parse: function(s) { var r = {}; new URLSearchParams(s || '').forEach(function(v, k) { r[k] = v; }); return r; }
    };
    return {};
  }

  window.__corinRunNuvio = function(codeB64, args) {
    var callId = args.callId;
    try {
      var code = decodeB64Utf8(codeB64);
      var mod = { exports: {} };
      var runner = new Function('module', 'exports', 'require', 'fetch', 'Buffer', code + '\n;return { mod: module.exports, fn: (typeof getStreams === "function" ? getStreams : null) };');
      var res = runner(mod, mod.exports, corinRequire, window.fetch, window.Buffer);
      var getStreamsFn = (res.mod && typeof res.mod.getStreams === 'function' && res.mod.getStreams)
        || (res.mod && res.mod.default && typeof res.mod.default.getStreams === 'function' && res.mod.default.getStreams)
        || (typeof res.mod === 'function' && res.mod)
        || res.fn;
      if (typeof getStreamsFn !== 'function') {
        CorinBridge.onResult(callId, '[]');
        return;
      }
      var primaryId = String(args.tmdbId || args.imdbId || '');
      var extraMeta = { imdbId: args.imdbId, title: args.title, tmdbId: args.tmdbId, type: args.mediaType, season: args.season, episode: args.episode };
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
