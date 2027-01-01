package dev.cluvex.zedsecure.brand

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.platform.KeyValueStore
import dev.cluvex.zedsecure.platform.httpJson
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** announcement.json at the root of the repository (edited from docs/announce/). */
@Serializable
data class DaniAnnouncement(
    val id: String = "",
    val enabled: Boolean = false,
    val title: String = "",
    val message: String = "",
    @SerialName("button_text") val buttonText: String = "",
    @SerialName("button_url") val buttonUrl: String = "",
    val level: String = "info",
)

object DaniAnnouncements {
    private const val KEY_SEEN = "announcement_seen_id"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /** Set once at startup by the platform. */
    var store: KeyValueStore? = null

    /** announcement.json location (smoke builds may point to a test file). */
    var url: String = BrandConfig.ANNOUNCEMENT_URL

    private var fetched = false

    /** Ids already closed by the user (newline separated; the old single-id value still reads). */
    private fun seen(): Set<String> =
        runCatching { store?.getString(KEY_SEEN) }.getOrNull().orEmpty().split('\n').filter { it.isNotBlank() }.toSet()

    /**
     * announcement.json is either one announcement (old format) or {"items":[...]} written by the
     * admin page. Returns the enabled announcements the user has not closed yet, in order.
     */
    suspend fun fetch(): List<DaniAnnouncement> {
        if (fetched) return emptyList()
        val result = runCatching {
            val r = httpJson(
                method = "GET",
                url = url + (if ('?' in url) "&" else "?") + "t=" + (dev.cluvex.zedsecure.platform.currentTimeMillis() / 60_000L),
                headers = mapOf("User-Agent" to AppInfo.userAgent, "Cache-Control" to "no-cache"),
                body = null,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 10_000,
            )
            if (r.code !in 200..299) return@runCatching null
            val root = json.parseToJsonElement(r.body) as? JsonObject ?: return@runCatching null
            // Update notices (version / message / link / mandatory) live in the same file.
            runCatching { DaniUpdateNotices.update(DaniUpdateNotices.parse(root["update_notices"])) }
            val list = root["items"] as? JsonArray
            if (list != null) {
                list.mapNotNull { el ->
                    runCatching { json.decodeFromJsonElement(DaniAnnouncement.serializer(), el) }.getOrNull()
                }
            } else {
                listOf(json.decodeFromJsonElement(DaniAnnouncement.serializer(), root))
            }
        }.getOrNull()
        if (result != null) fetched = true
        val all = result ?: return emptyList()
        val closed = seen()
        return all.filter { a ->
            a.enabled && a.id.isNotBlank() && (a.title.isNotBlank() || a.message.isNotBlank()) && a.id !in closed
        }.distinctBy { it.id }
    }

    fun dismiss(a: DaniAnnouncement) {
        val ids = (seen().toList() - a.id + a.id).takeLast(100)
        runCatching { store?.putString(KEY_SEEN, ids.joinToString("\n")) }
    }
}

/** Shows each current announcement once per id, one after another. [trigger] re-tries the fetch. */
@Composable
fun DaniAnnouncementHost(trigger: Any? = null) {
    DaniUpdateNoticeHost()
    var queue by remember { mutableStateOf<List<DaniAnnouncement>>(emptyList()) }
    LaunchedEffect(trigger) {
        if (queue.isEmpty()) {
            val fresh = runCatching { DaniAnnouncements.fetch() }.getOrDefault(emptyList())
            if (fresh.isNotEmpty()) queue = fresh
        }
    }
    val a = queue.firstOrNull() ?: return
    val platform = LocalPlatform.current
    val close = {
        DaniAnnouncements.dismiss(a)
        queue = queue.drop(1)
    }
    val warn = a.level.equals("warning", ignoreCase = true)
    AlertDialog(
        onDismissRequest = close,
        title = {
            Text(
                (if (warn) "⚠️ " else "") + a.title,
                fontWeight = FontWeight.Bold,
                color = if (warn) Color(0xFFF2C94C) else Color.Unspecified,
            )
        },
        text = { Text(a.message) },
        confirmButton = {
            if (a.buttonUrl.isNotBlank()) {
                TextButton(onClick = {
                    platform.openUri(a.buttonUrl)
                    close()
                }) { Text(a.buttonText.ifBlank { "OK" }) }
            } else {
                TextButton(onClick = close) { Text(a.buttonText.ifBlank { "OK" }) }
            }
        },
        dismissButton = {
            if (a.buttonUrl.isNotBlank()) TextButton(onClick = close) { Text("✕") }
        },
    )
}
