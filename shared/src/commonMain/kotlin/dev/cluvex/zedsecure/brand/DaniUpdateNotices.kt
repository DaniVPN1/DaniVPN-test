package dev.cluvex.zedsecure.brand

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.window.DialogProperties
import dev.cluvex.zedsecure.data.update.UpdateChecker
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.platform.KeyValueStore
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.dani_update_button
import dev.cluvex.zedsecure.shared.resources.dani_update_later
import dev.cluvex.zedsecure.shared.resources.dani_update_title
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import org.jetbrains.compose.resources.stringResource

/**
 * One "update notice" from announcement.json ("update_notices", edited from docs/announce/).
 * [build] is optional: a notice with the same version name but a higher build (versionCode) is newer too.
 */
@Serializable
data class DaniUpdateNotice(
    val id: String = "",
    val enabled: Boolean = true,
    val version: String = "",
    val build: Int = 0,
    val message: String = "",
    val url: String = "",
    val mandatory: Boolean = false,
) {
    val safeUrl: String
        get() = url.trim().takeIf { it.startsWith("https://", ignoreCase = true) } ?: DEFAULT_URL

    /** Newer than the installed app (by version name, then by build number). */
    fun isNewerThanInstalled(): Boolean {
        if (!enabled || version.isBlank()) return false
        val byName = runCatching { UpdateChecker.compareVersions(version.trim(), AppInfo.versionName) }.getOrDefault(0)
        if (byName != 0) return byName > 0
        return build > 0 && AppInfo.versionCode > 0 && build > AppInfo.versionCode
    }

    companion object {
        const val DEFAULT_URL = "https://github.com/Danvpn2/Dan.vpn/releases/latest"
    }
}

object DaniUpdateNotices {
    private const val KEY_LIST = "update_notices_json"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val _all = MutableStateFlow<List<DaniUpdateNotice>>(emptyList())
    val all: StateFlow<List<DaniUpdateNotice>> = _all

    /** The banner item was closed with ✕ in this app session (never for a mandatory notice). */
    private val _bannerClosed = MutableStateFlow<Set<String>>(emptySet())
    val bannerClosed: StateFlow<Set<String>> = _bannerClosed

    /** Set once at startup by the platform; the last known list is used until the next fetch. */
    var store: KeyValueStore? = null
        set(value) {
            field = value
            runCatching {
                value?.getString(KEY_LIST)?.takeIf { it.isNotBlank() }?.let {
                    _all.value = json.decodeFromString(ListSerializer(DaniUpdateNotice.serializer()), it)
                }
            }
        }

    fun parse(element: JsonElement?): List<DaniUpdateNotice> =
        (element as? JsonArray).orEmpty().mapNotNull { el ->
            runCatching { json.decodeFromJsonElement(DaniUpdateNotice.serializer(), el) }.getOrNull()
        }

    fun update(list: List<DaniUpdateNotice>) {
        if (list == _all.value) return
        _all.value = list
        runCatching { store?.putString(KEY_LIST, json.encodeToString(ListSerializer(DaniUpdateNotice.serializer()), list)) }
    }

    /** The newest enabled notice that is newer than the installed app, or null. */
    fun current(list: List<DaniUpdateNotice> = _all.value): DaniUpdateNotice? =
        list.filter { it.isNewerThanInstalled() }
            .sortedWith { a, b ->
                val byName = runCatching { UpdateChecker.compareVersions(a.version.trim(), b.version.trim()) }.getOrDefault(0)
                if (byName != 0) byName else a.build.compareTo(b.build)
            }
            .lastOrNull()

    fun closeBanner(n: DaniUpdateNotice) {
        if (!n.mandatory) _bannerClosed.value = _bannerClosed.value + key(n)
    }

    fun key(n: DaniUpdateNotice): String = "update:" + n.id + ":" + n.version + ":" + n.build

    /** The current notice as a banner item (first item of the Home banner). */
    fun bannerItem(list: List<DaniUpdateNotice>, closed: Set<String>, message: String, button: String): DaniSponsor? {
        val n = current(list) ?: return null
        if (key(n) in closed) return null
        return DaniSponsor(
            id = key(n),
            message = n.message.ifBlank { message } + "  (v" + n.version.trim() + ")",
            buttonText = button,
            buttonUrl = n.safeUrl,
        )
    }
}

/** Update dialog on app open when the site's update notice is newer than the installed version. */
@Composable
fun DaniUpdateNoticeHost() {
    val all by DaniUpdateNotices.all.collectAsState()
    val notice = remember(all) { DaniUpdateNotices.current(all) } ?: return
    var laterFor by remember { mutableStateOf<String?>(null) }
    val key = DaniUpdateNotices.key(notice)
    if (!notice.mandatory && laterFor == key) return
    val platform = LocalPlatform.current
    AlertDialog(
        onDismissRequest = { if (!notice.mandatory) laterFor = key },
        properties = DialogProperties(dismissOnBackPress = !notice.mandatory, dismissOnClickOutside = !notice.mandatory),
        title = { Text(stringResource(Res.string.dani_update_title) + " · v" + notice.version.trim(), fontWeight = FontWeight.Bold) },
        text = { if (notice.message.isNotBlank()) Text(notice.message) },
        confirmButton = {
            TextButton(onClick = {
                platform.openUri(notice.safeUrl)
                if (!notice.mandatory) laterFor = key
            }) { Text(stringResource(Res.string.dani_update_button)) }
        },
        dismissButton = {
            if (!notice.mandatory) {
                TextButton(onClick = { laterFor = key }) { Text(stringResource(Res.string.dani_update_later)) }
            }
        },
    )
}
