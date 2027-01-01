package dev.cluvex.zedsecure.brand

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.dani_fail_body_desktop
import dev.cluvex.zedsecure.shared.resources.dani_fail_body_mobile
import dev.cluvex.zedsecure.shared.resources.dani_fail_close
import dev.cluvex.zedsecure.shared.resources.dani_fail_other
import dev.cluvex.zedsecure.shared.resources.dani_fail_retry
import dev.cluvex.zedsecure.shared.resources.dani_fail_title
import dev.cluvex.zedsecure.ui.platform.LocalPlatform
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Dan.vpn 1.0.5: help dialog when a connection fails (Error) or hangs in Connecting for too long:
 * toggle airplane mode / reconnect Wi-Fi or data, then Retry or try another server.
 */
object DaniConnectHelp {
    /** Connecting longer than this counts as a timeout. */
    const val TIMEOUT_MS = 60_000L
}

@Composable
fun DaniConnectHelpHost(
    onToggleConnection: () -> Unit,
    onOtherServer: () -> Unit,
) {
    val status by VpnManager.status.collectAsState()
    val state = status.state
    var show by remember { mutableStateOf(false) }
    var shownFor by remember { mutableIntStateOf(-1) }
    val session = status.sessionId
    LaunchedEffect(state, session) {
        when (state) {
            ConnectionState.Error -> if (shownFor != session) {
                shownFor = session
                show = true
                println("Dan.vpn: connect help shown (error)")
            }
            ConnectionState.Connecting -> {
                delay(DaniConnectHelp.TIMEOUT_MS)
                if (VpnManager.status.value.state == ConnectionState.Connecting && shownFor != session) {
                    shownFor = session
                    show = true
                    println("Dan.vpn: connect help shown (timeout)")
                }
            }
            ConnectionState.Connected -> show = false
            else -> Unit
        }
    }
    if (!show) return
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { show = false },
        title = { Text(stringResource(Res.string.dani_fail_title), fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(stringResource(if (platform.isComputer) Res.string.dani_fail_body_desktop else Res.string.dani_fail_body_mobile))
                Spacer(Modifier.height(4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                show = false
                val s = VpnManager.status.value.state
                if (s == ConnectionState.Connecting || s == ConnectionState.Reconnecting) {
                    // Stop the stuck attempt, then start again.
                    onToggleConnection()
                    scope.launch {
                        var waited = 0
                        while (VpnManager.status.value.state.isActive && waited < 6_000) { delay(200); waited += 200 }
                        onToggleConnection()
                    }
                } else {
                    onToggleConnection()
                }
            }) { Text(stringResource(Res.string.dani_fail_retry)) }
        },
        dismissButton = {
            Column {
                TextButton(onClick = {
                    show = false
                    val s = VpnManager.status.value.state
                    if (s == ConnectionState.Connecting || s == ConnectionState.Reconnecting) onToggleConnection()
                    onOtherServer()
                }) { Text(stringResource(Res.string.dani_fail_other)) }
                TextButton(onClick = { show = false }) { Text(stringResource(Res.string.dani_fail_close)) }
            }
        },
    )
}
