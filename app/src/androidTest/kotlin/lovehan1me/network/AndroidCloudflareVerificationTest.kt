package lovehan1me.network

import android.content.Intent
import android.net.ConnectivityManager
import android.util.Base64
import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.ProxySelector
import java.net.URI
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import lovehan1me.core.domain.model.ProxyMode
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.data.NetworkRepo
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.ServiceCreator
import lovehan1me.ui.activity.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import okhttp3.Request

@RunWith(AndroidJUnit4::class)
class AndroidCloudflareVerificationTest {

    @Test
    fun directWebViewClearanceResumesTheOriginalRequest() = verify(ProxyType.Direct)

    @Test
    fun httpProxyCarriesChallengeWebViewAndOriginalRetryEvenIfSettingsChange() = verify(ProxyType.Http)

    @Test
    fun socks5ProxyCarriesChallengeWebViewAndOriginalRetry() = verify(ProxyType.Socks)

    @Test
    fun systemPacCarriesChallengeWebViewAndOriginalRetry() {
        // The device PAC script routes the fixture host to this port. A real device
        // PAC configuration is required so this covers Android's proxy selector.
        val port = InstrumentationRegistry.getArguments().getString("pacFixturePort")?.toIntOrNull()
        assumeTrue("Configure a PAC script on the isolated emulator first", port != null)
        verify(ProxyType.System, requireNotNull(port))
    }

    @Test
    fun systemPacDirectRuleKeepsBothClientsDirect() {
        val arguments = InstrumentationRegistry.getArguments()
        val port = arguments.getString("pacFixturePort")?.toIntOrNull()
        assumeTrue("Configure an HTTPS fixture and Android PAC script first",
            port != null && arguments.getString("fixturePkcs12") != null)
        verify(ProxyType.System, requireNotNull(port), pacDirect = true)
    }

    @Test
    fun observeOnlineCloudflareResponse() {
        val url = InstrumentationRegistry.getArguments().getString("cfOnlineUrl")
        assumeTrue("Supply a public read-only origin URL", !url.isNullOrBlank())
        runBlocking {
            val previous = SettingsRepository.current
            SettingsRepository.update {
                it.copy(proxyType = ProxyType.Direct, egressForceMode = "Auto",
                    useEchGate = true, perDomainForceMode = emptyMap())
            }
            try {
                val request = Request.Builder().url(requireNotNull(url)).header("Cache-Control", "no-cache").build()
                ServiceCreator.hClient.newCall(request).execute().use {
                    val headerChallenge = it.header("cf-mitigated") == "challenge"
                    val bodyChallenge = !it.isSuccessful && it.peekBody(65_536).string().contains("Just a moment")
                    println("CF_LIVE status=${it.code} challenge=${headerChallenge || bodyChallenge}")
                }
            } finally {
                SettingsRepository.update { previous }
            }
        }
    }

