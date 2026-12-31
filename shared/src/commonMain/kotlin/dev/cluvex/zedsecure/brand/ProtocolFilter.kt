package dev.cluvex.zedsecure.brand

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.cluvex.zedsecure.domain.config.VpnProfile

/** Protocol families shown as filter chips above the server list. */
enum class ProtocolFamily(val label: String) {
    All("All"), Vless("VLESS"), Vmess("VMess"), Trojan("Trojan"), Shadowsocks("Shadowsocks"),
    Hysteria2("Hysteria2"), WireGuard("WireGuard"), OpenVpn("OpenVPN"), Other("Other");

    fun matches(profile: VpnProfile): Boolean = this == All || of(profile) == this

    companion object {
        fun of(profile: VpnProfile): ProtocolFamily {
            val p = (profile.protocol + " " + profile.transportLabel).lowercase()
            return when {
                p.startsWith("vless") -> Vless
                p.startsWith("vmess") -> Vmess
                p.startsWith("trojan") -> Trojan
                p.startsWith("shadowsocks") || p.startsWith("ss ") || p == "ss" -> Shadowsocks
                p.startsWith("hysteria") || p.startsWith("hy2") -> Hysteria2
                p.startsWith("wireguard") || p.startsWith("wg") || p.startsWith("awg") || p.contains("amnezia") -> WireGuard
                p.contains("openvpn") || p.startsWith("ovpn") -> OpenVpn
                else -> Other
            }
        }

        fun byName(name: String): ProtocolFamily = entries.firstOrNull { it.name == name } ?: All
    }
}

@Composable
fun ProtocolFilterChips(
    profiles: List<VpnProfile>,
    selected: ProtocolFamily,
    onSelect: (ProtocolFamily) -> Unit,
    modifier: Modifier = Modifier,
) {
    val present = profiles.map { ProtocolFamily.of(it) }.toSet()
    val families = ProtocolFamily.entries.filter { it == ProtocolFamily.All || it in present || it == selected }
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        families.forEach { family ->
            FilterChip(
                selected = family == selected,
                onClick = { onSelect(family) },
                label = { Text(family.label) },
            )
        }
    }
}
