package dev.cluvex.zedsecure.domain.config

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Dan.vpn: DNS tunnel share links.
 *
 *  - `dnst://<domain>/<transport>/<backend>?pubkey=…&record-type=…&dnstt-compat=…&clientid-size=…
 *    &idle-timeout=…&keepalive=…&user=…&password=…#name` (the dnstm / Throne format), or
 *    `dnst://<base64url JSON {tag, transport:{type,domain,pubkey,…}, backend:{type,user,password}, resolvers}>`.
 *  - `slipnet://<base64 of SlipNet's '|' separated export, versions 16+>`.
 *
 * Transports that run on the bundled core: `dnstt` and `vaydns` (net2share/vaydns, also in its
 * dnstt-compatible mode) and SlipNet's NoizDNS (`sayedns`, run as plain DNSTT). Slipstream (QUIC
 * over DNS) has no client in the bundled cores, so those links are refused with a clear message.
 * The tunnel server must expose a SOCKS5 backend (`socks`); `ssh` / `shadowsocks` backends that
 * end directly on sshd / ss-server are not carried by this engine.
 */
object DnsTunnelLinks {
    private fun UnsupportedDnsLink(message: String) = ConfigParseException(message)

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun handles(link: String): Boolean {
        val t = link.trim()
        return t.startsWith("dnst://", ignoreCase = true) || t.startsWith("slipnet://", ignoreCase = true)
    }

    /** (name, settings) of a dnst:// or slipnet:// link; throws [ConfigParseException] otherwise. */
    fun parse(link: String): Pair<String, DnsTunnelProfile> {
        val t = link.trim()
        return when {
            t.startsWith("dnst://", ignoreCase = true) -> parseDnst(t)
            t.startsWith("slipnet://", ignoreCase = true) -> parseSlipnet(t)
            else -> throw ConfigParseException("not a DNS tunnel link")
        }
    }

    // ---------------------------------------------------------------- dnst://