    private fun verify(proxyType: ProxyType, pacPort: Int? = null, pacDirect: Boolean = false) = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val originalSettings = SettingsRepository.current
        val testKey = InstrumentationRegistry.getArguments().getString("fixturePkcs12")
        val proxied = proxyType != ProxyType.Direct && !pacDirect
        val targetHost = when {
            pacDirect -> "127.0.0.3"
            proxied && (testKey != null || pacPort != null) -> "127.0.0.2"
            else -> "127.0.0.1"
        }
        ChallengeFixture(testKey, targetHost, proxyType == ProxyType.Socks, pacPort).use { fixture ->
            SettingsRepository.update {
                it.copy(
                    useCustomMirrorSite = true,
                    customMirrorSite = fixture.origin,
                    usageNoticeAccepted = true,
                    proxyType = proxyType,
                    proxyIp = if (proxied && pacPort == null) "127.0.0.1" else "",
                    proxyPort = if (proxied && pacPort == null) fixture.proxyPort else -1,
                    proxyMode = ProxyMode.Global,
                    // Only the plain HTTP fixture needs to force the proxy for 127.0.0.1.
                    egressForceMode = if (proxied && testKey == null && pacPort == null) "ForceProxy" else "Auto",
                    perDomainForceMode = emptyMap(),
                    useEchGate = false,
                    cfCookies = emptyMap(),
                )
            }
            val activity = instrumentation.startActivitySync(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            try {
                if (pacPort != null) withTimeout(30_000) {
                    val connectivity = context.getSystemService(ConnectivityManager::class.java)
                    // Initialize OkHttp before PAC is available to exercise runtime PAC changes.
                    ServiceCreator.hClient.connectionPool.evictAll()
                    println("PAC_FIXTURE_READY")
                    val expected = if (pacDirect) Proxy.Type.DIRECT else Proxy.Type.HTTP
                    while (connectivity?.defaultProxy?.pacFileUrl?.toString().isNullOrBlank() ||
                        ProxySelector.getDefault()?.select(URI(fixture.origin)).orEmpty()
                            .firstOrNull()?.type() != expected
                    ) delay(200)
                }
                instrumentation.runOnMainSync {
                    CookieManager.getInstance().setCookie(fixture.origin, "cf_clearance=; Max-Age=0; Path=/")
                }
                val result = async { NetworkRepo.getComments("video", "cf-test").first() }
                withTimeout(60_000) { fixture.browserArrived.await() }
                assertFalse("The original call finished before verification", result.isCompleted)
                if (pacPort != null && !pacDirect &&
                    InstrumentationRegistry.getArguments().getString("changePacDuringVerification") == "true"
                ) {
                    println("PAC_FIXTURE_BROWSER_READY")
                    withTimeout(30_000) {
                        val connectivity = context.getSystemService(ConnectivityManager::class.java)
                        while (connectivity?.defaultProxy?.pacFileUrl?.lastPathSegment != "direct.pac" ||
                            ProxySelector.getDefault()?.select(URI(fixture.origin)).orEmpty()
                                .firstOrNull()?.type() != Proxy.Type.DIRECT
                        ) delay(200)
                    }
                } else if (proxied) {
                    SettingsRepository.update { it.copy(proxyType = ProxyType.Direct, egressForceMode = "Auto") }
                }
                fixture.finishChallenge.complete(Unit)
                val continued = withTimeout(60_000) { result.await() }
                assertTrue("Expected the original API call to succeed after verification: $continued",
                    continued is WebsiteState.Success)
                val requests = fixture.requests.toList()
                assertEquals(listOf(false, true, false), requests.map { it.browser })
                assertEquals(List(3) { proxied }, requests.map { it.proxied })
                assertEquals(List(3) { "/loadComment?type=video&id=cf-test" }, requests.map { it.target })
                assertEquals(listOf(false, false, true), requests.map { it.hasClearance })
                assertTrue(requests.none { it.hasInternalHeader })
            } finally {
                fixture.finishChallenge.complete(Unit)
                instrumentation.runOnMainSync {
                    CookieManager.getInstance().setCookie(fixture.origin, "cf_clearance=; Max-Age=0; Path=/")
                    activity.finish()
                }
                SettingsRepository.update { originalSettings }
            }
        }
    }

    private class ChallengeFixture(
        testKey: String?,
        private val targetHost: String,
        private val socks: Boolean,
        pacPort: Int?,
    ) : Closeable {
        data class Seen(
            val target: String,
            val proxied: Boolean,
            val browser: Boolean,
            val hasClearance: Boolean,
            val hasInternalHeader: Boolean,
        )

        private val loopback = InetAddress.getByName("127.0.0.1")
        private val tls = testKey?.let {
            // The optional fixture certificate is trusted only by the isolated test device.
            val password = "local-fixture".toCharArray()
            val keys = KeyStore.getInstance("PKCS12").apply {
                Base64.decode(it, Base64.DEFAULT).inputStream().use { input -> load(input, password) }
            }
            val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(keys, password)
            }
            SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        }
        private val targetAddress = InetAddress.getByName(targetHost)
        private val site = tls?.serverSocketFactory?.createServerSocket(0, 8, targetAddress)
            ?: ServerSocket(0, 8, targetAddress)
        private val proxy = ServerSocket().apply {
            reuseAddress = true
            bind(java.net.InetSocketAddress(loopback, pacPort ?: 0), 8)
        }
        private val workers = Executors.newCachedThreadPool()
        private val clearance = "cf_clearance=android-test-clearance"
        val origin = "${if (tls == null) "http" else "https"}://$targetHost:${site.localPort}/"
        val proxyPort: Int = proxy.localPort
        val browserArrived = CompletableDeferred<Unit>()
        val finishChallenge = CompletableDeferred<Unit>()
        val requests = CopyOnWriteArrayList<Seen>()

        init {
            accept(site, proxied = false)
            accept(proxy, proxied = true)
        }

