package lovehan1me.app.navigation.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import lovehan1me.data.login
import lovehan1me.feature.login.ManualInputCookiesScreen
import kotlinx.coroutines.launch

@Composable
fun ManualCookiesRouteScreen(
    onBack: () -> Unit,
    onLoginSucceeded: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    ManualInputCookiesScreen(
        onBack = onBack,
        onCookieScanned = { cookie ->
            scope.launch {
                login(cookie)
                onLoginSucceeded()
            }
        },
    )
}
