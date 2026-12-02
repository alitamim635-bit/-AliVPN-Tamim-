package com.alitamim.alivpn

import android.content.Context
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Reads public share links from Telegram's public channel preview.
 *
 * This only discovers and stores candidate profiles. It does NOT start a VPN tunnel,
 * prove that a remote server is trustworthy, or guarantee that a profile works.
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
        val allCandidates = mutableListOf<CandidateProfile>()
        var successfulSources = 0

        CHANNEL_URLS.forEach { channelUrl ->
            val html = runCatching { downloadChannel(channelUrl) }.getOrNull() ?: return@forEach
            successfulSources++
            val text = html
                .replace("&amp;", "&")
                .replace("&#38;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("<[^>]+>".toRegex(), " ")
                .replace("&#x([0-9a-fA-F]+);".toRegex()) { match ->
                    match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: " "
                }
                .replace("&#([0-9]+);".toRegex()) { match ->
                    match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: " "
                }

            LINK_REGEX.findAll(text)
                .map { it.value.trimEnd('.', ',', ';', ')', ']', '}') }
                .mapNotNull(::parseCandidate)
                .forEach(allCandidates::add)
        }

        if (successfulSources == 0) {
            throw IllegalStateException("No Telegram source could be reached")
        }

        val found = allCandidates.distinctBy { it.id }
        // Keep candidates encrypted locally; rank those whose TCP endpoint responds.
        found.forEach { profile -> saveEncrypted(profile.id, profile.rawUri) }
        return probeAndRank(found)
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
                throw IllegalStateException("Telegram returned HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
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
        val packed = cipher.iv + encrypted
        prefs.edit().putString(id, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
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

    private fun probeAndRank(profiles: List<CandidateProfile>): List<CandidateProfile> {
        if (profiles.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(8)
        return try {
            val tasks = profiles.map { profile ->
                Callable {
                    val started = System.nanoTime()
                    val reachable = runCatching {
                        Socket().use { socket -> socket.connect(InetSocketAddress(profile.server, profile.port), 2500) }
                    }.isSuccess
                    profile.copy(latencyMs = if (reachable) (System.nanoTime() - started) / 1_000_000 else null)
                }
            }
            pool.invokeAll(tasks).map { it.get() }
                .sortedWith(compareBy<CandidateProfile> { it.latencyMs == null }.thenBy { it.latencyMs ?: Long.MAX_VALUE })
        } finally { pool.shutdownNow() }
    }

    private fun parseCandidate(raw: String): CandidateProfile? {
        val protocol = raw.substringBefore(\"://\").lowercase()
        if (protocol !in setOf(\"vless\", \"vmess\", \"ss\", \"trojan\")) return null
        if (raw.length !in 20..8192 || raw.contains(\"allowInsecure=1\", ignoreCase = true)) return null
        val endpoint = runCatching {
            when (protocol) {
                \"vmess\" -> {
                    val payload = raw.substringAfter(\"://\").substringBefore('#')
                    val bytes = runCatching { Base64.decode(payload + \"=\".repeat((4 - payload.length % 4) % 4), Base64.URL_SAFE or Base64.NO_WRAP) }
                        .getOrElse { Base64.decode(payload, Base64.DEFAULT) }
                    val json = JSONObject(String(bytes, StandardCharsets.UTF_8))
                    json.optString(\"add\") to json.optString(\"port\").toInt()
                }
                \"ss\" -> {
                    val payload = raw.substringAfter(\"://\").substringBefore('#')
                    val authority = if (payload.contains('@')) payload.substringBefore('?') else {
                        val encoded = payload.substringBefore('?')
                        val bytes = Base64.decode(encoded + \"=\".repeat((4 - encoded.length % 4) % 4), Base64.DEFAULT)
                        String(bytes, StandardCharsets.UTF_8)
                    }
                    val parsed = URI(\"ss://\" + authority.substringAfterLast('@'))
                    parsed.host to parsed.port
                }
                \"vless\", \"trojan\" -> {
                    val parsed = URI(raw.substringBefore('#'))
                    parsed.host to parsed.port
                }
                else -> null
            }
        }.getOrNull() ?: return null
        val server = endpoint.first?.trim().orEmpty()
        val port = endpoint.second
        if (server.isBlank() || server.any { it.isWhitespace() } || port !in 1..65535) return null
        val id = java.security.MessageDigest.getInstance(\"SHA-256\")
            .digest(raw.toByteArray(StandardCharsets.UTF_8)).take(12).joinToString(\"\") { \"%02x\".format(it) }
        return CandidateProfile(id, protocol, server, port, raw)
    }
    companion object {
        private val CHANNEL_URLS = listOf(
            "https://t.me/s/ProxyMtAlpha",
            "https://t.me/s/ConfigYab_FREE",
            "https://t.me/s/prrofile_purple"
        )
        private const val KEY_ALIAS = "alivpn_profiles_aes"
        private val LINK_REGEX =
            Regex("(?i)(?:vless|vmess|ss|trojan)://[^\\s<>\"']{8,8192}")
    }
}
