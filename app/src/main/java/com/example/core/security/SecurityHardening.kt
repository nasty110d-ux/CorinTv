package com.example.core.security

import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * URL validation, redirect verification, bounded response reading, and log/cloud redaction.
 * Prevents untrusted provider scripts or links from reaching loopback, private LAN,
 * or link-local metadata addresses, and prevents unbounded memory reads.
 */
object SafeUrlValidator {

    const val MAX_REDIRECTS = 5
    const val DEFAULT_MAX_BODY_BYTES = 1_500_000L

    private val SENSITIVE_QUERY_KEYS = setOf(
        "password", "pass", "pwd", "token", "auth", "auth_token", "access_token",
        "apikey", "api_key", "key", "secret", "sig", "signature", "username", "user",
        "session", "cookie", "jwt"
    )

    data class ValidationResult(
        val allowed: Boolean,
        val normalizedUrl: String = "",
        val reason: String? = null
    )

    fun validateRemoteUrl(
        rawUrl: String,
        allowCleartextHttp: Boolean = false,
        resolveDns: Boolean = true
    ): ValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) {
            return ValidationResult(false, reason = "Empty URL")
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return ValidationResult(false, reason = "Malformed URL")

        val scheme = uri.scheme?.lowercase().orEmpty()
        when (scheme) {
            "https" -> Unit
            "http" -> if (!allowCleartextHttp) {
                return ValidationResult(false, reason = "Cleartext HTTP is disabled by default")
            }
            else -> return ValidationResult(false, reason = "Unsupported URL scheme: $scheme")
        }

        val host = uri.host?.trim()?.lowercase().orEmpty()
        if (host.isBlank()) {
            return ValidationResult(false, reason = "Missing host")
        }

        if (isBlockedHostname(host)) {
            return ValidationResult(false, reason = "Blocked private or local host")
        }

        if (resolveDns) {
            val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull()
            if (addresses != null) {
                if (addresses.any { isPrivateOrReservedAddress(it) }) {
                    return ValidationResult(false, reason = "Host resolves to a private or reserved network address")
                }
            } else if (looksLikeLiteralIp(host)) {
                return ValidationResult(false, reason = "Invalid IP address")
            }
        }

        return ValidationResult(true, normalizedUrl = trimmed)
    }

    fun isBlockedHostname(rawHost: String): Boolean {
        val host = rawHost.trim().trimStart('[').trimEnd(']').lowercase()
        if (host.isBlank()) return true
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".lan") ||
            host.endsWith(".home.arpa") ||
            host == "metadata.google.internal" ||
            host == "instance-data"
        ) {
            return true
        }
        if (looksLikeLiteralIp(host)) {
            val literalAddr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            return isPrivateOrReservedAddress(literalAddr)
        }
        return false
    }

    private fun looksLikeLiteralIp(host: String): Boolean {
        val cleaned = host.trimStart('[').trimEnd(']')
        if (cleaned.contains(':')) return true // IPv6 literal
        val parts = cleaned.split('.')
        return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
    }

    fun isPrivateOrReservedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        return when (address) {
            is Inet4Address -> {
                val b = address.address
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8,
                // 169.254.0.0/16 (link-local / cloud metadata), 172.16.0.0/12,
                // 192.168.0.0/16, 198.18.0.0/15, 224.0.0.0/4+
                b0 == 0 ||
                    b0 == 10 ||
                    (b0 == 100 && b1 in 64..127) ||
                    b0 == 127 ||
                    (b0 == 169 && b1 == 254) ||
                    (b0 == 172 && b1 in 16..31) ||
                    (b0 == 192 && b1 == 168) ||
                    (b0 == 198 && (b1 == 18 || b1 == 19)) ||
                    b0 >= 224
            }
            is Inet6Address -> {
                val b = address.address
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                // Unique local fc00::/7, link-local fe80::/10, IPv4-mapped ::ffff:0:0/96
                val isUniqueLocal = (b0 and 0xFE) == 0xFC
                val isLinkLocal = b0 == 0xFE && (b1 and 0xC0) == 0x80
                val isIpv4Mapped = (0..9).all { b[it] == 0.toByte() } &&
                    b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
                if (isIpv4Mapped) {
                    val v4 = InetAddress.getByAddress(b.copyOfRange(12, 16))
                    return isPrivateOrReservedAddress(v4)
                }
                isUniqueLocal || isLinkLocal
            }
            else -> true
        }
    }

    /**
     * Executes an HTTP request using a non-auto-redirecting OkHttpClient while validating
     * every redirect destination (up to [maxRedirects]) against [validateRemoteUrl].
     */
    @Throws(IOException::class)
    fun executeWithValidatedRedirects(
        client: OkHttpClient,
        initialRequest: Request,
        allowCleartextHttp: Boolean = false,
        maxRedirects: Int = MAX_REDIRECTS
    ): Response {
        var currentReq = initialRequest
        val initialCheck = validateRemoteUrl(currentReq.url.toString(), allowCleartextHttp)
        if (!initialCheck.allowed) {
            throw IOException("Blocked request URL: ${initialCheck.reason}")
        }

        var redirects = 0
        while (true) {
            val response = client.newCall(currentReq).execute()
            val code = response.code
            val location = response.header("Location")
            val isRedirect = code in setOf(301, 302, 303, 307, 308) && !location.isNullOrBlank()
            if (!isRedirect) {
                return response
            }
            val resolvedNextUrl = currentReq.url.resolve(location!!)?.toString()
            response.close()
            if (resolvedNextUrl.isNullOrBlank()) {
                throw IOException("Invalid redirect target")
            }
            if (redirects >= maxRedirects) {
                throw IOException("Too many redirects ($maxRedirects)")
            }
            val nextCheck = validateRemoteUrl(resolvedNextUrl, allowCleartextHttp)
            if (!nextCheck.allowed) {
                throw IOException("Blocked redirect destination: ${nextCheck.reason}")
            }
            val nextBuilder = currentReq.newBuilder().url(resolvedNextUrl)
            if (code == 303 || ((code == 301 || code == 302) && currentReq.method == "POST")) {
                nextBuilder.get()
            }
            // Do not leak Authorization/Cookie headers across different hosts
            val prevHost = currentReq.url.host
            val nextUriHost = runCatching { URI(resolvedNextUrl).host }.getOrNull()
            if (!prevHost.equals(nextUriHost, ignoreCase = true)) {
                nextBuilder.removeHeader("Authorization")
                nextBuilder.removeHeader("Cookie")
            }
            currentReq = nextBuilder.build()
            redirects++
        }
    }

    fun readBoundedText(response: Response, maxBytes: Long = DEFAULT_MAX_BODY_BYTES): String =
        readBoundedBodyString(response.body, maxBytes)

    fun readBoundedText(body: ResponseBody?, maxBytes: Long = DEFAULT_MAX_BODY_BYTES): String =
        readBoundedBodyString(body, maxBytes)

    /**
     * Reads up to [maxBytes] from [body] without allocating unbounded memory.
     */
    fun readBoundedBodyString(body: ResponseBody?, maxBytes: Long = DEFAULT_MAX_BODY_BYTES): String {
        if (body == null || maxBytes <= 0L) return ""
        val declaredLength = body.contentLength()
        if (declaredLength > maxBytes) {
            throw IOException("Response exceeds maximum allowed size ($maxBytes bytes)")
        }
        val out = ByteArrayOutputStream(minOf(maxBytes, 65_536L).toInt())
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        body.byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                val remaining = (maxBytes - total).toInt()
                if (remaining <= 0) {
                    throw IOException("Response stream exceeded limit ($maxBytes bytes)")
                }
                val toWrite = minOf(read, remaining)
                out.write(buffer, 0, toWrite)
                total += toWrite
                if (read > remaining) {
                    throw IOException("Response stream exceeded limit ($maxBytes bytes)")
                }
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }

    /**
     * Strips userinfo and query parameters so tokens/passwords are never printed to Logcat.
     */
    fun redactUrlForLogging(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val scheme = uri.scheme ?: "url"
            val host = uri.host ?: "unknown"
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val safePath = (uri.rawPath ?: "").replace(Regex("/%7B[^/]+%7D", RegexOption.IGNORE_CASE), "/<config>")
            "$scheme://$host$portPart$safePath"
        }.getOrElse {
            trimmed.substringBefore("?").substringBefore("#").take(64)
        }
    }

    /**
     * Returns true if a URL appears to contain embedded credentials or auth tokens.
     */
    fun containsCredentialsOrTokens(rawUrl: String): Boolean {
        val lower = rawUrl.lowercase()
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull()
        if (!uri?.rawUserInfo.isNullOrBlank()) return true
        if (lower.contains("auth_token") || lower.contains("access_token") || lower.contains("password=")) {
            return true
        }
        val query = uri?.rawQuery.orEmpty()
        if (query.isNotBlank()) {
            val keys = query.split("&").map { it.substringBefore("=").lowercase() }
            if (keys.any { it in SENSITIVE_QUERY_KEYS }) return true
        }
        return false
    }

    /**
     * Removes credentials and sensitive query tokens before syncing source references to cloud storage.
     */
    fun stripCredentialsForCloudSync(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return ""
        return runCatching {
            val uri = URI(trimmed)
            val filteredQuery = uri.rawQuery?.split("&")
                ?.filter { pair ->
                    val k = pair.substringBefore("=").lowercase()
                    k.isNotBlank() && k !in SENSITIVE_QUERY_KEYS
                }
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            val safePath = (uri.rawPath ?: "").replace(Regex("/%7B[^/]+%7D", RegexOption.IGNORE_CASE), "/redacted-config")
            URI(uri.scheme, null, uri.host, uri.port, safePath, filteredQuery, uri.rawFragment).toString()
        }.getOrElse {
            trimmed.substringBefore("?")
        }
    }
}

