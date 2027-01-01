@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package dev.cluvex.zedsecure.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.cluvex.zedsecure.platform.AppInfo
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.*
import dev.cluvex.zedsecure.ui.bento.Bento
import dev.cluvex.zedsecure.ui.bento.BentoCard
import dev.cluvex.zedsecure.ui.bento.BentoToneKind
import dev.cluvex.zedsecure.ui.bento.BentoType
import dev.cluvex.zedsecure.ui.glass.Glass
import dev.cluvex.zedsecure.ui.glass.GlassType
import dev.cluvex.zedsecure.ui.glass.glassCell
import dev.cluvex.zedsecure.ui.glass.glassHighlight
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val CHANNEL_URL = dev.cluvex.zedsecure.brand.BrandConfig.CHANNEL_URL
private const val BOT_URL = dev.cluvex.zedsecure.brand.BrandConfig.BOT_URL
private const val RELEASES_URL = dev.cluvex.zedsecure.brand.BrandConfig.RELEASES_URL

@Composable
internal fun AboutPage(contentPadding: PaddingValues, modifier: Modifier, onLicenses: () -> Unit = {}) {
    val platform = LocalPlatform.current
    SettingsPageScaffold(
        title = stringResource(Res.string.settings_about),
        art = SettingsArts.About,
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        AboutHero()
        SettingsGroup(stringResource(Res.string.about_community)) {
            SettingsMenuRow(
                title = stringResource(Res.string.about_telegram),
                subtitle = CHANNEL_URL.removePrefix("https://"),
                art = SettingsArts.Telegram,
            ) { platform.openUri(CHANNEL_URL) }
            SettingsMenuRow(
                title = stringResource(Res.string.dani_support),
                subtitle = BOT_URL.removePrefix("https://"),
                art = SettingsArts.Telegram,
            ) { platform.openUri(BOT_URL) }
            SettingsMenuRow(
                title = stringResource(Res.string.dani_github_download),
                subtitle = RELEASES_URL.removePrefix("https://"),
                art = SettingsArts.GitHub,
            ) { platform.openUri(RELEASES_URL) }
        }
        // Sponsor channels (same list as the Home banner; hidden when none is active).
        val sponsorList by dev.cluvex.zedsecure.brand.DaniSponsors.all.collectAsState()
        val sponsors = androidx.compose.runtime.remember(sponsorList) {
            dev.cluvex.zedsecure.brand.DaniSponsors.active().filter { it.safeUrl != null }
        }
        if (sponsors.isNotEmpty()) {
            SettingsGroup(stringResource(Res.string.dani_sponsors)) {
                sponsors.forEach { sp ->
                    val url = sp.safeUrl ?: return@forEach
                    SettingsMenuRow(
                        title = sp.buttonText.ifBlank { url.removePrefix("https://") },
                        subtitle = sp.message,
                        art = SettingsArts.Telegram,
                    ) { platform.openUri(url) }
                }
            }
        }
        AboutLicensesLink(stringResource(Res.string.dani_licenses), onLicenses)
    }
}

/** Small, plain "Licenses" entry at the bottom of About (AGPL-3.0 notices). */
@Composable
private fun AboutLicensesLink(label: String, onClick: () -> Unit) {
    val color = when {
        dev.cluvex.zedsecure.ui.noir.Noir.active -> dev.cluvex.zedsecure.ui.noir.Noir.colors.text3
        Glass.active -> Glass.colors.label3
        Bento.active -> Bento.colors.muted
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = color.copy(alpha = 0.85f),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 32.dp, vertical = 14.dp),
    )
}