        private fun accept(server: ServerSocket, proxied: Boolean) {
            workers.execute {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    workers.execute {
                        client.use { socket ->
                            try {
                                socket.soTimeout = 10_000
                                if (proxied && socks) {
                                    if (!acceptSocks5(socket)) return@use
                                    if (tls != null) {
                                        respondTls(socket)
                                        return@use
                                    }
                                }
                                respond(socket, proxied)
                            } catch (_: IOException) {
                                // WebView may speculatively connect and then close the socket.
                            }
                        }
                    }
                }
            }
        }

        private fun respond(socket: Socket, proxied: Boolean) {
            socket.soTimeout = 10_000
            val input = socket.getInputStream().bufferedReader()
            val requestLine = input.readLine()?.split(' ', limit = 3) ?: return
            val rawTarget = requestLine.getOrNull(1) ?: return
            val target = if (rawTarget.startsWith('/')) rawTarget
                else "/" + rawTarget.substringAfter("://").substringAfter('/')
            val headers = buildMap {
                while (true) {
                    val line = input.readLine()?.takeIf(String::isNotBlank) ?: break
                    put(line.substringBefore(':').lowercase(), line.substringAfter(':').trim())
                }
            }
            if (requestLine[0] == "CONNECT") {
                if (!proxied || tls == null || rawTarget != "$targetHost:${site.localPort}") return
                socket.getOutputStream().apply {
                    write("HTTP/1.1 200 Connection Established\r\n\r\n".encodeToByteArray())
                    flush()
                }
                respondTls(socket)
                return
            }
            if (!target.startsWith("/loadComment?")) {
                send(socket, "404 Not Found", "text/plain", "")
                return
            }
            val browser = headers["accept"]?.contains("text/html") == true
            val hasClearance = headers["cookie"].orEmpty().split("; ").any { it == clearance }
            requests += Seen(target, proxied, browser, hasClearance,
                "x-lovehan1me-internal-verification-egress" in headers)
            when {
                browser -> {
                    browserArrived.complete(Unit)
                    runBlocking { withTimeout(60_000) { finishChallenge.await() } }
                    send(socket, "200 OK", "text/html", "<html><title>Verified</title><body>Verified</body></html>",
                        "Set-Cookie: $clearance; Path=/; HttpOnly")
                }
                hasClearance -> send(socket, "200 OK", "application/json", """{"comments":""}""")
                else -> send(socket, "403 Forbidden", "text/html", "<html><title>Just a moment</title></html>",
                    "cf-mitigated: challenge")
            }
        }

        private fun respondTls(socket: Socket) {
            val tunnel = requireNotNull(tls).socketFactory
                .createSocket(socket, targetHost, site.localPort, true) as SSLSocket
            tunnel.use {
                it.useClientMode = false
                respond(it, proxied = true)
            }
        }

        private fun acceptSocks5(socket: Socket): Boolean {
            val input = DataInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            if (input.readUnsignedByte() != 5) return false
            val methods = ByteArray(input.readUnsignedByte()).also(input::readFully)
            if (0.toByte() !in methods) return false
            output.write(byteArrayOf(5, 0))
            output.flush()
            if (input.readUnsignedByte() != 5 || input.readUnsignedByte() != 1 || input.readUnsignedByte() != 0) {
                return false
            }
            val host = when (input.readUnsignedByte()) {
                1 -> InetAddress.getByAddress(ByteArray(4).also(input::readFully)).hostAddress
                3 -> ByteArray(input.readUnsignedByte()).also(input::readFully).decodeToString()
                4 -> InetAddress.getByAddress(ByteArray(16).also(input::readFully)).hostAddress
                else -> return false
            }
            val targetPort = input.readUnsignedShort()
            // The app can have unrelated background requests while this fixture is active.
            val accepted = host == targetHost && targetPort == site.localPort
            output.write(byteArrayOf(5, if (accepted) 0 else 2, 0, 1, 127, 0, 0, 1, 0, 0))
            output.flush()
            return accepted
        }

        private fun send(socket: Socket, status: String, type: String, body: String, extra: String? = null) {
            val bytes = body.encodeToByteArray()
            socket.getOutputStream().apply {
                write(buildString {
                    append("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n")
                    append("Cache-Control: no-store\r\nConnection: close\r\n")
                    if (extra != null) append("$extra\r\n")
                    append("\r\n")
                }.encodeToByteArray())
                write(bytes)
                flush()
            }
        }

        override fun close() {
            site.close()
            proxy.close()
            workers.shutdownNow()
        }
    }
}
