package com.alitamim.alivpn

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Reads public share links from Telegram public channel previews.
 * This discovers and ranks candidates only; it does not create a VPN tunnel.
 */
data class CandidateProfile(
    val id: String,
    val protocol: String,
    val server: String,
    val port: Int,
    val rawUri: String,
    val latencyMs: Long? = null
)

class TelegramConfigSource(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("discovered_profiles", Context.MODE_PRIVATE)

    fun refresh(): List<CandidateProfile> {
        val candidates = mutableListOf<CandidateProfile>()
        var successfulSources = 0

        CHANNEL_URLS.forEach { channelUrl ->
            val html = runCatching { downloadChannel(channelUrl) }.getOrNull() ?: return@forEach
            successfulSources++

            // Telegram may store share links only in anchor href attributes.
            // Scan raw HTML, href values, and visible message text before stripping tags.
            val decodedHtml = decodeHtmlEntities(html)
            val visibleText = decodedHtml.replace("<[^>]+>".toRegex(), " ")
            val hrefValues = HREF_REGEX.findAll(decodedHtml).map { it.groupValues[1] }.toList()
            val searchableContent = buildString {
                append(decodedHtml)
                append('\n')
                append(visibleText)
                hrefValues.forEach { append('\n').append(it) }
            }.replace(ZERO_WIDTH_REGEX, "")

            // Limit parsing work per public feed; Telegram content is untrusted input.
            LINK_REGEX.findAll(searchableContent)
                .map { it.value.trim().trimEnd('.', ',', ';', ')', ']', '}') }
                .distinct()
                .take(MAX_CANDIDATES_PER_SOURCE)
                .mapNotNull(::parseCandidate)
                .forEach(candidates::add)
        }

        // A public VLESS-only subscription is a fallback if Telegram previews are empty.
        // The feed is untrusted: every entry is parsed and later ranked, never assumed alive.
        SUBSCRIPTION_URLS.forEach { subscriptionUrl ->
            val payload = runCatching { downloadSubscription(subscriptionUrl) }.getOrNull()
                ?: return@forEach
            successfulSources++
            val decodedPayload = decodeSubscription(payload).replace(ZERO_WIDTH_REGEX, "")
            LINK_REGEX.findAll(decodedPayload)
                .map { it.value.trim().trimEnd('.', ',', ';', ')', ']', '}') }
                .distinct()
                .take(MAX_CANDIDATES_PER_SOURCE * 3)
                .mapNotNull(::parseCandidate)
                .forEach(candidates::add)
        }

        if (successfulSources == 0) error("هیچ‌کدام از کانال‌های تلگرام قابل دریافت نبودند")
        if (candidates.isEmpty()) {
            error("کانال‌ها باز شدند، اما لینک سازگار VLESS / VMess / Trojan / Shadowsocks پیدا نشد")
        }
        // Keep probing bounded even if a feed publishes thousands of share links.
        val unique = candidates.distinctBy { it.id }.take(MAX_CANDIDATES_TOTAL)
        unique.forEach { saveEncrypted(it.id, it.rawUri) }
        return probeAndRank(unique)
    }

    private fun downloadSubscription(subscriptionUrl: String): String {
        val connection = (URL(subscriptionUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "AliVPN/0.4")
            setRequestProperty("Accept", "text/plain")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                error("Subscription returned HTTP " + connection.responseCode)
            }
            connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_SUBSCRIPTION_BYTES) { "Subscription is too large" }
                    output.write(buffer, 0, count)
                }
                String(output.toByteArray(), StandardCharsets.UTF_8).trim()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun decodeSubscription(payload: String): String {
        if (payload.contains("://")) return payload
        val compact = payload.filterNot { it.isWhitespace() }
        if (compact.length < 16 || compact.length > MAX_SUBSCRIPTION_BYTES) return payload
        val padded = compact + "=".repeat((4 - compact.length % 4) % 4)
        val decoded = runCatching {
            String(Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP), StandardCharsets.UTF_8)
        }.recoverCatching {
            String(Base64.decode(padded, Base64.DEFAULT), StandardCharsets.UTF_8)
        }.getOrNull()
        return decoded?.takeIf { it.contains("://") } ?: payload
    }

    private fun decodeHtmlEntities(value: String): String =
        value
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&#38;", "&")
            .replace("&quot;", "\\\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&#x([0-9a-fA-F]+);".toRegex()) { match ->
                match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: " "
            }
            .replace("&#([0-9]+);".toRegex()) { match ->
                match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: " "
            }

    private fun downloadChannel(channelUrl: String): String {
        val connection = (URL(channelUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) AliVPN/0.4")
            setRequestProperty("Accept", "text/html")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                error("Telegram returned HTTP " + connection.responseCode)
            }
            connection.inputStream.use { input ->
                // Public channel previews can grow without bound. Keep refresh memory use predictable.
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_CHANNEL_BYTES) { "Telegram channel preview is too large" }
                    output.write(buffer, 0, count)
                }
                String(output.toByteArray(), StandardCharsets.UTF_8)
            }
        } finally {
            connection.disconnect()
        }
    }

    fun storedProfileIds(): Set<String> = prefs.all.keys

    fun readStoredProfile(id: String): String? = runCatching {
        val packed = Base64.decode(prefs.getString(id, null) ?: return null, Base64.NO_WRAP)
        require(packed.size > 12)
        val iv = packed.copyOfRange(0, 12)
        val ciphertext = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), javax.crypto.spec.GCMParameterSpec(128, iv))
        String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }.getOrNull()

    private fun saveEncrypted(id: String, rawUri: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(rawUri.toByteArray(StandardCharsets.UTF_8))
        prefs.edit().putString(id, Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    /**
     * Measures only whether a TCP socket can reach the advertised host:port.
     * This is a rough endpoint-reachability ranking, NOT a VPN handshake,
     * protocol validation, TLS verification, or proof that a tunnel will work.
     */
    private fun probeAndRank(profiles: List<CandidateProfile>): List<CandidateProfile> {
        if (profiles.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(8)
        return try {
            val tasks = profiles.map { profile ->
                Callable {
                    val started = System.nanoTime()
                    val reachable = runCatching {
                        // Telegram channel content is untrusted. Resolve once, reject
                        // private/local destinations, and connect to that exact public IP
                        // so the TCP probe cannot scan the device's LAN.
                        val addresses = InetAddress.getAllByName(profile.server)
                        val publicAddress = addresses.firstOrNull { isPublicInternetAddress(it) }
                            ?: error("Server resolves only to non-public addresses")
                        Socket().use {
                            it.connect(InetSocketAddress(publicAddress, profile.port), 2500)
                        }
                    }.isSuccess
                    profile.copy(
                        latencyMs = if (reachable) (System.nanoTime() - started) / 1_000_000 else null
                    )
                }
            }
            pool.invokeAll(tasks).map { it.get() }
                .sortedWith(compareBy<CandidateProfile> { it.latencyMs == null }
                    .thenBy { it.latencyMs ?: Long.MAX_VALUE })
        } finally {
            pool.shutdownNow()
        }
    }

    private fun isPublicInternetAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) return false

        val bytes = address.address.map { it.toInt() and 0xff }
        if (address is Inet4Address) {
            // Carrier-grade NAT (100.64.0.0/10) is not globally routable.
            if (bytes[0] == 100 && bytes[1] in 64..127) return false
            return true
        }
        if (address is Inet6Address) {
            // IPv6 unique-local (fc00::/7) and deprecated site-local (fec0::/10).
            if ((bytes[0] and 0xfe) == 0xfc) return false
            if (bytes[0] == 0xfe && (bytes[1] and 0xc0) == 0xc0) return false
        }
        return true
    }
    private fun parseCandidate(raw: String): CandidateProfile? {
        val protocol = raw.substringBefore("://").lowercase()
        if (protocol !in setOf("vless", "vmess", "ss", "trojan")) return null
        if (raw.length !in 20..8192 || raw.contains("allowInsecure=1", ignoreCase = true)) return null

        val endpoint = runCatching {
            when (protocol) {
                "vmess" -> {
                    val payload = raw.substringAfter("://").substringBefore('#')
                    val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
                    val bytes = runCatching {
                        Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP)
                    }.getOrElse { Base64.decode(padded, Base64.DEFAULT) }
                    val json = JSONObject(String(bytes, StandardCharsets.UTF_8))
                    json.optString("add") to json.optString("port").toInt()
                }
                "ss" -> {
                    val payload = raw.substringAfter("://").substringBefore('#').substringBefore('?')
                    val authority = if (payload.contains('@')) payload else {
                        val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
                        String(Base64.decode(padded, Base64.DEFAULT), StandardCharsets.UTF_8)
                    }
                    val hostPort = authority.substringAfterLast('@')
                    val parsed = URI("ss://" + hostPort)
                    parsed.host to parsed.port
                }
                "vless", "trojan" -> {
                    val parsed = URI(raw.substringBefore('#'))
                    parsed.host to parsed.port
                }
                else -> null
            }
        }.getOrNull() ?: return null

        val server = endpoint.first?.trim().orEmpty()
        val port = endpoint.second
        if (server.isBlank() || server.any { it.isWhitespace() } || port !in 1..65535) return null
        val id = java.security.MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(StandardCharsets.UTF_8))
            .take(12).joinToString("") { "%02x".format(it) }
        return CandidateProfile(id, protocol, server, port, raw)
    }

    companion object {
        private val HREF_LINK_REGEX = Regex(
            """(?i)href\s*=\s*["']((?:vless|vmess|ss|trojan)://[^"']{8,8192})["']"""
        )
        private val SUBSCRIPTION_URLS = listOf(
            "https://raw.githubusercontent.com/imnocrew/vpn-configs/master/top100-vless.txt"
        )
        private const val MAX_SUBSCRIPTION_BYTES = 1024 * 1024
        private val CHANNEL_URLS = listOf(
            "https://t.me/s/ProxyMtAlpha",
            "https://t.me/s/prrofile_purple",
            "https://t.me/s/EMS_VPN",
            "https://t.me/s/ConfigYab_FREE"
        )
        private const val KEY_ALIAS = "alivpn_profiles_aes"
        private const val MAX_CHANNEL_BYTES = 2 * 1024 * 1024
        private const val MAX_CANDIDATES_PER_SOURCE = 40
        private const val MAX_CANDIDATES_TOTAL = 100
        private val HREF_REGEX = Regex("(?is)\\bhref\\s*=\\s*[\\\"']([^\\\"']+)[\\\"']")
        private val ZERO_WIDTH_REGEX = Regex("[\\u200B-\\u200F\\uFEFF]")
        private val LINK_REGEX =
            Regex("(?i)(?:vless|vmess|ss|trojan)://[^\\s<>\"']{8,8192}")
    }
}
