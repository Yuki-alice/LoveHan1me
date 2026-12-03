package lovehan1me.data.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import lovehan1me.core.constant.HanimeConstants
import lovehan1me.core.util.LogUtil
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.interceptor.canReplayAfterEchFailure
import lovehan1me.data.network.interceptor.hasExpiredRetryDeadline
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.dnsoverhttps.DnsOverHttps
import org.conscrypt.Conscrypt
import org.conscrypt.ConscryptNetworkSecurityPolicy
import org.conscrypt.DomainEncryptionMode
import org.conscrypt.EchRejectedException
import org.conscrypt.NetworkSecurityPolicy
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.Socket
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal expect fun createEchTrustManager(delegate: X509TrustManager): X509TrustManager

/** ECH for the site's HTTPS requests. OkHttp retains the origin URL and its HTTP state. */
internal object JvmEchTransport {
    private const val CLOUD_DOH = "https://cloudflare-dns.com/dns-query"
    private const val GOOGLE_DOH = "https://dns.google/resolve"
    private const val MAX_DNS_RESPONSE = 64 * 1024L
    private const val SHARED_CONFIG = "cloudflare-ech.com"
    private val json = Json { ignoreUnknownKeys = true }
    private val echParameter = Regex("""(?:^|\s)ech="?([A-Za-z0-9+/=]+)"?(?:\s|$)""")
    private val siteHosts = HanimeConstants.HANIME_HOSTNAME.map { it.removePrefix("www.") }.toSet()

    @Volatile
    private var active: Session? = null

    fun accepts(url: HttpUrl): Boolean = url.isHttps && url.port == 443 && isEchHost(url.host)

    private fun isEchHost(host: String): Boolean =
        host.lowercase().trimEnd('.').removePrefix("www.") in siteHosts

    @Synchronized
    fun reset() {
        active = null
    }

    @Synchronized
    private fun session(): Session {
        val endpoint = echGateDohUrl()
        val override = echGateEchB64()
        active?.takeIf { it.endpoint == endpoint && it.override == override }?.let { return it }
        val created = try {
            Session(endpoint, override)
        } catch (failure: Exception) {
            LogUtil.e("EchGate", "Cannot initialize Conscrypt ECH", failure)
            throw IOException("Cannot initialize Conscrypt ECH", failure)
        } catch (failure: LinkageError) {
            throw IOException("Cannot load Conscrypt ECH", failure)
        }
        active = created
        return created
    }

    fun proceed(chain: Interceptor.Chain, request: Request): Response {
        val session = session()
        val transport = chain.withDns(session.dns)
            .withSslSocketFactory(session.sockets, session.trust)
        return try {
            transport.proceed(request)
        } catch (failure: IOException) {
            if (generateSequence<Throwable>(failure) { it.cause }.none { it is EchRejectedException }) {
                LogUtil.e("EchGate", "Conscrypt ECH request failed for ${request.url.host}", failure)
                throw failure
            }
            session.invalidate(request.url.host)
            // A redirect may already have sent the original request before its next handshake.
            if (!canReplayAfterEchFailure(request.method, failure) ||
                chain.call().isCanceled() || request.hasExpiredRetryDeadline()
            ) throw failure
            transport.proceed(request)
        }
    }

    private class Session(val endpoint: String?, val override: String?) {
        private val provider = Conscrypt.newProvider()
        // OpenJDK's default trust manager can reject Conscrypt's TLS 1.3 GENERIC authType.
        // The Android provider leaves PKIX to the Android system trust manager.
        private val trustFactory = if (provider.getService("TrustManagerFactory", "PKIX") != null) {
            TrustManagerFactory.getInstance("PKIX", provider)
        } else {
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        }.apply { init(null as KeyStore?) }
        val trust = createEchTrustManager(trustFactory.trustManagers.filterIsInstance<X509TrustManager>().single())
        private val bootstrap = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .dns { host ->
                if (host == "cloudflare-dns.com") {
                    listOf(InetAddress.getByName("1.1.1.1"), InetAddress.getByName("1.0.0.1"))
                } else {
                    Dns.SYSTEM.lookup(host)
                }
            }
            .followRedirects(false)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
        private val cloudAddresses = DnsOverHttps.Builder()
            .client(bootstrap)
            .url(CLOUD_DOH.toHttpUrl())
            .build()
        private val configs = ConcurrentHashMap<String, Config>()
        private val configOverride = override?.let { decode(it) }

        val dns = Dns { host ->
            when {
                !isEchHost(host) -> HanimeDns.SHARED.lookup(host)
                SettingsRepository.useBuiltInHosts -> HanimeDns.SHARED.echFallbackAddresses(host)
                else -> runCatching { cloudAddresses.lookup(host) }.getOrNull()
                    ?.takeIf { it.isNotEmpty() } ?: HanimeDns.SHARED.echFallbackAddresses(host)
            }
        }

