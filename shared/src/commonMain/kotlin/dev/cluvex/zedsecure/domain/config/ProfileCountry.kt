package dev.cluvex.zedsecure.domain.config

object ProfileCountry {
    private const val FIRST_INDICATOR = 0x1F1E6
    private const val LAST_INDICATOR = 0x1F1FF

    fun of(profile: VpnProfile): String? =
        profile.countryCode?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: fromFlag(profile.name)

    /** Country of the server for the home globe: flag/country code, flag emoji, then a country name in the name. */
    fun forGlobe(profile: VpnProfile): String? = of(profile) ?: fromName(profile.name)

    private var nameIndex: List<Pair<String, String>>? = null

    /** Finds an English country name ("Germany", "United Arab Emirates") inside [text]. */
    fun fromName(text: String): String? {
        if (text.isBlank()) return null
        val index = nameIndex ?: runCatching {
            dev.cluvex.zedsecure.platform.isoCountries().mapNotNull { code ->
                val name = dev.cluvex.zedsecure.platform.countryDisplayName(code, english = true)
                    ?.trim()?.lowercase()?.takeIf { it.length >= 4 }
                name?.let { it to code.uppercase() }
            }.sortedByDescending { it.first.length }
        }.getOrDefault(emptyList()).also { nameIndex = it }
        val hay = text.lowercase()
        val hit = index.firstOrNull { (name, _) ->
            var i = hay.indexOf(name)
            var ok = false
            while (i >= 0 && !ok) {
                val before = if (i == 0) ' ' else hay[i - 1]
                val afterIdx = i + name.length
                val after = if (afterIdx >= hay.length) ' ' else hay[afterIdx]
                ok = !before.isLetter() && !after.isLetter()
                i = hay.indexOf(name, i + 1)
            }
            ok
        }?.second
        return hit ?: ALIASES.entries.firstOrNull { (k, _) -> Regex("(^|[^a-z])" + k + "([^a-z]|$)").containsMatchIn(hay) }?.value
    }

    private val ALIASES = mapOf(
        "usa" to "US", "uk" to "GB", "uae" to "AE", "england" to "GB", "holland" to "NL",
        "russia" to "RU", "korea" to "KR", "turkey" to "TR", "iran" to "IR",
    )

    fun fromFlag(text: String): String? {
        var i = 0
        var previous = -1
        while (i < text.length) {
            val cp = codePointAt(text, i)
            val letter = if (cp in FIRST_INDICATOR..LAST_INDICATOR) cp - FIRST_INDICATOR else -1
            if (letter >= 0 && previous >= 0) return "${'A' + previous}${'A' + letter}"
            previous = letter
            i += if (cp >= 0x10000) 2 else 1
        }
        return null
    }

    private fun codePointAt(text: String, index: Int): Int {
        val high = text[index]
        if (high.isHighSurrogate() && index + 1 < text.length) {
            val low = text[index + 1]
            if (low.isLowSurrogate()) return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
        }
        return high.code
    }
}