/**
 * Salted PBKDF2-HMAC-SHA256 PIN hashing and constant-time verification.
 * Never persists raw profile PINs in plaintext.
 */
object ProfilePinHasher {
    private const val PREFIX = "pbkdf2_sha256"
    private const val ITERATIONS = 65_536
    private const val KEY_LENGTH_BITS = 256
    private val secureRandom = SecureRandom()

    fun isHashed(stored: String?): Boolean {
        return !stored.isNullOrBlank() && stored.startsWith("$PREFIX$")
    }

    fun hashPin(rawPin: String?): String? {
        val digits = rawPin?.trim()?.filter(Char::isDigit)?.take(6)?.takeIf { it.isNotEmpty() }
            ?: return null
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        val derived = deriveKey(digits, salt, ITERATIONS)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hashB64 = Base64.encodeToString(derived, Base64.NO_WRAP)
        return "$PREFIX$$ITERATIONS$$saltB64$$hashB64"
    }

    fun verifyPin(rawPin: String, storedValue: String?): Boolean {
        if (storedValue.isNullOrBlank()) return true
        val cleanInput = rawPin.trim().filter(Char::isDigit)
        if (cleanInput.isEmpty()) return false
        if (!isHashed(storedValue)) {
            // Legacy compatibility for pre-upgrade plain PINs during migration
            return MessageDigest.isEqual(
                cleanInput.toByteArray(Charsets.UTF_8),
                storedValue.trim().toByteArray(Charsets.UTF_8)
            )
        }
        val parts = storedValue.split("$")
        if (parts.size != 4) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations !in 10_000..500_000) return false
        val salt = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(parts[3], Base64.NO_WRAP) }.getOrNull() ?: return false
        val actual = deriveKey(cleanInput, salt, iterations)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun deriveKey(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } catch (_: Exception) {
            // Fallback on older JVMs if PBKDF2WithHmacSHA256 provider is unavailable
            val digest = MessageDigest.getInstance("SHA-256")
            var acc = salt + pin.toByteArray(Charsets.UTF_8)
            repeat(minOf(iterations, 4096)) {
                acc = digest.digest(acc)
            }
            acc
        } finally {
            spec.clearPassword()
        }
    }
}
