package dev.cluvex.zedsecure.brand

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.platform.KeyValueStore
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.dani_sponsor_close
import dev.cluvex.zedsecure.shared.resources.dani_sponsor_join
import dev.cluvex.zedsecure.shared.resources.dani_update_button
import dev.cluvex.zedsecure.shared.resources.dani_update_message
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import org.jetbrains.compose.resources.stringResource

/**
 * One sponsor message from the "sponsors" array of free_configs.enc (edited from docs/configs/).
 * [startMs]/[endMs] are epoch millis (0 = no limit); the admin page enters them in Tehran time.
 */
@Serializable
data class DaniSponsor(
    val id: String = "",
    val message: String = "",
    @SerialName("button_text") val buttonText: String = "",
    @SerialName("button_url") val buttonUrl: String = "",
    @SerialName("start_ms") val startMs: Long = 0L,
    @SerialName("end_ms") val endMs: Long = 0L,
    /** Dan.vpn 1.0.5: channel the user must join while forced join is on (see DaniForcedJoin). */
    val required: Boolean = false,
) {
    /** Changes whenever the operator edits the item, so a dismissed item comes back after an edit. */
    val fingerprint: String
        get() = listOf(id, message, buttonText, buttonUrl, startMs.toString(), endMs.toString())
            .joinToString("\u0001").hashCode().toUInt().toString(16)

    fun activeAt(now: Long): Boolean =
        message.isNotBlank() && (startMs <= 0L || now >= startMs) && (endMs <= 0L || now < endMs)

    val safeUrl: String?
        get() = buttonUrl.trim().takeIf {
            it.startsWith("https://", ignoreCase = true) || it.startsWith("tg://", ignoreCase = true)
        }
}

object DaniSponsors {
    private const val KEY_LIST = "sponsors_json"
    private const val KEY_DISMISSED = "sponsors_dismissed"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val _all = MutableStateFlow<List<DaniSponsor>>(emptyList())
    val all: StateFlow<List<DaniSponsor>> = _all

    private val _dismissed = MutableStateFlow<Set<String>>(emptySet())
    val dismissed: StateFlow<Set<String>> = _dismissed

    /** Set once at startup by the platform; the last known list is shown until the next sync. */
    var store: KeyValueStore? = null
        set(value) {
            field = value
            load()
        }

    private fun load() {
        val s = store ?: return
        runCatching {
            s.getString(KEY_LIST)?.takeIf { it.isNotBlank() }?.let {
                _all.value = json.decodeFromString(ListSerializer(DaniSponsor.serializer()), it)
            }
        }
        runCatching {
            _dismissed.value = s.getString(KEY_DISMISSED).orEmpty().split('\n').filter { it.isNotBlank() }.toSet()
        }
    }

    fun parse(element: JsonElement?): List<DaniSponsor> =
        (element as? JsonArray).orEmpty().mapNotNull { el ->
            runCatching { json.decodeFromJsonElement(DaniSponsor.serializer(), el) }.getOrNull()
        }.filter { it.message.isNotBlank() }

    fun update(list: List<DaniSponsor>) {
        if (list != _all.value) {
            _all.value = list
            runCatching { store?.putString(KEY_LIST, json.encodeToString(ListSerializer(DaniSponsor.serializer()), list)) }
        }
        // Forget dismissals of items that no longer exist.
        val alive = list.mapTo(HashSet()) { it.fingerprint }
        val kept = _dismissed.value.filterTo(HashSet()) { it in alive }
        if (kept.size != _dismissed.value.size) saveDismissed(kept)
    }

    fun dismiss(item: DaniSponsor) = saveDismissed(_dismissed.value + item.fingerprint)

    private fun saveDismissed(set: Set<String>) {
        _dismissed.value = set
        runCatching { store?.putString(KEY_DISMISSED, set.joinToString("\n")) }
    }

    fun active(now: Long = currentTimeMillis()): List<DaniSponsor> = _all.value.filter { it.activeAt(now) }
}

/** Sponsor banner at the top of Home: active, not dismissed items rotate; hidden when none. */
@Composable
fun DaniSponsorBanner(modifier: Modifier = Modifier) {
    val all by DaniSponsors.all.collectAsState()
    val dismissed by DaniSponsors.dismissed.collectAsState()
    val notices by DaniUpdateNotices.all.collectAsState()
    val noticeClosed by DaniUpdateNotices.bannerClosed.collectAsState()
    val updateMessage = stringResource(Res.string.dani_update_message)
    val updateButton = stringResource(Res.string.dani_update_button)
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = currentTimeMillis()
        }
    }
    val active = remember(all, dismissed, now, notices, noticeClosed, updateMessage, updateButton) {
        // The active update notice is always the first item.
        listOfNotNull(DaniUpdateNotices.bannerItem(notices, noticeClosed, updateMessage, updateButton)) +
            all.filter { it.activeAt(now) && it.fingerprint !in dismissed }
    }
    if (active.isEmpty()) return
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(active.size) {
        index = 0
        if (active.size > 1) {
            while (true) {
                delay(6_000)
                index = (index + 1) % active.size
            }
        }
    }
    val item = active[index % active.size]
    val platform = LocalPlatform.current
    val closeLabel = stringResource(Res.string.dani_sponsor_close)
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .clip(shape)
            .background(Color(0xE6101D33))
            .background(Brush.horizontalGradient(listOf(Color(0x33B44CFF), Color(0x223DE0FF))))
            .border(1.dp, Color(0x66B44CFF), shape)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Crossfade(targetState = item, modifier = Modifier.weight(1f), label = "sponsor") { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    s.message,
                    color = Color(0xFFE9EEF7),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val url = s.safeUrl
                if (url != null) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.horizontalGradient(listOf(Color(0xFFB44CFF), Color(0xFF7B5CFF))))
                            .clickable { platform.openUri(url) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Text(
                            s.buttonText.ifBlank { stringResource(Res.string.dani_sponsor_join) },
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable {
                        val notice = DaniUpdateNotices.current()
                        if (notice != null && item.id == DaniUpdateNotices.key(notice)) DaniUpdateNotices.closeBanner(notice)
                        else DaniSponsors.dismiss(item)
                    }
                    .semantics { contentDescription = closeLabel },
                contentAlignment = Alignment.Center,
            ) {
                Text("✕", color = Color(0xFF9FB0C9), fontSize = 14.sp)
            }
            if (active.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    active.indices.forEach { i ->
                        Box(
                            Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(if (i == index % active.size) Color(0xFF3DE0FF) else Color(0x559FB0C9)),
                        )
                    }
                }
            }
        }
    }
}
