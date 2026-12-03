package lovehan1me.app.web

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import lovehan1me.core.util.LogUtil
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.CF_CLEARANCE_NAME
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

internal object DesktopSiteVerification {
    private const val maxUrlBytes = 8192
    private const val startupTimeoutMs = 15_000L
    private const val verificationTimeoutMs = 120_000L

    sealed interface Result {
        data object Closed : Result
        data object Failed : Result
        class Verified(val clearance: String, val userAgent: String, val browserStatus: Int) : Result
    }

    fun address(url: String, host: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf {
        it.scheme.equals("https", ignoreCase = true) &&
            it.rawUserInfo == null &&
            it.host?.equals(host, ignoreCase = true) == true &&
            it.toASCIIString().encodeToByteArray().size < maxUrlBytes
    }

    suspend fun open(address: URI, onOpened: () -> Unit): Result {
        val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val executableName = if (windows) "site-verification.exe" else "site-verification"
        var directory: Path? = null
        var process: Process? = null
        return try {
            val child = withContext(Dispatchers.IO) {
                val resource = javaClass.getResourceAsStream("/native/site-verification/$executableName")
                    ?: return@withContext null
                val executable = resource.use {
                    val stagingDirectory = Files.createTempDirectory("lovehan1me-verification-")
                    directory = stagingDirectory
                    stagingDirectory.resolve(executableName).also { file ->
                        Files.copy(it, file)
                        if (!windows) {
                            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwx------"))
                        }
                    }
                }
                ProcessBuilder(executable.toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .also {
                        process = it
                        it.outputStream.write((address.toASCIIString() + "\n").encodeToByteArray())
                        it.outputStream.flush()
                    }
            } ?: return Result.Failed

            awaitResult(child, onOpened)
        } catch (_: IOException) {
            Result.Failed
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                process?.let(::stop)
                directory?.let {
                    runCatching {
                        Files.deleteIfExists(it.resolve(executableName))
                        Files.deleteIfExists(it)
                    }
                }
            }
        }
    }

    internal suspend fun awaitResult(child: Process, onOpened: () -> Unit): Result {
        if (withTimeoutOrNull(startupTimeoutMs) { readLine(child, 16) } != "opened") return Result.Failed
        onOpened()
        return withTimeoutOrNull(verificationTimeoutMs) {
            val result = when (readLine(child, 16)) {
                "verified" -> parseReceipt(readLine(child, 4096), readLine(child, 1024), readLine(child, 3))
                    ?: Result.Failed
                null -> Result.Closed
                else -> Result.Failed
            }
            if (runInterruptible(Dispatchers.IO) { child.waitFor() } == 0) result else Result.Failed
        } ?: Result.Failed
    }

    internal fun parseReceipt(clearance: String?, userAgent: String?, status: String?): Result.Verified? {
        if (clearance.isNullOrEmpty() || clearance.length > 4096 ||
            clearance.any { it !in '!'..'~' || it in "\";,\\" }
        ) return null
        if (userAgent.isNullOrBlank() || userAgent.length > 1024 || userAgent.any { it !in ' '..'~' }) return null
        val browserStatus = status?.toIntOrNull()?.takeIf { it == 0 || it in 200..299 } ?: return null
        return Result.Verified(clearance, userAgent, browserStatus)
    }

    suspend fun persist(host: String, result: Result.Verified): Boolean = try {
        // The cookie write wakes the original request, so publish the browser UA first.
        SettingsRepository.setDesktopBrowserUserAgent(result.userAgent)
        val status = result.browserStatus.takeIf { it != 0 }?.toString() ?: "unavailable"
        LogUtil.d("CF", "Wry verification host=$host navigationStatus=$status")
        SettingsRepository.setCloudFlareCookie(host, "$CF_CLEARANCE_NAME=${result.clearance}")
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private suspend fun readLine(process: Process, limit: Int): String? {
        val stream = process.inputStream
        val line = StringBuilder()
        while (line.length <= limit) {
            while (stream.available() == 0 && process.isAlive) delay(25)
            when (val byte = stream.read()) {
                -1 -> return null
                '\n'.code -> return line.toString()
                else -> line.append(byte.toChar())
            }
        }
        throw IOException("Verification message is too long")
    }

    private fun stop(process: Process) {
        runCatching { process.outputStream.close() }
        if (!process.waitFor(1, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor(1, TimeUnit.SECONDS)
        }
        runCatching { process.inputStream.close() }
    }
}
