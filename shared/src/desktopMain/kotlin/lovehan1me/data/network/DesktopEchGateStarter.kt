package lovehan1me.data.network

import lovehan1me.core.constant.HanimeConstants
import lovehan1me.core.util.LogUtil
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** 解包并管理桌面端 Rust ECH 网关。启动时机由 [EchGateRuntime] 决定。 */
object DesktopEchGateStarter : EchGateStarter {
    private const val TAG = "EchGate"
    private const val READY_ADDRESS_PREFIX = "${EchGateContract.READY_PREFIX} 127.0.0.1:"

    @Volatile
    private var process: Process? = null
    private val shutdownHookRegistered = AtomicBoolean(false)

    override fun start(): Boolean {
        if (EchGate.port > 0 || process != null) return true
        val executable = executableName(System.getProperty("os.name", ""))
        val resource = "/native/echgate/$executable"
        val proc = runCatching {
            val exe = extractExecutable(resource, executable)
            val args = buildList {
                add(exe.toString())
                add(EchGateContract.FLAG_LISTEN)
                add("127.0.0.1:0")
                add(EchGateContract.FLAG_CF_HOSTS)
                add(HanimeConstants.HANIME_HOSTNAME.joinToString(","))
                add(EchGateContract.FLAG_TIMEOUT)
                add("${echGateTimeoutSec()}s")
                echGateUpstreamProxy()?.let { add(EchGateContract.FLAG_UPSTREAM_PROXY); add(it) }
                echGateDohUrl()?.let { add(EchGateContract.FLAG_DOH); add(it) }
                echGateEchB64()?.let { add(EchGateContract.FLAG_ECH_B64); add(it) }
            }
            ProcessBuilder(args).redirectErrorStream(true).start()
        }.onFailure {
            if (EchGate.status is EchGateStatus.Starting) {
                EchGate.publish(EchGateStatus.Failed("网关进程启动失败"))
            }
            LogUtil.w(TAG, "启动 ECH 网关失败：${it.message}")
        }.getOrNull() ?: return false

        val adopted = synchronized(this) {
            if (EchGate.status !is EchGateStatus.Starting || process != null) false
            else {
                process = proc
                true
            }
        }
        if (!adopted) {
            terminate(proc)
            return process != null
        }
        if (shutdownHookRegistered.compareAndSet(false, true)) {
            runCatching { Runtime.getRuntime().addShutdownHook(Thread({ stop() }, "echgate-shutdown")) }
        }
        monitor(proc)
        return true
    }

    private fun monitor(proc: Process) {
        thread(isDaemon = true, name = "echgate-monitor") {
            var port: Int? = null
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val boundPort = if (port == null) readyPort(line) else null
                        if (boundPort != null) {
                            port = boundPort
                            val published = synchronized(this@DesktopEchGateStarter) {
                                process === proc && EchGateRuntime.publishRunningIfStillStarting(boundPort)
                            }
                            if (published) {
                                LogUtil.i(TAG, "ECH 网关就绪：$line")
                            }
                        } else if (EchGateContract.isErrorPage(line) || EchGateContract.isDiagnosticLine(line)) {
                            LogUtil.i(TAG, line)
                        } else {
                            LogUtil.d(TAG, line)
                        }
                    }
                }
            }.onFailure {
                LogUtil.w(TAG, "ECH 网关监听异常：${it.message}")
            }
            val owned = synchronized(this@DesktopEchGateStarter) {
                if (process !== proc) return@synchronized false
                process = null
                EchGate.publish(EchGate.status.onProcessOutputEnded())
                true
            }
            if (owned) {
                if (proc.isAlive) terminate(proc)
                LogUtil.w(TAG, "ECH 网关已退出（port=$port）")
            }
        }
    }

    override fun stop() {
        val proc = synchronized(this) {
            val current = process ?: return
            process = null
            current
        }
        terminate(proc)
    }

    private fun terminate(proc: Process) {
        runCatching { proc.outputStream.close() }
        runCatching { proc.waitFor(3, TimeUnit.SECONDS) }
        if (proc.isAlive) runCatching { proc.destroyForcibly() }
    }

    internal fun executableName(osName: String): String =
        if (osName.startsWith("Windows", ignoreCase = true)) "echgate.exe" else "echgate"

    internal fun readyPort(line: String): Int? {
        if (!line.startsWith(READY_ADDRESS_PREFIX)) return null
        val port = line.substring(READY_ADDRESS_PREFIX.length)
        if (port.any { it !in '0'..'9' }) return null
        return port.toIntOrNull()?.takeIf { it in 1..65535 }
    }

    /**
     * 把 jar 里的网关解包到 `~/.lovehan1me/runtime/echgate-<sha256前8>/`。
     *
     * 按内容哈希建目录：换了网关版本就换目录，不会顶掉正在运行的那一份
     * （Windows 上覆盖一个正在执行的 exe 会失败）。
     */
    private fun extractExecutable(resource: String, exeName: String): Path {
        val bytes = DesktopEchGateStarter::class.java.getResourceAsStream(resource)?.use { it.readBytes() }
            ?: error("应用包中缺少 ECH 网关组件（$resource）")

        val hash = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .take(8)
            .joinToString("") { "%02x".format(it) }

        val dir = runtimeDir().resolve("echgate-$hash")
        val exe = dir.resolve(exeName)
        if (Files.isRegularFile(exe)) return exe

        Files.createDirectories(dir)
        Files.copy(bytes.inputStream(), exe, StandardCopyOption.REPLACE_EXISTING)
        exe.toFile().setExecutable(true)
        return exe
    }

    private fun runtimeDir(): Path =
        Path.of(System.getProperty("user.home"), ".lovehan1me", "runtime")
}
