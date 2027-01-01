package dev.cluvex.zedsecure.brand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.cluvex.zedsecure.platform.KeyValueStore
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.dani_fj_continue
import dev.cluvex.zedsecure.shared.resources.dani_fj_default_text
import dev.cluvex.zedsecure.shared.resources.dani_fj_join
import dev.cluvex.zedsecure.shared.resources.dani_fj_joined
import dev.cluvex.zedsecure.shared.resources.dani_fj_need_all
import dev.cluvex.zedsecure.shared.resources.dani_fj_not_member
import dev.cluvex.zedsecure.shared.resources.dani_fj_title
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource

/**
 * "forced_join" object at the root of free_configs.enc (edited from docs/configs/, sponsors card):
 * `{"enabled": true, "text": "…"}`. A sponsor with `"required": true` is a channel the user must join.
 */
@Serializable
data class DaniForcedJoinConfig(
    val enabled: Boolean = false,
    val text: String = "",
)

/**
 * Hook for a real membership check (e.g. a Telegram bot answering getChatMember) — not built yet.
 * Return true = member, false = not a member, null = cannot tell (the app then trusts the Join tap).
 */
fun interface DaniMembershipVerifier {
    suspend fun isMember(channel: DaniSponsor): Boolean?
}

/**
 * Dan.vpn forced join. The app cannot see Telegram membership, so a channel counts as joined once the
 * user has tapped its Join button (recorded per channel id + link fingerprint) and then "I've joined".
 * A new required channel, or a changed link, is a new key, so the gate comes back for everyone.
 * Turning the switch off on the site removes the gate at the next sync.
 */
object DaniForcedJoin {
    private const val KEY_CFG = "forced_join_cfg"
    private const val KEY_JOINED = "forced_join_joined"
    private const val KEY_TAPPED = "forced_join_tapped"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private val _config = MutableStateFlow(DaniForcedJoinConfig())
    val config: StateFlow<DaniForcedJoinConfig> = _config

    private val _joined = MutableStateFlow<Set<String>>(emptySet())
    val joined: StateFlow<Set<String>> = _joined

    private val _tapped = MutableStateFlow<Set<String>>(emptySet())
    val tapped: StateFlow<Set<String>> = _tapped

    /** Future bot-based check; null today. */
    var verifier: DaniMembershipVerifier? = null

    var store: KeyValueStore? = null
        set(value) {
            field = value
            load()
        }

    private fun load() {
        val s = store ?: return
        runCatching {
            s.getString(KEY_CFG)?.takeIf { it.isNotBlank() }?.let {
                _config.value = json.decodeFromString(DaniForcedJoinConfig.serializer(), it)
            }
        }
        _joined.value = read(KEY_JOINED)
        _tapped.value = read(KEY_TAPPED)
    }

    private fun read(key: String): Set<String> =
        runCatching { store?.getString(key) }.getOrNull().orEmpty().split('\n').filter { it.isNotBlank() }.toSet()

    private fun write(key: String, set: Set<String>) {
        runCatching { store?.putString(key, set.joinToString("\n")) }
    }

    fun parse(element: JsonElement?): DaniForcedJoinConfig =
        (element as? JsonObject)?.let { runCatching { json.decodeFromJsonElement(DaniForcedJoinConfig.serializer(), it) }.getOrNull() }
            ?: DaniForcedJoinConfig()

    fun update(cfg: DaniForcedJoinConfig) {
        if (cfg != _config.value) {
            _config.value = cfg
            runCatching { store?.putString(KEY_CFG, json.encodeToString(DaniForcedJoinConfig.serializer(), cfg)) }
        }
    }

    /** Stable key of a required channel: id + normalized link. */
    fun key(s: DaniSponsor): String =
        s.id + "|" + normalizeLink(s.buttonUrl).hashCode().toUInt().toString(16)

    /** Required channels that are active now (time window) and have a Telegram/https link. */
    fun required(
        all: List<DaniSponsor> = DaniSponsors.all.value,
        cfg: DaniForcedJoinConfig = _config.value,
        now: Long = currentTimeMillis(),
    ): List<DaniSponsor> =
        if (!cfg.enabled) emptyList()
        else all.filter { it.required && it.activeAt(now) && it.safeUrl != null }

    fun pending(
        all: List<DaniSponsor> = DaniSponsors.all.value,
        cfg: DaniForcedJoinConfig = _config.value,
        joined: Set<String> = _joined.value,
        now: Long = currentTimeMillis(),
    ): List<DaniSponsor> = required(all, cfg, now).filter { key(it) !in joined }

    /** True while the gate must block the app (used before connecting too). */
    fun blocking(): Boolean = pending().isNotEmpty()

    fun markTapped(s: DaniSponsor) {
        val next = _tapped.value + key(s)
        _tapped.value = next
        write(KEY_TAPPED, next)
    }

    /** "I've joined": every pending channel that was tapped (and, later, verified) counts as joined. */
    suspend fun confirm(): List<DaniSponsor> {
        val pend = pending()
        val ok = pend.filter { s ->
            key(s) in _tapped.value && (runCatching { verifier?.isMember(s) }.getOrNull() ?: true)
        }
        val next = _joined.value + ok.map { key(it) }
        _joined.value = next
        write(KEY_JOINED, next)
        return pend - ok.toSet()
    }

