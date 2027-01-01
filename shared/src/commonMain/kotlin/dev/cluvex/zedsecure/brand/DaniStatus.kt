@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.cluvex.zedsecure.brand

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cluvex.zedsecure.data.config.ConfigRepository
import dev.cluvex.zedsecure.domain.config.Subscription
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.dani_channel
import dev.cluvex.zedsecure.shared.resources.dani_renew
import dev.cluvex.zedsecure.shared.resources.dani_sub_data_left
import dev.cluvex.zedsecure.shared.resources.dani_sub_days_left
import dev.cluvex.zedsecure.shared.resources.dani_sub_expired
import dev.cluvex.zedsecure.shared.resources.dani_sub_sheet_body
import dev.cluvex.zedsecure.shared.resources.dani_sub_title
import dev.cluvex.zedsecure.shared.resources.dani_sub_today
import dev.cluvex.zedsecure.shared.resources.dani_sub_unlimited_data
import dev.cluvex.zedsecure.shared.resources.dani_sub_unlimited_time
import dev.cluvex.zedsecure.shared.resources.dani_sub_used_of
import dev.cluvex.zedsecure.shared.resources.dani_sub_warn
import dev.cluvex.zedsecure.shared.resources.dani_support
import dev.cluvex.zedsecure.ui.format.formatBytes
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.stringResource

/** Subscription health computed from the `subscription-userinfo` header. */
data class SubStatus(
    val subscription: Subscription,
    val daysLeft: Int?,
    val expired: Boolean,
    val bytesLeft: Long?,
    val total: Long?,
    val used: Long?,
    val fractionLeft: Double?,
) {
    enum class Level { Normal, Warn, Critical }

    val level: Level
        get() = when {
            expired -> Level.Critical
            daysLeft != null && daysLeft <= BrandConfig.CRITICAL_DAYS -> Level.Critical
            fractionLeft != null && fractionLeft < BrandConfig.CRITICAL_DATA_FRACTION -> Level.Critical
            daysLeft != null && daysLeft <= BrandConfig.WARN_DAYS -> Level.Warn
            fractionLeft != null && fractionLeft < BrandConfig.WARN_DATA_FRACTION -> Level.Warn
            else -> Level.Normal
        }

    companion object {
        private const val DAY_MS = 86_400_000L

        fun of(sub: Subscription, now: Long = currentTimeMillis()): SubStatus? {
            val total = sub.total?.takeIf { it > 0 }
            val used = sub.used
            val expireMs = sub.expireAt?.takeIf { it > 0 }?.let { if (it < 100_000_000_000L) it * 1000 else it }
            if (total == null && expireMs == null && used == null) return null
            val expired = expireMs != null && expireMs <= now
            val days = expireMs?.let { ((it - now).coerceAtLeast(0) + DAY_MS - 1) / DAY_MS }?.toInt()
            val left = if (total != null) (total - (used ?: 0)).coerceAtLeast(0) else null
            val frac = if (total != null && left != null) left.toDouble() / total.toDouble() else null
            return SubStatus(sub, days, expired || (left != null && left <= 0), left, total, used, frac)
        }

        /** The subscription of the active server, else the operator's built-in one, else the first with info. */
        fun pick(repository: ConfigRepository): SubStatus? {
            val subs = repository.subscriptions.value
            val active = repository.activeProfile()
            val bySub = active?.subscriptionId?.takeIf { it.isNotBlank() }
                ?.let { id -> subs.firstOrNull { it.id == id } }
                ?.let { of(it) }
            return bySub
                ?: subs.filter { it.isBuiltinGroup }.firstNotNullOfOrNull { of(it) }
                ?: subs.firstNotNullOfOrNull { of(it) }
        }
    }
}

/** App-wide hooks (set once at startup by the platform). */
object DaniHub {
    var repository: ConfigRepository? = null

    private val _renewRequests = MutableStateFlow(0)
    /** Bumped when a notification asks to open the renew sheet. */
    val renewRequests: StateFlow<Int> = _renewRequests.asStateFlow()

