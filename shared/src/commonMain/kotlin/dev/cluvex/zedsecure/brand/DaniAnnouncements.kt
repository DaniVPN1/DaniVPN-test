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
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Set once at startup by the platform. */
    var store: KeyValueStore? = null

    private var fetched = false

    suspend fun fetch(): DaniAnnouncement? {
        if (fetched) return null
        val result = runCatching {
            val r = httpJson(
                method = "GET",
                url = BrandConfig.ANNOUNCEMENT_URL,
                headers = mapOf("User-Agent" to AppInfo.userAgent, "Cache-Control" to "no-cache"),
                body = null,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 10_000,
            )
            if (r.code !in 200..299) return@runCatching null
            json.decodeFromString(DaniAnnouncement.serializer(), r.body)
        }.getOrNull()
        if (result != null) fetched = true
        val a = result ?: return null
        if (!a.enabled || a.id.isBlank() || (a.title.isBlank() && a.message.isBlank())) return null
        if (runCatching { store?.getString(KEY_SEEN) }.getOrNull() == a.id) return null
        return a
    }

    fun dismiss(a: DaniAnnouncement) {
        runCatching { store?.putString(KEY_SEEN, a.id) }
    }
}

/** Shows the current announcement once per id. [trigger] re-tries the fetch (e.g. after connecting). */
@Composable
fun DaniAnnouncementHost(trigger: Any? = null) {
    var shown by remember { mutableStateOf<DaniAnnouncement?>(null) }
    LaunchedEffect(trigger) {
        if (shown == null) runCatching { DaniAnnouncements.fetch() }.getOrNull()?.let { shown = it }
    }
    val a = shown ?: return
    val platform = LocalPlatform.current
    val close = {
        DaniAnnouncements.dismiss(a)
        shown = null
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