    private fun parseDnst(link: String): Pair<String, DnsTunnelProfile> {
        var rest = link.substring(7).trim()
        var fragment = ""
        rest.indexOf('#').takeIf { it >= 0 }?.let {
            fragment = pct(rest.substring(it + 1)).trim()
            rest = rest.substring(0, it)
        }
        var query = ""
        rest.indexOf('?').takeIf { it >= 0 }?.let {
            query = rest.substring(it + 1)
            rest = rest.substring(0, it)
        }
        var name = fragment
        val domain: String
        val transport: String
        val backend: String
        val params = HashMap<String, String>()
        var resolvers: List<String> = emptyList()
        if ('/' in rest) {
            val parts = rest.split('/')
            domain = pct(parts.getOrElse(0) { "" }).trim()
            transport = pct(parts.getOrElse(1) { "" }).trim().lowercase()
            backend = pct(parts.getOrElse(2) { "" }).trim().lowercase()
            query.split('&').filter { it.isNotEmpty() }.forEach { pair ->
                val eq = pair.indexOf('=')
                val k = form(if (eq < 0) pair else pair.substring(0, eq)).trim().lowercase()
                params[k] = if (eq < 0) "" else form(pair.substring(eq + 1))
            }
        } else {
            val bytes = b64(rest) ?: throw ConfigParseException("dnst:// link is damaged (payload is not base64)")
            val root = runCatching { json.parseToJsonElement(bytes.decodeToString()).jsonObject }.getOrNull()
                ?: throw ConfigParseException("dnst:// link is damaged (payload is not JSON)")
            val tr = root["transport"] as? JsonObject ?: JsonObject(emptyMap())
            val be = root["backend"] as? JsonObject ?: JsonObject(emptyMap())
            name = (root["tag"] as? JsonPrimitive)?.content?.trim()?.ifBlank { null } ?: fragment
            domain = tr.str("domain").trim()
            transport = tr.str("type").trim().lowercase()
            backend = be.str("type").trim().lowercase()
            for ((k, layer) in listOf(
                "pubkey" to tr, "record_type" to tr, "dnstt_compat" to tr, "clientid_size" to tr,
                "idle_timeout" to tr, "keepalive" to tr, "user" to be, "password" to be,
            )) {
                layer[k]?.let { v -> (v as? JsonPrimitive)?.content?.let { params[k.replace('_', '-')] = it } }
            }
            resolvers = runCatching {
                (root["resolvers"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }
            }.getOrNull().orEmpty()
        }
        if (transport.isEmpty()) throw ConfigParseException("dnst:// link does not name the tunnel type")
        val engine = engineOf(transport)
        if (domain.isBlank()) throw ConfigParseException("dnst:// link has no tunnel domain")
        val pubkey = params["pubkey"].orEmpty().trim().lowercase()
        if (pubkey.isBlank()) throw ConfigParseException("dnst:// link has no server public key")
        checkBackend(backend)
        val vay = engine == DnsTunnelProfile.ENGINE_VAYDNS
        val compat = vay && params["dnstt-compat"]?.trim()?.lowercase().let { it == "true" || it == "1" }
        val profile = DnsTunnelProfile(
            engine = engine,
            domain = domain.lowercase(),
            publicKey = pubkey,
            dnsttCompat = compat,
            recordType = params["record-type"]?.trim()?.lowercase()?.takeIf { vay && !compat && it in DnsTunnelProfile.RECORD_TYPES } ?: "txt",
            clientIdSize = params["clientid-size"]?.trim()?.toIntOrNull()?.takeIf { vay && !compat && it in 0..253 } ?: 0,
            idleTimeout = if (vay) seconds(params["idle-timeout"]) else 0,
            keepalive = if (vay) seconds(params["keepalive"]) else 0,
            socksUser = if (backend == "socks") params["user"].orEmpty() else "",
            socksPass = if (backend == "socks") params["password"].orEmpty() else "",
            maxQnameLen = if (compat) 253 else 101,
        ).withResolvers(resolvers)
        return name.ifBlank { defaultName(engine, domain) } to profile
    }

    // ---------------------------------------------------------------- slipnet://

    private fun parseSlipnet(link: String): Pair<String, DnsTunnelProfile> {
        if (link.startsWith("slipnet-", ignoreCase = true)) {
            throw UnsupportedDnsLink("Encrypted SlipNet links cannot be read: export the profile from SlipNet without encryption")
        }
        var payload = link.substring(10)
        payload.indexOf('#').takeIf { it >= 0 }?.let { payload = payload.substring(0, it) }
        val bytes = b64(payload.trim()) ?: throw ConfigParseException("slipnet:// link is damaged (payload is not base64)")
        val fields = bytes.decodeToString().split('|')
        fun f(i: Int) = fields.getOrElse(i) { "" }.trim()
        val version = f(0).toIntOrNull() ?: throw ConfigParseException("unsupported SlipNet link version")
        if (version < 16) throw UnsupportedDnsLink("This SlipNet link version ($version) is too old")
        if (fields.size < 36) throw ConfigParseException("slipnet:// link is damaged (too short)")
        if (f(31) == "1") throw UnsupportedDnsLink("Locked SlipNet profiles cannot be imported")
        var type = f(1).lowercase()
        val sshType = type.endsWith("_ssh")
        if (sshType) type = type.removeSuffix("_ssh")
        val engine = when (type) {
            "dnstt", "sayedns", "noizdns" -> DnsTunnelProfile.ENGINE_DNSTT
            "vaydns" -> DnsTunnelProfile.ENGINE_VAYDNS
            else -> engineOf(type)
        }
        if (sshType || f(14) == "1") {
            throw UnsupportedDnsLink("SlipNet SSH profiles are not supported yet: use a SlipNet profile with a SOCKS backend")
        }
        val domain = f(3)
        val pubkey = f(11).lowercase()
        if (domain.isBlank() || pubkey.isBlank()) throw ConfigParseException("slipnet:// link has no domain or public key")

        val transport = f(22).lowercase()
        var dnsTransport = DnsTunnelProfile.TRANSPORT_UDP
        var doh = ""
        val list = mutableListOf<String>()
        when (transport) {
            "doh", "https" -> {
                dnsTransport = DnsTunnelProfile.TRANSPORT_DOH
                doh = f(21).ifBlank { "https://dns.google/dns-query" }
            }
            else -> {
                if (transport == "tcp") dnsTransport = DnsTunnelProfile.TRANSPORT_TCP
                if (transport == "dot" || transport == "tls") dnsTransport = DnsTunnelProfile.TRANSPORT_DOT
                val raw = if (f(36) == "1" && f(37).isNotEmpty()) f(37) else f(4)
                raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { entry ->
                    val parts = entry.split(':').toMutableList()
                    if (parts.size >= 3) parts.removeAt(parts.size - 1)
                    val port = if (parts.size >= 2) parts.removeAt(parts.size - 1).trim().toIntOrNull() ?: 53 else 53
                    val host = parts.joinToString(":").trim()
                    if (host.isNotEmpty() && port in 1..65535) {
                        val p = if (dnsTransport == DnsTunnelProfile.TRANSPORT_DOT && port == 53) 853 else port
                        list += if (':' in host) "[$host]:$p" else "$host:$p"
                    }
                }
            }
        }
        val vay = engine == DnsTunnelProfile.ENGINE_VAYDNS
        val compat = vay && f(41) == "1"
        val profile = DnsTunnelProfile(
            engine = engine,
            domain = domain.lowercase(),
            publicKey = pubkey,
            dnsttCompat = compat,
            dnsTransport = dnsTransport,
            dohUrl = doh,
            resolvers = list.joinToString(","),
            resolverMode = if (f(60) == "roundrobin") DnsTunnelProfile.MODE_ROUND_ROBIN else DnsTunnelProfile.MODE_FANOUT,
            recordType = f(42).lowercase().takeIf { vay && !compat && it in DnsTunnelProfile.RECORD_TYPES } ?: "txt",
            maxQnameLen = f(43).toIntOrNull()?.takeIf { vay && it in 1..253 } ?: if (compat) 253 else 101,
            rps = if (vay) f(44).toDoubleOrNull()?.takeIf { it > 0 } ?: 0.0 else 0.0,
            idleTimeout = if (vay) f(45).toIntOrNull()?.coerceAtLeast(0) ?: 0 else 0,
            keepalive = if (vay) f(46).toIntOrNull()?.coerceAtLeast(0) ?: 0 else 0,
            clientIdSize = if (vay && !compat) f(49).toIntOrNull()?.takeIf { it in 0..253 } ?: 0 else 0,
            socksUser = f(12),
            socksPass = fields.getOrElse(13) { "" },
        )
        return f(2).ifBlank { defaultName(engine, domain) } to profile
    }

    // ---------------------------------------------------------------- helpers

    private fun engineOf(transport: String): String = when (transport) {
        "dnstt" -> DnsTunnelProfile.ENGINE_DNSTT
        "vaydns" -> DnsTunnelProfile.ENGINE_VAYDNS
        "slipstream" -> throw UnsupportedDnsLink("Slipstream DNS tunnels are not supported by this app's core (DNSTT and VayDNS are)")
        "masterdns", "stormdns" -> throw UnsupportedDnsLink("MasterDNS links are not supported in this version")
        else -> throw UnsupportedDnsLink("Unsupported DNS tunnel type: $transport")
    }

    private fun checkBackend(backend: String) {
        when (backend) {
            "socks", "custom", "" -> Unit
            "ssh" -> throw UnsupportedDnsLink("DNS tunnels with an SSH backend are not supported yet (use a SOCKS backend)")
            "shadowsocks" -> throw UnsupportedDnsLink("DNS tunnels with a Shadowsocks backend are not supported yet (use a SOCKS backend)")
            else -> throw UnsupportedDnsLink("Unsupported service behind the DNS tunnel: $backend")
        }
    }

    private fun DnsTunnelProfile.withResolvers(lines: List<String>): DnsTunnelProfile {
        val clean = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") && it != "system" }
        if (clean.isEmpty()) return this
        clean.firstOrNull { it.startsWith("https://") }?.let {
            return copy(dnsTransport = DnsTunnelProfile.TRANSPORT_DOH, dohUrl = it)
        }
        val tls = clean.filter { it.startsWith("tls://") }
        if (tls.isNotEmpty()) return copy(dnsTransport = DnsTunnelProfile.TRANSPORT_DOT, resolvers = tls.joinToString(",") { it.removePrefix("tls://") })
        val tcp = clean.filter { it.startsWith("tcp://") }
        if (tcp.isNotEmpty() && tcp.size == clean.size) return copy(dnsTransport = DnsTunnelProfile.TRANSPORT_TCP, resolvers = tcp.joinToString(",") { it.removePrefix("tcp://") })
        return copy(resolvers = clean.map { it.removePrefix("udp://") }.filter { '/' !in it }.joinToString(","))
    }

    private fun defaultName(engine: String, domain: String) =
        (if (engine == DnsTunnelProfile.ENGINE_VAYDNS) "VayDNS " else "DNSTT ") + domain

    private fun seconds(text: String?): Int {
        val t = text?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return 0
        t.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        val m = Regex("^(\\d+(?:\\.\\d+)?)(ms|s|m|h)$").find(t) ?: return 0
        val v = m.groupValues[1].toDouble()
        return when (m.groupValues[2]) {
            "ms" -> (v / 1000).toInt()
            "m" -> (v * 60).toInt()
            "h" -> (v * 3600).toInt()
            else -> v.toInt()
        }.coerceAtLeast(0)
    }

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun form(s: String) = pct(s.replace('+', ' '))

    private fun pct(s: String): String {
        if ('%' !in s) return s
        val out = ArrayList<Byte>(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) { out += v.toByte(); i += 3; continue }
            }
            c.toString().encodeToByteArray().forEach { out += it }
            i++
        }
        return out.toByteArray().decodeToString()
    }

    private val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /** Lenient base64 / base64url decoder (padding optional, whitespace ignored). */
    private fun b64(text: String): ByteArray? {
        val clean = StringBuilder()
        for (c in text) {
            when {
                c == '\r' || c == '\n' || c == '\t' -> {}
                c == '-' || c == ' ' -> clean.append('+')
                c == '_' -> clean.append('/')
                c == '=' -> {}
                c.code >= 128 -> return null
                else -> clean.append(c)
            }
        }
        if (clean.isEmpty()) return null
        val out = ArrayList<Byte>(clean.length * 3 / 4)
        var buf = 0
        var bits = 0
        for (c in clean) {
            val v = B64.indexOf(c)
            if (v < 0) return null
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out += ((buf shr bits) and 0xFF).toByte()
            }
        }
        return out.toByteArray()
    }
}
