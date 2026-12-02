package lovehan1me.core.domain.home

import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import lovehan1me.core.domain.exception.LoginStateExpiredException
import lovehan1me.core.domain.model.HomePage
import lovehan1me.core.domain.source.HomePageSource
import lovehan1me.core.domain.source.StaleOrFresh
import lovehan1me.core.domain.state.WebsiteState

internal class LoadHomePage(
    private val source: HomePageSource,
    private val repository: HomeRepository,
) {
    operator fun invoke(includeCache: Boolean) =
        flow<StaleOrFresh<HomePage, WebsiteState<HomePage>>> {
            emitAll(source.loadHome(includeCache))
        }.onEach { update ->
            if (update is StaleOrFresh.Fresh) {
                when (val page = update.value) {
                    is WebsiteState.Success -> repository.saveSession(page.info)
                    is WebsiteState.Error -> if (page.throwable is LoginStateExpiredException) {
                        repository.clearExpiredSession()
                    }
                    WebsiteState.Loading -> Unit
                }
            }
        }.catch { emit(StaleOrFresh.Fresh(WebsiteState.Error(it))) }
}
