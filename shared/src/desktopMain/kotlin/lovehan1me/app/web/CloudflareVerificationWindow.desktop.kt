package lovehan1me.app.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import lovehan1me.Res
import lovehan1me.cf_desktop_browser_failed
import lovehan1me.cf_desktop_browser_session
import lovehan1me.cf_desktop_window_failed
import lovehan1me.cf_desktop_window_invalid
import lovehan1me.cf_desktop_window_opening
import lovehan1me.cf_manual_open_browser
import lovehan1me.close
import lovehan1me.complete_cloudflare_verification
import lovehan1me.data.network.CloudflareChallenges
import lovehan1me.retry
import org.jetbrains.compose.resources.stringResource
import java.awt.Desktop

@Composable
fun CloudflareVerificationWindow(url: String, host: String, onClose: () -> Unit) {
    val address = remember(url, host) { DesktopSiteVerification.address(url, host) }
    val currentOnClose by rememberUpdatedState(onClose)
    val scope = rememberCoroutineScope()
    var attempt by remember(url, host) { mutableIntStateOf(0) }
    var phase by remember(url, host) { mutableStateOf(VerificationPhase.Opening) }
    var solved by remember(url, host) { mutableStateOf(false) }
    var browserFailed by remember(url, host) { mutableStateOf(false) }
    var openingSystemBrowser by remember(url, host) { mutableStateOf(false) }

    DisposableEffect(address, host) {
        onDispose { if (!solved) CloudflareChallenges.abandoned(host) }
    }

    LaunchedEffect(address, host, attempt) {
        if (address == null) {
            CloudflareChallenges.abandoned(host)
            return@LaunchedEffect
        }

        phase = VerificationPhase.Opening
        val result = DesktopSiteVerification.open(address) {
            phase = VerificationPhase.Browsing
        }
        when (result) {
            DesktopSiteVerification.Result.Closed -> currentOnClose()
            DesktopSiteVerification.Result.Failed -> phase = VerificationPhase.Failed
            is DesktopSiteVerification.Result.Verified -> {
                if (DesktopSiteVerification.persist(host, result)) {
                    solved = true
                    currentOnClose()
                } else {
                    phase = VerificationPhase.Failed
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(Res.string.complete_cloudflare_verification),
            style = MaterialTheme.typography.titleLarge,
        )
        val message = when {
            address == null -> Res.string.cf_desktop_window_invalid
            phase == VerificationPhase.Opening -> Res.string.cf_desktop_window_opening
            phase == VerificationPhase.Browsing -> Res.string.cf_desktop_browser_session
            else -> Res.string.cf_desktop_window_failed
        }
        Text(stringResource(message))

        if (address != null && phase == VerificationPhase.Failed) {
            Button(enabled = !openingSystemBrowser, onClick = {
                browserFailed = false
                attempt++
            }) {
                Text(stringResource(Res.string.retry))
            }
            TextButton(enabled = !openingSystemBrowser, onClick = {
                openingSystemBrowser = true
                scope.launch {
                    browserFailed = !withContext(Dispatchers.IO) {
                        runCatching { Desktop.getDesktop().browse(address) }.isSuccess
                    }
                    openingSystemBrowser = false
                    if (!browserFailed) currentOnClose()
                }
            }) {
                Text(stringResource(Res.string.cf_manual_open_browser))
            }
            if (browserFailed) Text(stringResource(Res.string.cf_desktop_browser_failed))
        }

        TextButton(onClick = onClose) {
            Text(stringResource(Res.string.close))
        }
    }
}

private enum class VerificationPhase { Opening, Browsing, Failed }
