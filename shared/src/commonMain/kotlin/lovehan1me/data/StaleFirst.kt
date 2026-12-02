package lovehan1me.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import lovehan1me.core.domain.source.StaleOrFresh

/** 缓存读失败时继续拉取网络。协程取消时停止整条链。 */
internal fun <S, F> staleFirstFlow(
    readStale: suspend () -> S?,
    network: Flow<F>,
): Flow<StaleOrFresh<S, F>> = flow {
    val cached = try {
        readStale()
    } catch (canceled: CancellationException) {
        throw canceled
    } catch (_: Exception) {
        null
    }
    cached?.let { emit(StaleOrFresh.Stale(it)) }
    network.collect { emit(StaleOrFresh.Fresh(it)) }
}
