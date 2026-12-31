package dev.cluvex.zedsecure.brand

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.dani_connected_to
import org.jetbrains.compose.resources.stringResource

private val NeonPurple = Color(0xFFB44CFF)
private val NeonCyan = Color(0xFF3DE0FF)

/** Normalised ISO code ("DE") or null. */
fun daniCountryCode(code: String?): String? =
    code?.trim()?.uppercase()?.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }

/**
 * Round flag + country name of the server the VPN is connected to. Hidden (fades out) when [code]
 * is null, i.e. while disconnected.
 */
@Composable
fun DaniConnectedCountryBadge(
    code: String?,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
    content: Color = MaterialTheme.colorScheme.onSurface,
    flagSize: Dp = 26.dp,
    showPrefix: Boolean = true,
) {
    val iso = daniCountryCode(code)
    val keep = remember { arrayOfNulls<String>(1) }
    if (iso != null) keep[0] = iso
    AnimatedVisibility(
        visible = iso != null,
        enter = fadeIn(tween(420)) + scaleIn(tween(420), initialScale = 0.85f),
        exit = fadeOut(tween(260)) + scaleOut(tween(260), targetScale = 0.9f),
        modifier = modifier,
    ) {
        val shown = iso ?: keep[0] ?: return@AnimatedVisibility
        val name = dev.cluvex.zedsecure.ui.home.localCountry(shown) ?: shown
        val glow by rememberInfiniteTransition(label = "dani-badge").animateFloat(
            initialValue = 0.35f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
            label = "dani-badge-glow",
        )
        val shape = RoundedCornerShape(50)
        Row(
            Modifier
                .clip(shape)
                .background(container)
                .border(1.dp, Brush.horizontalGradient(listOf(NeonPurple.copy(alpha = glow), NeonCyan.copy(alpha = glow))), shape)
                .padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DaniRoundFlag(shown, flagSize, glow)
            Spacer(Modifier.width(9.dp))
            Text(
                if (showPrefix) stringResource(Res.string.dani_connected_to, name) else name,
                color = content,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Circular flag with a soft neon halo. */
@Composable
fun DaniRoundFlag(code: String, size: Dp, glow: Float = 0.6f) {
    Box(
        Modifier
            .size(size + 6.dp)
            .drawBehind {
                drawCircle(
                    Brush.radialGradient(
                        0.55f to NeonPurple.copy(alpha = 0.55f * glow),
                        1f to Color.Transparent,
                        center = Offset(this.size.width / 2f, this.size.height / 2f),
                        radius = this.size.minDimension / 2f,
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        dev.cluvex.zedsecure.ui.bento.BentoFlag(
            countryCode = code,
            size = size,
            corner = size / 2,
            container = Color(0xFF0C192C),
            content = Color.White,
            modifier = Modifier.clip(CircleShape),
        )
    }
}
