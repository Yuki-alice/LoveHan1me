package lovehan1me.app.navigation.main

import androidx.lifecycle.ViewModel

internal class MainNavigationViewModel : ViewModel() {
    val backStack = TopLevelBackStack<HanimeScreen>(HomeRoute)
}
