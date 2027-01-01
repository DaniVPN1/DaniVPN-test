package dev.cluvex.zedsecure.data.net

import dev.cluvex.zedsecure.platform.httpJson
import dev.cluvex.zedsecure.platform.secureRandomBytes
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Dan.vpn: free Cloudflare WARP as a plain WireGuard profile (Xray / sing-box WireGuard outbound).
 * Registers a new WARP device with Cloudflare's public client API using a locally generated
 * X25519 key and returns a `wireguard://` share link. The private key never leaves the device.
 */
object WarpRegistration {
    private const val API = "https://api.cloudflareclient.com/v0a2158/reg"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class WarpException(message: String) : Exception(message)

    @OptIn(ExperimentalEncodingApi::class)
    suspend fun register(name: String = "Cloudflare WARP", socksPort: Int? = null): String {
        val priv = secureRandomBytes(32)
        priv[0] = (priv[0].toInt() and 248).toByte()
        priv[31] = ((priv[31].toInt() and 127) or 64).toByte()
        val pub = X25519.publicKey(priv)
        val body = buildJsonObject {
            put("key", Base64.encode(pub))
            put("install_id", "")
            put("fcm_token", "")
            put("tos", isoNow())
            put("model", "PC")
            put("type", "Android")
            put("locale", "en_US")
        }.toString()
        val response = httpJson(
            method = "POST",
            url = API,
            headers = mapOf(
                "Content-Type" to "application/json; charset=UTF-8",
                "User-Agent" to "okhttp/3.12.1",
                "CF-Client-Version" to "a-6.10-2158",
            ),
            body = body,
            connectTimeoutMs = 15_000,
            readTimeoutMs = 30_000,
            socksPort = socksPort,
        )
        if (response.code !in 200..299) throw WarpException("WARP registration failed (HTTP ${response.code})")
        val root = runCatching { json.parseToJsonElement(response.body) as JsonObject }.getOrNull()
            ?: throw WarpException("WARP registration returned an unreadable answer")
        val result = (root["result"] as? JsonObject) ?: root
        val config = result["config"] as? JsonObject ?: throw WarpException("WARP answer has no config")
        val peer = (config["peers"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw WarpException("WARP answer has no peer")
        val peerKey = peer.s("public_key").ifBlank { throw WarpException("WARP answer has no peer key") }
        val ep = peer["endpoint"] as? JsonObject
        // The numeric v4 edge works where the engage hostname is blocked by DNS.
        val endpoint = ep?.s("v4")?.substringBeforeLast(':')?.takeIf { it.isNotBlank() }?.let { "$it:2408" }
            ?: ep?.s("host")?.ifBlank { null } ?: "engage.cloudflareclient.com:2408"
        val addrs = (config["interface"] as? JsonObject)?.get("addresses") as? JsonObject
        val v4 = addrs?.s("v4")?.ifBlank { null } ?: "172.16.0.2"
        val v6 = addrs?.s("v6")?.ifBlank { null }
        val reserved = config.s("client_id").takeIf { it.isNotBlank() }?.let { id ->
            runCatching { Base64.decode(id) }.getOrNull()?.takeIf { it.size >= 3 }
                ?.take(3)?.joinToString(",") { (it.toInt() and 0xFF).toString() }
        }
        val (host, port) = endpoint.substringBeforeLast(':') to (endpoint.substringAfterLast(':').toIntOrNull() ?: 2408)
        val address = listOfNotNull("$v4/32", v6?.let { "$it/128" }).joinToString(",")
        return buildString {
            append("wireguard://").append(enc(Base64.encode(priv))).append('@').append(host).append(':').append(port)
            append("?publickey=").append(enc(peerKey))
            append("&address=").append(enc(address))
            append("&mtu=1280")
            if (reserved != null) append("&reserved=").append(enc(reserved))
            append('#').append(enc(name))
        }
    }

    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content.orEmpty()

    private fun enc(s: String): String = buildString {
        s.encodeToByteArray().forEach { b ->
            val c = (b.toInt() and 0xFF)
            val ch = c.toChar()
            if (ch.isLetterOrDigit() && c < 128 || ch == '-' || ch == '.' || ch == '_' || ch == '~') append(ch)
            else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
    }

    private fun isoNow(): String {
        val ms = dev.cluvex.zedsecure.platform.currentTimeMillis()
        val days = ms / 86_400_000L
        val secOfDay = (ms / 1000) % 86_400
        // civil-from-days (Howard Hinnant)
        val z = days + 719_468
        val era = (if (z >= 0) z else z - 146_096) / 146_097
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
        var y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        if (m <= 2) y += 1
        fun p(v: Long) = v.toString().padStart(2, '0')
        return "$y-${p(m)}-${p(d)}T${p(secOfDay / 3600)}:${p(secOfDay / 60 % 60)}:${p(secOfDay % 60)}.000Z"
    }
}

/** Minimal X25519 (RFC 7748) scalar multiplication, ported from TweetNaCl (public domain). */
internal object X25519 {
    private fun gf() = LongArray(16)
    private val A121665 = LongArray(16).also { it[0] = 0xDB41; it[1] = 1 }

    private fun car(o: LongArray) {
        for (i in 0 until 16) {
            o[i] += 65536L
            val c = o[i] shr 16
            if (i < 15) o[i + 1] += c - 1 else o[0] += 38 * (c - 1)
            o[i] -= c shl 16
        }
    }

    private fun sel(p: LongArray, q: LongArray, b: Int) {
        val c = (b - 1).toLong().inv()
        for (i in 0 until 16) {
            val t = c and (p[i] xor q[i])
            p[i] = p[i] xor t
            q[i] = q[i] xor t
        }
    }

    private fun pack(o: ByteArray, n: LongArray) {
        val m = gf()
        val t = n.copyOf()
        car(t); car(t); car(t)
        for (j in 0 until 2) {
            m[0] = t[0] - 0xffed
            for (i in 1 until 15) {
                m[i] = t[i] - 0xffff - ((m[i - 1] shr 16) and 1)
                m[i - 1] = m[i - 1] and 0xffff
            }
            m[15] = t[15] - 0x7fff - ((m[14] shr 16) and 1)
            val b = ((m[15] shr 16) and 1).toInt()
            m[14] = m[14] and 0xffff
            sel(t, m, 1 - b)
        }
        for (i in 0 until 16) {
            o[2 * i] = (t[i] and 0xff).toByte()
            o[2 * i + 1] = (t[i] shr 8).toByte()
        }
    }

    private fun unpack(o: LongArray, n: ByteArray) {
        for (i in 0 until 16) o[i] = (n[2 * i].toLong() and 0xff) + ((n[2 * i + 1].toLong() and 0xff) shl 8)
        o[15] = o[15] and 0x7fff
    }

    private fun add(o: LongArray, a: LongArray, b: LongArray) { for (i in 0 until 16) o[i] = a[i] + b[i] }
    private fun sub(o: LongArray, a: LongArray, b: LongArray) { for (i in 0 until 16) o[i] = a[i] - b[i] }

    private fun mul(o: LongArray, a: LongArray, b: LongArray) {
        val t = LongArray(31)
        for (i in 0 until 16) for (j in 0 until 16) t[i + j] += a[i] * b[j]
        for (i in 0 until 15) t[i] += 38 * t[i + 16]
        for (i in 0 until 16) o[i] = t[i]
        car(o); car(o)
    }

    private fun inv(o: LongArray, i: LongArray) {
        val c = i.copyOf()
        for (a in 253 downTo 0) {
            mul(c, c, c)
            if (a != 2 && a != 4) mul(c, c, i)
        }
        for (k in 0 until 16) o[k] = c[k]
    }

    fun scalarMult(n: ByteArray, p: ByteArray): ByteArray {
        val z = n.copyOf(32)
        z[31] = ((z[31].toInt() and 127) or 64).toByte()
        z[0] = (z[0].toInt() and 248).toByte()
        val x = LongArray(80)
        unpack(x, p)
        val a = gf(); val b = gf(); val c = gf(); val d = gf(); val e = gf(); val f = gf()
        for (i in 0 until 16) { b[i] = x[i]; d[i] = 0; a[i] = 0; c[i] = 0 }
        a[0] = 1; d[0] = 1
        val xx = LongArray(16).also { for (i in 0 until 16) it[i] = x[i] }
        for (i in 254 downTo 0) {
            val r = ((z[i ushr 3].toInt() and 0xff) ushr (i and 7)) and 1
            sel(a, b, r); sel(c, d, r)
            add(e, a, c); sub(a, a, c); add(c, b, d); sub(b, b, d)
            mul(d, e, e); mul(f, a, a); mul(a, c, a); mul(c, b, e)
            add(e, a, c); sub(a, a, c); mul(b, a, a); sub(c, d, f)
            mul(a, c, A121665); add(a, a, d); mul(c, c, a); mul(a, d, f)
            mul(d, b, xx); mul(b, e, e)
            sel(a, b, r); sel(c, d, r)
        }
        val inv = gf()
        inv(inv, c)
        mul(a, a, inv)
        val out = ByteArray(32)
        pack(out, a)
        return out
    }

    fun publicKey(priv: ByteArray): ByteArray = scalarMult(priv, ByteArray(32).also { it[0] = 9 })
}
