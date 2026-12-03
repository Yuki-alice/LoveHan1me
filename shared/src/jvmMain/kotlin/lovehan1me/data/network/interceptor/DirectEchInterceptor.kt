package lovehan1me.data.network.interceptor

import java.io.IOException
import java.net.Proxy
import java.security.cert.CertificateException
import javax.net.ssl.SSLPeerUnverifiedException
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.CF_EGRESS_HEADER
import lovehan1me.data.network.CloudflareProxyRoutes
import lovehan1me.data.network.HanimeProxySelector
import lovehan1me.data.network.JvmEchTransport
import lovehan1me.data.network.egress.AttemptOutcome
import lovehan1me.data.network.egress.EgressPurpose
import lovehan1me.data.network.egress.EgressReporter
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.NoRouteException
import lovehan1me.data.network.egress.RouteId
import lovehan1me.data.network.egress.RouteRegistry
import lovehan1me.data.network.egress.classifyDomain
import lovehan1me.data.network.egress.currentForceMode
import lovehan1me.data.network.egress.mirrorHostFor
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response

/** ECH changes only the TLS transport. The original URL, headers and OkHttp cookie policy remain in use. */
internal class DirectEchInterceptor(
    private val purpose: EgressPurpose,
    private val proceedEch: (Interceptor.Chain, Request) -> Response = JvmEchTransport::proceed,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val verificationEgress = original.header(CF_EGRESS_HEADER)
        val request = if (verificationEgress == null) original
            else original.newBuilder().removeHeader(CF_EGRESS_HEADER).build()
        val verifiedProxy = CloudflareProxyRoutes.resolve(verificationEgress, request.url)
        val requestPurpose = request.tag(EgressPurpose::class.java) ?: purpose
        val domain = classifyDomain(request.url.toString(), requestPurpose)
        val force = currentForceMode(domain)
        val selector = HanimeProxySelector.SHARED
        val purposeSelector = selector.forPurpose(requestPurpose)
        val uri = request.url.toUri()
        val proxies = if (verifiedProxy != null) listOf(verifiedProxy) else when (force) {
            ForceMode.ForceDirect -> listOf(Proxy.NO_PROXY)
            ForceMode.ForceProxy -> selector.configuredProxies(uri).filter { it.type() != Proxy.Type.DIRECT }
                .ifEmpty { throw NoRouteException(domain, "No configured proxy for ${request.url.host}") }
            else -> purposeSelector.select(uri)
        }
        val defaultChain = if (verifiedProxy != null) chain.withProxy(verifiedProxy) else when (force) {
            ForceMode.ForceDirect -> chain.withProxy(Proxy.NO_PROXY)
            ForceMode.ForceProxy -> chain.withProxy(proxies.first())
            else -> chain.withProxySelector(purposeSelector)
        }
        val replayable = request.method == "GET" || request.method == "HEAD"
        val transportChain = if (replayable) defaultChain else defaultChain.withRetryOnConnectionFailure(false)

        val eligible = force == ForceMode.Auto &&
            runCatching { SettingsRepository.useEchGate }.getOrDefault(false) &&
            JvmEchTransport.accepts(request.url) &&
            proxies.isNotEmpty() && proxies.all { it.type() == Proxy.Type.DIRECT } &&
            !RouteRegistry.healthOf(domain).isOpen(RouteId.Gate, System.currentTimeMillis())
        val mirror = mirrorHostFor(request.url.host)
        if (eligible) {
            val start = System.nanoTime()
            try {
                val response = proceedEch(transportChain, request)
                EgressReporter.report(domain, RouteId.Gate, AttemptOutcome.Success, elapsedMs(start), mirror = mirror)
                return response
            } catch (error: IOException) {
                if (chain.call().isCanceled()) throw error
                EgressReporter.report(domain, RouteId.Gate, AttemptOutcome.TransportError, elapsedMs(start), mirror = mirror)
                if (!canReplayAfterEchFailure(request.method, error) || request.hasExpiredRetryDeadline()) {
                    throw error
                }
            }
        }

        val start = System.nanoTime()
        try {
            val response = transportChain.proceed(request)
            EgressReporter.report(domain, RouteId.Default, AttemptOutcome.Success, elapsedMs(start), mirror = mirror)
            return response
        } catch (error: IOException) {
            if (!chain.call().isCanceled()) {
                EgressReporter.report(domain, RouteId.Default, AttemptOutcome.TransportError, -1, mirror = mirror)
            }
            throw error
        }
    }

    private fun elapsedMs(start: Long): Long = (System.nanoTime() - start) / 1_000_000
}

internal fun canReplayAfterEchFailure(method: String, error: IOException): Boolean =
    (method == "GET" || method == "HEAD") && generateSequence<Throwable>(error) { it.cause }
        .none { it is CertificateException || it is SSLPeerUnverifiedException }

internal fun Request.hasExpiredRetryDeadline(): Boolean =
    tag(RetryDeadline::class.java)?.let { System.nanoTime() - it.deadlineNanos >= 0 } ?: false
