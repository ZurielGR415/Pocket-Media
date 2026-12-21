package com.mediapocket.app.domain.url

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pure JVM helper that extracts the first public HTTPS URL from arbitrary shared text,
 * strips common tracking parameters, and rejects insecure or local/private destinations.
 */
object UrlSanitizer {

    private val HTTPS_URL_REGEX = Regex("""https://[^\s<>"'\[\]{}|\\^`]+""", RegexOption.IGNORE_CASE)
    private val TRAILING_PUNCTUATION = charArrayOf('.', ',', ')', '!', '?', '"', '\'', ';', ':')
    private val IPV4_REGEX = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    private val TRACKING_PARAM_NAMES = setOf(
        "fbclid",
        "igsh",
        "igshid",
        "si",
        "ref",
        "share_id",
        "sender_device",
        "is_from_webapp",
    )

    private val DISALLOWED_HOST_SUFFIXES = listOf(
        ".local",
        ".localhost",
        ".internal",
        ".home.arpa",
    )

    /**
     * Extracts and sanitizes the first valid public HTTPS URL found in [rawInput].
     * Returns `null` if no valid public HTTPS URL is present.
     */
    fun extractAndSanitize(rawInput: String): String? {
        if (rawInput.isBlank()) return null

        val candidateMatch = HTTPS_URL_REGEX.find(rawInput.trim()) ?: return null
        var candidate = candidateMatch.value.trimEnd(*TRAILING_PUNCTUATION)

        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return null
        }

        if (!uri.scheme.equals("https", ignoreCase = true)) return null

        val host = uri.host?.lowercase()?.trim() ?: return null
        if (host.isEmpty() || !isPublicHost(host)) return null

        // Reject embedded userinfo credentials (e.g. https://user:pass@example.org)
        if (!uri.rawUserInfo.isNullOrEmpty()) return null

        val cleanedQuery = stripTrackingParams(uri.rawQuery)

        return try {
            URI(
                "https",
                null,
                host,
                if (uri.port == 443) -1 else uri.port,
                uri.rawPath?.ifEmpty { "/" } ?: "/",
                cleanedQuery,
                null,
            ).toString().let { normalized ->
                // Preserve clean URLs without unnecessary trailing slash only if original had no path
                if (uri.rawPath.isNullOrEmpty() && cleanedQuery == null && normalized.endsWith("/")) {
                    normalized.dropLast(1)
                } else {
                    normalized
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun stripTrackingParams(rawQuery: String?): String? {
        if (rawQuery.isNullOrBlank()) return null

        val kept = rawQuery.split('&')
            .filter { it.isNotBlank() }
            .mapNotNull { pair ->
                val eqIndex = pair.indexOf('=')
                val rawKey = if (eqIndex >= 0) pair.substring(0, eqIndex) else pair
                val rawValue = if (eqIndex >= 0) pair.substring(eqIndex + 1) else null

                val decodedKey = decodeQuietly(rawKey).lowercase()
                if (isTrackingParameter(decodedKey)) {
                    null
                } else if (rawValue == null) {
                    rawKey
                } else {
                    "$rawKey=$rawValue"
                }
            }

        return if (kept.isEmpty()) null else kept.joinToString("&")
    }

    private fun isTrackingParameter(lowercaseKey: String): Boolean {
        return lowercaseKey.startsWith("utm_") || lowercaseKey in TRACKING_PARAM_NAMES
    }

    private fun isPublicHost(host: String): Boolean {
        if (host == "localhost" || host == "0.0.0.0" || host == "::1") return false
        if (DISALLOWED_HOST_SUFFIXES.any { host.endsWith(it) }) return false

        // Reject bracketed IPv6 literals pointing to loopback, unspecified, link-local, or unique local ranges
        if (host.startsWith("[") && host.endsWith("]")) {
            val bare = host.substring(1, host.length - 1)
            if (isDisallowedIpv6(bare)) return false
            return true
        }

        val ipv4Match = IPV4_REGEX.matchEntire(host)
        if (ipv4Match != null) {
            val octets = ipv4Match.groupValues.drop(1).mapNotNull { it.toIntOrNull() }
            if (octets.size != 4 || octets.any { it !in 0..255 }) return false
            if (isDisallowedIpv4(octets[0], octets[1])) return false
            return true
        }

        // Standard public domain must contain a dot and valid host characters
        if (!host.contains('.')) return false
        if (host.startsWith('.') || host.endsWith('.')) return false
        return true
    }

    private fun isDisallowedIpv4(a: Int, b: Int): Boolean {
        return when {
            a == 0 -> true // "this" network
            a == 10 -> true // RFC 1918
            a == 100 && b in 64..127 -> true // CGNAT RFC 6598
            a == 127 -> true // loopback
            a == 169 && b == 254 -> true // link-local
            a == 172 && b in 16..31 -> true // RFC 1918
            a == 192 && b == 168 -> true // RFC 1918
            a >= 224 -> true // multicast & reserved
            else -> false
        }
    }

    private fun isDisallowedIpv6(address: String): Boolean {
        val lower = address.lowercase()
        return lower == "::1" ||
            lower == "::" ||
            lower == "0:0:0:0:0:0:0:1" ||
            lower.startsWith("fe8") ||
            lower.startsWith("fe9") ||
            lower.startsWith("fea") ||
            lower.startsWith("feb") ||
            lower.startsWith("fc") ||
            lower.startsWith("fd") ||
            lower.startsWith("::ffff:")
    }

    private fun decodeQuietly(value: String): String {
        return try {
            URLDecoder.decode(value, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    @Suppress("unused")
    private fun encodeQuietly(value: String): String {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name())
    }
}
