package dev.cluvex.zedsecure.brand

import kotlin.concurrent.Volatile

/** Hosts of the operator's built-in servers, masked wherever text is shown (logs, errors). */
object BuiltinSecrets {
    @Volatile
    private var hosts: Set<String> = emptySet()

    fun remember(host: String?) {
        val h = host?.trim()?.removePrefix("[")?.removeSuffix("]").orEmpty()
        if (h.length < 4 || h == "-" || h in hosts) return
        hosts = hosts + h
    }

    fun mask(text: String): String {
        val current = hosts
        if (current.isEmpty()) return text
        var out = text
        current.forEach { if (out.contains(it)) out = out.replace(it, "•••") }
        return out
    }
}
