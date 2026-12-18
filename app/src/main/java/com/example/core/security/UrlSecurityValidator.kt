package com.example.core.security

import java.net.InetAddress
import java.net.URI
import java.util.Locale

sealed class UrlSafetyResult {
    data class Safe(val uri: URI, val normalizedUrl: String) : UrlSafetyResult()
    data class Unsafe(val code: String, val reason: String) : UrlSafetyResult()
}

/**
 * Validates untrusted user/shared/redirect URLs against scheme injection,
 * embedded credentials, loopback, link-local, metadata endpoints, and private RFC1918 ranges.
 */
object UrlSecurityValidator {

    private val ALLOWED_SCHEMES = setOf("http", "https")
    private val BLOCKED_EXACT_HOSTS = setOf(
        "localhost",
        "localhost.localdomain",
        "0.0.0.0",
        "metadata.google.internal",
        "metadata",
        "169.254.169.254",
        "::1",
        "0:0:0:0:0:0:0:1"
    )

    fun validateSyntaxAndHost(rawUrl: String?, allowHttp: Boolean = true): UrlSafetyResult {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return UrlSafetyResult.Unsafe("URL_EMPTY", "URL cannot be empty.")
        }
        if (trimmed.length > 4096) {
            return UrlSafetyResult.Unsafe("URL_TOO_LONG", "URL exceeds the maximum safe length (4096 characters).")
        }
        if (trimmed.any { it.code < 0x20 || it.code == 0x7F }) {
            return UrlSafetyResult.Unsafe("URL_CONTROL_CHARS", "URL contains invalid control characters.")
        }

        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return UrlSafetyResult.Unsafe("URL_MALFORMED", "The URL format could not be parsed.")

        val scheme = uri.scheme?.lowercase(Locale.US)
            ?: return UrlSafetyResult.Unsafe("URL_MISSING_SCHEME", "URL must start with https:// or http://.")

        if (scheme !in ALLOWED_SCHEMES) {
            return UrlSafetyResult.Unsafe("URL_DISALLOWED_SCHEME", "Only HTTP and HTTPS links are supported.")
        }
        if (!allowHttp && scheme == "http") {
            return UrlSafetyResult.Unsafe("URL_INSECURE_SCHEME", "Only HTTPS links are allowed for this operation.")
        }

        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return UrlSafetyResult.Unsafe("URL_EMBEDDED_CREDENTIALS", "Links containing embedded usernames or passwords are rejected.")
        }

        val host = uri.host?.lowercase(Locale.US)?.trim('[', ']')?.trimEnd('.')
            ?: return UrlSafetyResult.Unsafe("URL_MISSING_HOST", "URL does not contain a valid domain name.")

        if (host.isEmpty() || !host.contains('.') && !isIpLiteral(host)) {
            return UrlSafetyResult.Unsafe("URL_INVALID_HOST", "URL domain is incomplete or invalid.")
        }

        if (isBlockedHost(host)) {
            return UrlSafetyResult.Unsafe("URL_BLOCKED_HOST", "Local, private, and loopback network addresses are blocked for security.")
        }

        val port = uri.port
        if (port != -1 && port !in 1..65535) {
            return UrlSafetyResult.Unsafe("URL_INVALID_PORT", "URL specifies an invalid port number.")
        }

        return UrlSafetyResult.Safe(uri, uri.normalize().toString())
    }

    /**
     * Validates a hostname by literal check AND optional DNS resolution (call on IO dispatcher only).
     */
    fun validateWithDns(rawUrl: String?, allowHttp: Boolean = true): UrlSafetyResult {
        val base = validateSyntaxAndHost(rawUrl, allowHttp)
        if (base is UrlSafetyResult.Unsafe) return base
        val safe = base as UrlSafetyResult.Safe
        val host = safe.uri.host?.lowercase(Locale.US)?.trim('[', ']') ?: return UrlSafetyResult.Unsafe(
            "URL_MISSING_HOST", "URL does not contain a valid host."
        )

        val addresses = runCatching { InetAddress.getAllByName(host) }.getOrNull()
        if (addresses != null) {
            for (addr in addresses) {
                if (isDisallowedAddress(addr)) {
                    return UrlSafetyResult.Unsafe(
                        "URL_PRIVATE_IP",
                        "This link resolves to a restricted local or private network address."
                    )
                }
            }
        }
        return safe
    }

    fun isBlockedHost(rawHost: String): Boolean {
        val host = rawHost.lowercase(Locale.US).trim('[', ']').trimEnd('.')
        if (host in BLOCKED_EXACT_HOSTS) return true
        if (host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) return true
        if (isIpLiteral(host)) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull()
            if (addr != null && isDisallowedAddress(addr)) return true
            if (isPrivateIpv4String(host)) return true
        }
        return false
    }

    private fun isIpLiteral(host: String): Boolean {
        return host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) || host.contains(':')
    }

    private fun isDisallowedAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8, 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16
            if (b0 == 0 || b0 == 10 || b0 == 127) return true
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 == 169 && b1 == 254) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
            if (b0 >= 224) return true
        } else if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            // Unique local fc00::/7
            if ((b0 and 0xFE) == 0xFC) return true
        }
        return false
    }

    private fun isPrivateIpv4String(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        val (a, b) = nums[0] to nums[1]
        return a == 0 || a == 10 || a == 127 ||
            (a == 100 && b in 64..127) ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            a >= 224
    }
}
