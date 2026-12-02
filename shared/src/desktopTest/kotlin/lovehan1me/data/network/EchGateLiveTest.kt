package lovehan1me.data.network

import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 公网协议验证，默认跳过。
 *
 * 先构建 `:desktopApp:buildEchGate`，再设置 `HAN1ME_ECHGATE_LIVE=1`
 * 运行 `:shared:desktopTest --tests '*EchGateLiveTest*'`。
 */
class EchGateLiveTest {
    @Test
    fun `服务端确认 ECH 握手已接受`() = withGateway { port ->
        val client = client(Proxy.NO_PROXY)
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/cdn-cgi/trace")
            .header("X-Ech-Target", "cloudflare-ech.com")
            .build()
        client.newCall(request).execute().use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body.string().lineSequence().any { it == "sni=encrypted" })
        }
    }

    @Test
    fun `CONNECT 保留客户端到站点的 TLS`() = withGateway { port ->
        val client = client(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", port)))
        val request = Request.Builder().url("https://example.com/").build()
        client.newCall(request).execute().use { response ->
            assertEquals(200, response.code)
            assertEquals("example.com", response.request.url.host)
        }
    }

    @Test
    fun `网关完整转发 Range 响应`() = withGateway { port ->
        val client = client(Proxy.NO_PROXY)
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/maven2/org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar")
            .header("X-Ech-Target", "repo.maven.apache.org")
            .header("Range", "bytes=0-9")
            .build()
        client.newCall(request).execute().use { response ->
            assertEquals(206, response.code)
            assertEquals("bytes 0-9/673587", response.header("Content-Range"))
            assertEquals(10, response.body.bytes().size)
        }
    }

    private fun client(proxy: Proxy): OkHttpClient = OkHttpClient.Builder()
        .proxy(proxy)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun withGateway(verify: (Int) -> Unit) {
        Assume.assumeTrue("设置 HAN1ME_ECHGATE_LIVE=1 以运行公网验证", System.getenv("HAN1ME_ECHGATE_LIVE") == "1")
        val name = DesktopEchGateStarter.executableName(System.getProperty("os.name", ""))
        val exe = listOf("..", ".").map { File(it, "desktopApp/build/native/echgate/release/$name") }
            .firstOrNull { it.isFile && it.canExecute() }
            ?: error("请先运行 :desktopApp:buildEchGate")
        val proc = ProcessBuilder(
            exe.absolutePath,
            "--listen", "127.0.0.1:0",
            "--doh", "https://cloudflare-dns.com/dns-query",
            "--cf-hosts", "cloudflare-ech.com",
        ).redirectErrorStream(true).start()

        val ready = CompletableFuture<Int>()
        thread(isDaemon = true, name = "echgate-live-output") {
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    println(line)
                    DesktopEchGateStarter.readyPort(line)?.let { ready.complete(it) }
                }
            }
            ready.completeExceptionally(IllegalStateException("网关在就绪前退出"))
        }
        try {
            verify(ready.get(10, TimeUnit.SECONDS))
        } finally {
            proc.outputStream.close()
            if (!proc.waitFor(3, TimeUnit.SECONDS)) proc.destroyForcibly()
        }
    }
}
