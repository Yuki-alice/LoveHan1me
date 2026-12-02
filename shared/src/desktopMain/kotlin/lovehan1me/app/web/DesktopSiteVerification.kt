package lovehan1me.app.web

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

internal object DesktopSiteVerification {
    private val readyMessage = "opened\n".encodeToByteArray()
    private const val maxUrlBytes = 8192
    private const val startupTimeoutMs = 15_000L

    enum class Result { Closed, Failed }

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

            if (withTimeoutOrNull(startupTimeoutMs) { awaitWindow(child) } != true) {
                return Result.Failed
            }
            onOpened()
            if (runInterruptible(Dispatchers.IO) { child.waitFor() } == 0) Result.Closed else Result.Failed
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

    // Read the fixed readiness marker without blocking past the startup deadline.
    private suspend fun awaitWindow(process: Process): Boolean {
        val stream = process.inputStream
        for (byte in readyMessage) {
            while (stream.available() == 0) {
                if (!process.isAlive) return false
                delay(25)
            }
            if (stream.read() != byte.toInt()) return false
        }
        return true
    }

    private fun stop(process: Process) {
        runCatching { process.outputStream.close() }
        if (!process.waitFor(1, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor(1, TimeUnit.SECONDS)
        }
        runCatching { process.inputStream.close() }
    }
}
