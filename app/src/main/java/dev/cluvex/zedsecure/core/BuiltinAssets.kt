package dev.cluvex.zedsecure.core

import android.content.Context
import dev.cluvex.zedsecure.BuildConfig
import dev.cluvex.zedsecure.brand.BrandConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Reads the operator's bundled servers. The release blob (assets/builtin/servers.bin) is
 * AES-256-GCM encrypted at build time; it is only ever decrypted in memory here.
 * Plain share links in builtin_configs.txt (and *.ovpn in local dev builds) are read too.
 */
object BuiltinAssets {
    private const val BLOB = "servers.bin"
    private val AAD = "dani-builtin-v1".toByteArray()

    fun load(context: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val dir = BrandConfig.BUILTIN_ASSETS_DIR
        val names = runCatching { context.assets.list(dir)?.toList() }.getOrNull().orEmpty()
        if (BLOB in names) runCatching { out += decrypt(context.assets.open("$dir/$BLOB").use { it.readBytes() }) }
        names.filter { it.endsWith(".ovpn", ignoreCase = true) }.sorted().forEach { f ->
            runCatching {
                out += f.removeSuffix(".ovpn").removeSuffix(".OVPN") to
                    context.assets.open("$dir/$f").use { it.readBytes().toString(Charsets.UTF_8) }
            }
        }
        runCatching {
            context.assets.open(BrandConfig.BUILTIN_CONFIGS_FILE).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { out += "" to it }
            }
        }
        return out
    }

    private fun key(): ByteArray? {
        val a = BuildConfig.DANI_BK1.takeIf { it.isNotEmpty() } ?: return null
        val b = BuildConfig.DANI_BK2.takeIf { it.isNotEmpty() } ?: return null
        val s1 = android.util.Base64.decode(a, android.util.Base64.NO_WRAP)
        val s2 = android.util.Base64.decode(b, android.util.Base64.NO_WRAP).reversedArray()
        if (s1.size != 32 || s2.size != 32) return null
        return ByteArray(32) { (s1[it].toInt() xor s2[it].toInt()).toByte() }
    }

    private fun decrypt(blob: ByteArray): List<Pair<String, String>> {
        val k = key() ?: return emptyList()
        if (blob.size < 28) return emptyList()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, blob, 0, 12))
        cipher.updateAAD(AAD)
        val plain = cipher.doFinal(blob, 12, blob.size - 12)
        k.fill(0)
        val arr = Json.parseToJsonElement(plain.toString(Charsets.UTF_8)).jsonArray
        plain.fill(0)
        return arr.map { e ->
            val o = e.jsonObject
            (o["n"]?.jsonPrimitive?.content ?: "") to (o["c"]?.jsonPrimitive?.content ?: "")
        }.filter { it.second.isNotBlank() }
    }
}