/** Plain screen with the original copyright notice and the AGPL-3.0 text. */
@Composable
internal fun LicensesPage(contentPadding: PaddingValues, modifier: Modifier) {
    var copyright by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var license by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        copyright = runCatching { Res.readBytes("files/legal/COPYRIGHT.txt").decodeToString() }.getOrDefault("")
        license = runCatching { Res.readBytes("files/legal/LICENSE.txt").decodeToString() }.getOrDefault("")
    }
    val color = when {
        dev.cluvex.zedsecure.ui.noir.Noir.active -> dev.cluvex.zedsecure.ui.noir.Noir.colors.text2
        Glass.active -> Glass.colors.label2
        Bento.active -> Bento.colors.ink
        else -> MaterialTheme.colorScheme.onSurface
    }
    SettingsPageScaffold(
        title = stringResource(Res.string.dani_licenses),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(
                    copyright.trim() + "\n\nDan.vpn is a modified version of the program above, distributed under the same license.",
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                )
                Box(Modifier.size(18.dp))
                Text(
                    license,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                    ),
                    color = color.copy(alpha = 0.85f),
                )
            }
        }
    }
}

@Composable
private fun AboutHero() {
    val name = stringResource(Res.string.app_name)
    val version = stringResource(Res.string.about_version, AppInfo.versionName)
    val builtOn = stringResource(Res.string.about_built_on)
    when {
        dev.cluvex.zedsecure.ui.noir.Noir.active -> dev.cluvex.zedsecure.ui.noir.NoirToolsAboutHero(name, version, builtOn)
        Glass.active -> GlassHero(name, version, builtOn)
        Bento.active -> BentoHero(name, version, builtOn)
        else -> PixelHero(name, version, builtOn)
    }
}

@Composable
private fun GlassHero(name: String, version: String, builtOn: String) {
    val c = Glass.colors
    val tile = RoundedCornerShape(26.dp)
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .glassCell(c, RoundedCornerShape(26.dp))
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(96.dp)
                .shadow(14.dp, tile, clip = false, ambientColor = Color(0xFFB44CFF).copy(alpha = 0.5f), spotColor = Color(0xFFB44CFF).copy(alpha = 0.5f))
                .clip(tile)
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xFF0C192C),
                        1f to Color(0xFF0C192C),
                    ),
                )
                .glassHighlight(tile, Color.White.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(Res.drawable.dani_logo), contentDescription = null, modifier = Modifier.size(96.dp).clip(tile))
        }
        Box(Modifier.size(6.dp))
        Text(name, style = GlassType.title2().copy(fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold), color = c.label)
        Text(version, style = GlassType.headline(), color = c.label2)
        Text(builtOn, style = GlassType.footnote(), color = c.label3, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BentoHero(name: String, version: String, builtOn: String) {
    val c = Bento.colors
    BentoCard(
        tone = c.tone(BentoToneKind.Stage),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
        motif = MaterialShapes.Cookie9Sided,
        motifSize = 220.dp,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(
            painterResource(Res.drawable.dani_logo),
            contentDescription = null,
            modifier = Modifier.size(72.dp),
        )
        Text(name, style = BentoType.display(), color = c.tone(BentoToneKind.Stage).content)
        Text(version, style = BentoType.rowTitle(), color = c.tone(BentoToneKind.Stage).content.copy(alpha = 0.86f))
        Text(builtOn, style = BentoType.body(), color = c.tone(BentoToneKind.Stage).content.copy(alpha = 0.72f))
    }
}

@Composable
private fun PixelHero(name: String, version: String, builtOn: String) {
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 24.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            painterResource(Res.drawable.dani_logo),
            contentDescription = null,
            modifier = Modifier.size(92.dp).clip(RoundedCornerShape(24.dp)),
        )
        Box(Modifier.size(6.dp))
        Text(
            name,
            style = MaterialTheme.typography.headlineMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            version,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            builtOn,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AboutFootnote(text: String) {
    val color = when {
        dev.cluvex.zedsecure.ui.noir.Noir.active -> dev.cluvex.zedsecure.ui.noir.Noir.colors.text3
        Glass.active -> Glass.colors.label3
        Bento.active -> Bento.colors.muted
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val style = when {
        dev.cluvex.zedsecure.ui.noir.Noir.active -> dev.cluvex.zedsecure.ui.noir.NoirType.caption(12.5.sp)
        Glass.active -> GlassType.footnote()
        Bento.active -> BentoType.body()
        else -> MaterialTheme.typography.bodySmall
    }
    Text(
        text,
        style = style,
        color = color,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 10.dp),
    )
}