    fun normalizeLink(url: String): String = url.trim().lowercase()
        .removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    /** tg:// deep link for a t.me link (channel name or invite), or null when it is not a t.me link. */
    fun telegramIntent(url: String): String? {
        val t = url.trim()
        if (t.startsWith("tg://", ignoreCase = true)) return t
        val path = normalizeLink(t).let { n ->
            when {
                n.startsWith("t.me/") -> t.trim().substringAfter("t.me/", "")
                n.startsWith("telegram.me/") -> t.trim().substringAfter("telegram.me/", "")
                else -> return null
            }
        }.substringBefore('?').trimEnd('/')
        return when {
            path.startsWith("+") -> "tg://join?invite=" + path.removePrefix("+")
            path.startsWith("joinchat/", ignoreCase = true) -> "tg://join?invite=" + path.substringAfter('/')
            path.startsWith("s/") -> "tg://resolve?domain=" + path.removePrefix("s/").substringBefore('/')
            path.isNotBlank() -> "tg://resolve?domain=" + path.substringBefore('/')
            else -> null
        }
    }

    /** https form of a channel link (tg://resolve?domain=x -> https://t.me/x). */
    fun httpsLink(url: String): String {
        val t = url.trim()
        if (t.startsWith("tg://resolve", ignoreCase = true)) {
            t.substringAfter("domain=", "").substringBefore('&').takeIf { it.isNotBlank() }?.let { return "https://t.me/$it" }
        }
        if (t.startsWith("tg://join", ignoreCase = true)) {
            t.substringAfter("invite=", "").substringBefore('&').takeIf { it.isNotBlank() }?.let { return "https://t.me/+$it" }
        }
        return t
    }
}

/** Blocking "join our channel" screen: shown on open (and so before connecting) while channels are pending. */
@Composable
fun DaniForcedJoinGate() {
    val cfg by DaniForcedJoin.config.collectAsState()
    val sponsors by DaniSponsors.all.collectAsState()
    val joined by DaniForcedJoin.joined.collectAsState()
    val tapped by DaniForcedJoin.tapped.collectAsState()
    var now by remember { mutableLongStateOf(currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = currentTimeMillis()
        }
    }
    val pending = remember(cfg, sponsors, joined, now) { DaniForcedJoin.pending(sponsors, cfg, joined, now) }
    if (pending.isEmpty()) return
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    var hint by remember { mutableStateOf<String?>(null) }
    val needAll = stringResource(Res.string.dani_fj_need_all)
    val notMember = stringResource(Res.string.dani_fj_not_member)
    val title = stringResource(Res.string.dani_fj_title)
    val text = cfg.text.ifBlank { stringResource(Res.string.dani_fj_default_text) }
    val allTapped = pending.all { DaniForcedJoin.key(it) in tapped }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color(0xF20A1424)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Color(0xFF2AABEE), Color(0xFF7B5CFF)))),
                    contentAlignment = Alignment.Center,
                ) { Text("✈", color = Color.White, fontSize = 32.sp) }
                Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(text, color = Color(0xFFD5DEEC), fontSize = 15.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                pending.forEach { s ->
                    val done = DaniForcedJoin.key(s) in tapped
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Color(0xFF13233B))
                            .border(1.dp, if (done) Color(0x663DE0A0) else Color(0x662AABEE), shape)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            s.message,
                            color = Color(0xFFE9EEF7),
                            fontSize = 14.sp,
                            maxLines = 3,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (done) Brush.horizontalGradient(listOf(Color(0xFF1E8E5A), Color(0xFF2BAF74)))
                                    else Brush.horizontalGradient(listOf(Color(0xFF2AABEE), Color(0xFF229ED9))),
                                )
                                .clickable {
                                    val url = s.safeUrl ?: return@clickable
                                    val https = DaniForcedJoin.httpsLink(url)
                                    val tg = DaniForcedJoin.telegramIntent(url)
                                    if (platform.isComputer || tg == null) platform.openUri(https)
                                    else if (!platform.tryOpenUri(tg)) platform.openUri(https)
                                    DaniForcedJoin.markTapped(s)
                                    hint = null
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Text(
                                if (done) stringResource(Res.string.dani_fj_joined) else s.buttonText.ifBlank { stringResource(Res.string.dani_fj_join) },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                val shape = RoundedCornerShape(18.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(
                            if (allTapped) Brush.horizontalGradient(listOf(Color(0xFFB44CFF), Color(0xFF7B5CFF)))
                            else Brush.horizontalGradient(listOf(Color(0xFF3A4660), Color(0xFF2E3850))),
                        )
                        .clickable {
                            if (!allTapped) {
                                hint = needAll
                            } else {
                                scope.launch {
                                    val left = DaniForcedJoin.confirm()
                                    hint = if (left.isNotEmpty()) notMember else null
                                }
                            }
                        }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(Res.string.dani_fj_continue), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                hint?.let { Text(it, color = Color(0xFFFFB4A8), fontSize = 13.sp, textAlign = TextAlign.Center) }
            }
        }
    }
}