    fun requestRenewSheet() {
        _renewRequests.value = _renewRequests.value + 1
    }
}

private val Yellow = Color(0xFFF2C94C)
private val Red = Color(0xFFFF5C6C)

@Composable
private fun levelColor(level: SubStatus.Level, normal: Color): Color = when (level) {
    SubStatus.Level.Normal -> normal
    SubStatus.Level.Warn -> Yellow
    SubStatus.Level.Critical -> Red
}

/**
 * One line on every home design: days left · data left, coloured by urgency.
 * Tapping it opens a small sheet with Renew / Support / Channel.
 */
@Composable
fun DaniSubscriptionLine(modifier: Modifier = Modifier) {
    val repository = DaniHub.repository ?: return
    val subs by repository.subscriptions.collectAsStateWithLifecycle()
    val activeId by repository.activeId.collectAsStateWithLifecycle()
    val renewRequests by DaniHub.renewRequests.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf(false) }
    var seenRequests by remember { mutableStateOf(renewRequests) }
    if (renewRequests != seenRequests) {
        seenRequests = renewRequests
        sheet = true
    }
    val status = remember(subs, activeId) { runCatching { SubStatus.pick(repository) }.getOrNull() }

    AnimatedVisibility(visible = status != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        val s = status ?: return@AnimatedVisibility
        val base = MaterialTheme.colorScheme.onSurface
        val tint = levelColor(s.level, base.copy(alpha = 0.82f))
        val pulse by animateFloatAsState(if (s.level == SubStatus.Level.Normal) 0f else 1f, label = "dani-sub-pulse")
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tint.copy(alpha = 0.08f + 0.06f * pulse))
                .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                .clickable { sheet = true }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(tint))
            Spacer(Modifier.width(10.dp))
            Text(
                statusText(s),
                color = tint,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (sheet) DaniRenewSheet(status) { sheet = false }
}

@Composable
private fun statusText(s: SubStatus): String {
    val time = when {
        s.expired -> stringResource(Res.string.dani_sub_expired)
        s.daysLeft == null -> stringResource(Res.string.dani_sub_unlimited_time)
        s.daysLeft <= 0 -> stringResource(Res.string.dani_sub_today)
        else -> stringResource(Res.string.dani_sub_days_left, s.daysLeft)
    }
    val data = when {
        s.bytesLeft == null -> stringResource(Res.string.dani_sub_unlimited_data)
        else -> stringResource(Res.string.dani_sub_data_left, formatBytes(s.bytesLeft))
    }
    return "$time  ·  $data"
}

/** Renew / Support / Channel sheet; also opened from the expiry notification. */
@Composable
fun DaniRenewSheet(status: SubStatus?, onDismiss: () -> Unit) {
    val platform = LocalPlatform.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(Res.string.dani_sub_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            if (status != null) {
                val tint = levelColor(status.level, MaterialTheme.colorScheme.primary)
                Text(statusText(status), color = tint, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                if (status.total != null) {
                    LinearProgressIndicator(
                        progress = { (status.fractionLeft ?: 0.0).toFloat().coerceIn(0f, 1f) },
                        color = tint,
                        trackColor = tint.copy(alpha = 0.18f),
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    )
                    Text(
                        stringResource(Res.string.dani_sub_used_of, formatBytes(status.used ?: 0), formatBytes(status.total)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status.level != SubStatus.Level.Normal) {
                    Text(
                        stringResource(Res.string.dani_sub_warn),
                        style = MaterialTheme.typography.bodyMedium,
                        color = tint,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Text(
                stringResource(Res.string.dani_sub_sheet_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { platform.openUri(BrandConfig.RENEW_URL) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB44CFF), contentColor = Color.White),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(Res.string.dani_renew), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { platform.openUri(BrandConfig.SUPPORT_URL) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) { Text(stringResource(Res.string.dani_support)) }
                OutlinedButton(
                    onClick = { platform.openUri(BrandConfig.CHANNEL_URL) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                ) { Text(stringResource(Res.string.dani_channel)) }
            }
        }
    }
}