        val sockets = EchSocketFactory(
            SSLContext.getInstance("TLS", provider).apply { init(null, arrayOf(trust), null) }.socketFactory,
            ::config,
        )

        fun invalidate(host: String) {
            configs.remove(configSource(host))
        }

        private fun config(host: String): ByteArray {
            configOverride?.let { return it }
            val source = configSource(host)
            val now = System.nanoTime()
            configs[source]?.takeIf { it.expiresAt > now }?.let { return it.bytes }
            val record = listOfNotNull(endpoint, CLOUD_DOH, GOOGLE_DOH).distinct().firstNotNullOfOrNull {
                try {
                    query(it, source)
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                }
            } ?: throw SSLException("No ECH configuration for $host")
            configs[source] = record
            return record.bytes
        }

        private fun query(resolver: String, host: String): Config? {
            val url = resolver.toHttpUrl().newBuilder()
                .setQueryParameter("name", host)
                .setQueryParameter("type", "65")
                .build()
            val request = Request.Builder().url(url).header("Accept", "application/dns-json").build()
            return bootstrap.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val input = response.body.source()
                if (input.request(MAX_DNS_RESPONSE + 1)) return null
                val answer = json.decodeFromString<DnsReply>(input.readUtf8())
                if (answer.status != 0) return null
                answer.answers.firstNotNullOfOrNull {
                    if (it.type != 65 || !it.name.trimEnd('.').equals(host, ignoreCase = true)) {
                        return@firstNotNullOfOrNull null
                    }
                    val value = echParameter.find(it.data)?.groupValues?.get(1)
                        ?: return@firstNotNullOfOrNull null
                    val bytes = decode(value) ?: return@firstNotNullOfOrNull null
                    Config(bytes, System.nanoTime() + TimeUnit.SECONDS.toNanos(it.ttl.coerceIn(0, 300)))
                }
            }
        }

        // The primary site's HTTPS record can omit ech=. Its Cloudflare edge accepts the live
        // shared configuration while the connection still authenticates the requested host.
        private fun configSource(host: String): String =
            if (host == "hanime1.me" || host == "www.hanime1.me") SHARED_CONFIG else host

        private fun decode(value: String): ByteArray? {
            val bytes = runCatching { Base64.getDecoder().decode(value) }.getOrNull() ?: return null
            if (bytes.size < 6) return null
            val length = ((bytes[0].toInt() and 255) shl 8) or (bytes[1].toInt() and 255)
            return bytes.takeIf { length == bytes.size - 2 }
        }
    }

    // Keep public: Conscrypt discovers getNetworkSecurityPolicy via reflection.
    open class PolicyTrustManager(delegate: X509TrustManager) : X509TrustManager by delegate {
        fun getNetworkSecurityPolicy(): NetworkSecurityPolicy = policy

        private val policy = object : NetworkSecurityPolicy by ConscryptNetworkSecurityPolicy.getDefault() {
            override fun getDomainEncryptionMode(hostname: String?): DomainEncryptionMode =
                if (hostname != null && isEchHost(hostname)) DomainEncryptionMode.REQUIRED
                else DomainEncryptionMode.DISABLED
        }
    }

    private class EchSocketFactory(
        private val delegate: SSLSocketFactory,
        private val config: (String) -> ByteArray,
    ) : SSLSocketFactory() {
        override fun getDefaultCipherSuites(): Array<String> = delegate.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = delegate.supportedCipherSuites

        private fun prepare(socket: Socket, host: String): Socket {
            if (!isEchHost(host)) return socket
            return try {
                Conscrypt.setEchConfigList(socket as SSLSocket, config(host))
                socket
            } catch (failure: Exception) {
                runCatching { socket.close() }
                if (failure is IOException) throw failure
                throw SSLException("Cannot configure ECH for $host", failure)
            }
        }

        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket =
            prepare(delegate.createSocket(socket, host, port, autoClose), host)

        override fun createSocket(host: String, port: Int): Socket =
            prepare(delegate.createSocket(host, port), host)

        override fun createSocket(host: String, port: Int, address: InetAddress, localPort: Int): Socket =
            prepare(delegate.createSocket(host, port, address, localPort), host)

        override fun createSocket(address: InetAddress, port: Int): Socket =
            delegate.createSocket(address, port)

        override fun createSocket(address: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
            delegate.createSocket(address, port, local, localPort)
    }

    private data class Config(val bytes: ByteArray, val expiresAt: Long)

    @Serializable
    private data class DnsReply(
        @SerialName("Status") val status: Int,
        @SerialName("Answer") val answers: List<Answer> = emptyList(),
    )

    @Serializable
    private data class Answer(
        val name: String,
        val type: Int,
        @SerialName("TTL") val ttl: Long = 0,
        val data: String,
    )
}
