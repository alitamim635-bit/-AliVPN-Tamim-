package com.alitamim.alivpn.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Proxy

/**
 * Handles the "add config" dialog. Accepts, one per line or space separated:
 * vless / trojan / ss links, subscription URLs (https://...), Telegram channels (t.me/name or @name)
 * and a whole Xray JSON config (its proxy outbound is used as is, so WireGuard / WARP outbounds work too).
 */
object ManualImport {
    data class Result(val message: String, val ok: Boolean, val servers: List<VlessServer>)

    private val SPLIT = Regex("[\\s,]+")
    private val CHANNEL = Regex(
        "^(?:https?://)?(?:t\\.me|telegram\\.me)/(?:s/)?([A-Za-z0-9_]{4,})(?:[/?].*)?$",
        RegexOption.IGNORE_CASE
    )
    private val HANDLE = Regex("^@([A-Za-z0-9_]{4,})$")

    suspend fun process(ctx: Context, input: String, proxy: Proxy?): Result = withContext(Dispatchers.IO) {
        val text = input.trim()
        if (text.isEmpty()) return@withContext Result("چیزی وارد نشد", false, emptyList())

        if (text.startsWith("{")) {
            val s = try { VlessParser.parse(text) } catch (e: Exception) { null }
                ?: return@withContext Result("این JSON قابل استفاده نیست (outbound پیدا نشد)", false, emptyList())
            ConfigStore.add(ctx, ConfigStore.MANUAL, s.raw)
            return@withContext Result("کانفیگ JSON اضافه شد: ${s.label}", true, listOf(s))
        }

        val servers = ArrayList<VlessServer>()
        var links = 0
        var channels = 0
        var subs = 0
        var bad = 0
        for (tok in text.split(SPLIT).filter { it.isNotBlank() }) {
            val chan = CHANNEL.find(tok)?.groupValues?.get(1) ?: HANDLE.find(tok)?.groupValues?.get(1)
            when {
                tok.startsWith("vless://") || tok.startsWith("trojan://") || tok.startsWith("ss://") -> {
                    val s = VlessParser.parse(tok)
                    if (s == null) {
                        bad++
                    } else {
                        ConfigStore.add(ctx, ConfigStore.MANUAL, tok)
                        servers.add(s)
                        links++
                    }
                }
                chan != null -> {
                    ConfigStore.add(ctx, ConfigStore.CHANNELS, chan)
                    channels++
                }
                tok.startsWith("http://") || tok.startsWith("https://") -> {
                    val body = try { ConfigRepository.download(tok, proxy) } catch (e: Exception) { null }
                    if (body == null) {
                        bad++
                    } else {
                        val parsed = ConfigRepository.decode(body).lines().mapNotNull { VlessParser.parse(it) }
                        ConfigStore.add(ctx, ConfigStore.SUBS, tok)
                        servers.addAll(parsed.take(50))
                        subs++
                    }
                }
                else -> bad++
            }
        }

        val parts = ArrayList<String>()
        if (links > 0) parts.add("$links کانفیگ")
        if (subs > 0) parts.add("$subs اشتراک")
        if (channels > 0) parts.add("$channels کانال")
        val ok = parts.isNotEmpty()
        val msg = if (ok) {
            "اضافه شد: " + parts.joinToString(" • ") + if (bad > 0) " (" + bad + " مورد نامعتبر)" else ""
        } else {
            "هیچ مورد معتبری پیدا نشد"
        }
        Result(msg, ok, servers)
    }
}
