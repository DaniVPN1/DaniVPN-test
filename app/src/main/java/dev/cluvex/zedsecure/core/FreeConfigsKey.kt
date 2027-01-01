package dev.cluvex.zedsecure.core

import dev.cluvex.zedsecure.BuildConfig

/**
 * The free-configs key (free_configs.enc) is never kept as one value: CI bakes two shares into
 * BuildConfig and the key is rebuilt here only when needed (key = share1 XOR reversed share2).
 */
object FreeConfigsKey {
    fun key(): ByteArray? {
        val a = BuildConfig.DANI_FK1.takeIf { it.isNotEmpty() } ?: return null
        val b = BuildConfig.DANI_FK2.takeIf { it.isNotEmpty() } ?: return null
        val s1 = android.util.Base64.decode(a, android.util.Base64.NO_WRAP)
        val s2 = android.util.Base64.decode(b, android.util.Base64.NO_WRAP).reversedArray()
        if (s1.size != 32 || s2.size != 32) return null
        val k = ByteArray(32) { (s1[it].toInt() xor s2[it].toInt()).toByte() }
        s1.fill(0); s2.fill(0)
        return k
    }
}
