package dev.cluvex.zedsecure.data.map

import dev.cluvex.zedsecure.shared.resources.Res

object WorldMap {
    const val WIDTH: Float = 65535f

    const val HEIGHT: Float = WIDTH / 2f

    class Country(
        val code: String,
        val anchorX: Float,
        val anchorY: Float,
        val rings: List<FloatArray>,
    )

    private var cached: List<Country>? = null

    suspend fun countries(): List<Country> {
        cached?.let { return it }
        val parsed = runCatching { parse(Res.readBytes("files/map/world.bin")) }.getOrDefault(emptyList())
        cached = parsed
        return parsed
    }

    fun anchorOf(countries: List<Country>, code: String?): Pair<Float, Float>? {
        val c = code?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: return null
        val hit = countries.firstOrNull { it.code == c }
            ?: return extraLatLon(c)?.let { (lat, lon) -> gridOf(lon, lat) }
        return hit.anchorX to hit.anchorY
    }

    /**
     * Dan.vpn: coordinates (lat, lon) for countries/territories too small to have an outline in
     * world.bin (Singapore, Hong Kong, Bahrain, Luxembourg, Cyprus, Malta …), so the globe and map
     * can still turn to them and drop the pin.
     */
    fun extraLatLon(code: String?): Pair<Float, Float>? =
        code?.trim()?.uppercase()?.let { EXTRA[it] }

    private val EXTRA: Map<String, Pair<Float, Float>> by lazy {
        TABLE.split('|').associate { e ->
            val p = e.trim().split(' ')
            p[0] to (p[1].toFloat() to p[2].toFloat())
        }
    }

    private const val TABLE = "AD 42.5 1.5|AG 17.1 -61.8|AI 18.2 -63.05|AS -14.3 -170.7|AW 12.5 -70.0|AX 60.2 20.0|BB 13.1 -59.6|BH 26.07 50.55|BL 17.9 -62.83|BM 32.3 -64.75|BQ 12.2 -68.3|BV -54.4 3.4|CC -12.2 96.9|CK -21.2 -159.8|CP 10.3 -109.2|CV 15.0 -23.6|CW 12.17 -69.0|CX -10.5 105.7|CY 35.1 33.4|DG -7.3 72.4|DM 15.4 -61.35|FM 6.9 158.2|FO 62.0 -6.8|GD 12.1 -61.7|GF 4.0 -53.0|GG 49.45 -2.55|GI 36.14 -5.35|GP 16.25 -61.55|GS -54.4 -36.6|GU 13.44 144.79|HK 22.3 114.17|HM -53.1 73.5|IC 28.3 -15.6|IM 54.2 -4.5|IO -6.3 71.9|JE 49.2 -2.13|KI 1.45 173.0|KM -11.7 43.25|KN 17.3 -62.73|KY 19.3 -81.25|LC 13.9 -60.98|LI 47.16 9.55|LU 49.8 6.13|MC 43.74 7.42|MF 18.07 -63.05|MH 7.1 171.2|MO 22.2 113.55|MP 15.2 145.75|MQ 14.64 -61.02|MS 16.74 -62.19|MT 35.9 14.5|MU -20.2 57.5|MV 4.17 73.5|NF -29.04 167.95|NR -0.53 166.93|NU -19.05 -169.87|PF -17.55 -149.56|PM 46.8 -56.2|PN -25.07 -130.1|PR 18.2 -66.5|PS 31.9 35.2|PW 7.5 134.6|RE -21.1 55.5|SC -4.68 55.5|SG 1.35 103.82|SH -15.96 -5.7|SJ 78.2 15.6|SM 43.94 12.45|ST 0.2 6.6|SX 18.04 -63.07|TC 21.7 -71.8|TK -9.2 -171.8|TO -21.2 -175.2|TT 10.7 -61.2|TV -8.5 179.2|UM 19.3 166.6|VA 41.9 12.45|VC 13.25 -61.2|VG 18.42 -64.62|VI 18.34 -64.9|VU -17.7 168.3|WF -13.3 -176.2|WS -13.76 -172.1|YT -12.8 45.15|AC -7.95 -14.36|TA -37.1 -12.3|EA 35.89 -5.32"

    fun gridOf(lon: Float, lat: Float): Pair<Float, Float> =
        ((lon + 180f) / 360f * WIDTH) to ((90f - lat) / 180f * HEIGHT)

    private const val Y_SCALE = 0.5f

    private fun parse(bytes: ByteArray): List<Country> {
        var o = 0
        fun u8(): Int = bytes[o++].toInt() and 0xFF
        fun u16(): Int {
            val v = (bytes[o].toInt() and 0xFF) or ((bytes[o + 1].toInt() and 0xFF) shl 8)
            o += 2
            return v
        }

        require(bytes.size > 6) { "world map asset truncated" }
        require(
            bytes[0] == 'Z'.code.toByte() && bytes[1] == 'W'.code.toByte() &&
                bytes[2] == 'M'.code.toByte() && bytes[3] == '1'.code.toByte()
        ) { "world map asset has the wrong magic" }
        o = 4

        val count = u16()
        val out = ArrayList<Country>(count)
        repeat(count) {
            val code = "${bytes[o].toInt().toChar()}${bytes[o + 1].toInt().toChar()}"
            o += 2
            val ax = u16().toFloat()

            val ay = u16().toFloat() * Y_SCALE
            val ringCount = u8()
            val rings = ArrayList<FloatArray>(ringCount)
            repeat(ringCount) {
                val pointCount = u16()
                val ring = FloatArray(pointCount * 2)
                for (i in 0 until pointCount) {
                    ring[i * 2] = u16().toFloat()
                    ring[i * 2 + 1] = u16().toFloat() * Y_SCALE
                }
                rings += ring
            }
            out += Country(code, ax, ay, rings)
        }
        return out
    }
}
