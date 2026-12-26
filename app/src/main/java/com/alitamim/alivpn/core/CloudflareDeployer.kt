package com.alitamim.alivpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Creates a VLESS-over-WebSocket Worker in the user's own Cloudflare account and returns its link.
 * The email and Global API Key are sent only to api.cloudflare.com and are never stored.
 */
object CloudflareDeployer {
    private const val API = "https://api.cloudflare.com/client/v4"
    private const val SCRIPT = "tamimi-vpn-app"

    suspend fun deploy(email: String, apiKey: String): String = withContext(Dispatchers.IO) {
        fun call(method: String, path: String, type: String? = null, body: ByteArray? = null): JSONObject {
            val c = URL(API + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("X-Auth-Email", email)
                c.setRequestProperty("X-Auth-Key", apiKey)
                if (body != null) {
                    c.setRequestProperty("Content-Type", type)
                    c.doOutput = true
                    c.outputStream.use { it.write(body) }
                }
                val code = c.responseCode
                val text = (if (code < 400) c.inputStream else c.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                if (json == null || !json.optBoolean("success")) {
                    val msg = json?.optJSONArray("errors")?.optJSONObject(0)?.optString("message")
                    error("Cloudflare (" + code + "): " + (msg ?: "unknown error"))
                }
                return json
            } finally {
                c.disconnect()
            }
        }

        val account = call("GET", "/accounts").getJSONArray("result").getJSONObject(0).getString("id")
        val base = "/accounts/" + account + "/workers"
        val subdomain = runCatching {
            call("GET", base + "/subdomain").getJSONObject("result").getString("subdomain")
        }.getOrElse { error("اول در داشبورد کلادفلر بخش Workers را یک بار باز کنید تا زیردامنه ساخته شود. " + it.message) }

        val uuid = UUID.randomUUID().toString()
        val boundary = "----tamimi" + System.currentTimeMillis()
        val metadata = "{\"main_module\":\"worker.js\",\"compatibility_date\":\"2025-01-01\"}"
        val body = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Disposition: form-data; name=\"metadata\"\r\n")
            append("Content-Type: application/json\r\n\r\n")
            append(metadata).append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Disposition: form-data; name=\"worker.js\"; filename=\"worker.js\"\r\n")
            append("Content-Type: application/javascript+module\r\n\r\n")
            append(WORKER.replace("__UUID__", uuid.replace("-", ""))).append("\r\n")
            append("--").append(boundary).append("--\r\n")
        }.toByteArray()

        call("PUT", base + "/scripts/" + SCRIPT, "multipart/form-data; boundary=" + boundary, body)
        call("POST", base + "/scripts/" + SCRIPT + "/subdomain", "application/json", "{\"enabled\":true}".toByteArray())

        val host = SCRIPT + "." + subdomain + ".workers.dev"
        "vless://" + uuid + "@" + host + ":443?encryption=none&security=tls&type=ws&host=" + host +
            "&sni=" + host + "&path=%2F#Cloudflare"
    }

    private val WORKER = """
import { connect } from 'cloudflare:sockets';
const ID = '__UUID__';

export default {
  async fetch(request) {
    if (request.headers.get('Upgrade') !== 'websocket') return new Response('OK');
    const pair = new WebSocketPair();
    const client = pair[0];
    const ws = pair[1];
    ws.accept();
    let writer = null;
    let started = false;
    let udp = false;
    let header = null;
    let chain = Promise.resolve();

    function send(data) {
      if (header) {
        const out = new Uint8Array(header.length + data.length);
        out.set(header);
        out.set(data, header.length);
        header = null;
        ws.send(out);
      } else {
        ws.send(data);
      }
    }

    async function dns(data) {
      let i = 0;
      while (i + 2 <= data.length) {
        const n = (data[i] << 8) | data[i + 1];
        const query = data.slice(i + 2, i + 2 + n);
        i += 2 + n;
        const res = await fetch('https://cloudflare-dns.com/dns-query', {
          method: 'POST',
          headers: { 'content-type': 'application/dns-message' },
          body: query
        });
        const answer = new Uint8Array(await res.arrayBuffer());
        const out = new Uint8Array(answer.length + 2);
        out[0] = answer.length >> 8;
        out[1] = answer.length & 255;
        out.set(answer, 2);
        send(out);
      }
    }

    async function handle(data) {
      if (started) {
        if (udp) await dns(data);
        else await writer.write(data);
        return;
      }
      const id = Array.from(data.slice(1, 17), b => b.toString(16).padStart(2, '0')).join('');
      if (id !== ID) throw new Error('denied');
      let p = 18 + data[17];
      const command = data[p++];
      const port = (data[p] << 8) | data[p + 1];
      p += 2;
      const type = data[p++];
      let address = '';
      if (type === 1) {
        address = data.slice(p, p + 4).join('.');
        p += 4;
      } else if (type === 2) {
        const n = data[p++];
        address = new TextDecoder().decode(data.slice(p, p + n));
        p += n;
      } else {
        const parts = [];
        for (let i = 0; i < 16; i += 2) parts.push(((data[p + i] << 8) | data[p + i + 1]).toString(16));
        address = '[' + parts.join(':') + ']';
        p += 16;
      }
      header = new Uint8Array([data[0], 0]);
      started = true;
      const rest = data.slice(p);
      if (command === 2) {
        if (port !== 53) throw new Error('udp');
        udp = true;
        await dns(rest);
        return;
      }
      const socket = connect({ hostname: address, port: port });
      writer = socket.writable.getWriter();
      if (rest.length) await writer.write(rest);
      socket.readable
        .pipeTo(new WritableStream({ write(chunk) { send(new Uint8Array(chunk)); } }))
        .then(() => ws.close())
        .catch(() => ws.close());
    }

    ws.addEventListener('message', event => {
      chain = chain.then(() => handle(new Uint8Array(event.data))).catch(() => ws.close());
    });
    ws.addEventListener('close', () => {
      if (writer) writer.close().catch(() => {});
    });
    return new Response(null, { status: 101, webSocket: client });
  }
};
"""
}
