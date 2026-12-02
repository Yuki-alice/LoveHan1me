package lovehan1me.feature.player

import java.net.JarURLConnection
import java.net.URL
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.Locale

internal fun mpvRuntimePlatform(
    osName: String = System.getProperty("os.name"),
    osArch: String = System.getProperty("os.arch"),
): String {
    val os = when {
        osName.startsWith("Windows", ignoreCase = true) -> "windows"
        osName.startsWith("Mac", ignoreCase = true) -> "macos"
        else -> "linux"
    }
    val arch = when (osArch.lowercase(Locale.ROOT)) {
        "aarch64", "arm64" -> "arm64"
        else -> "x64"
    }
    return "$os-$arch"
}

/** Each manifest and its libraries must come from the same JAR: some platforms share file names. */
internal fun extractBundledMpvRuntime(cacheRoot: Path, platform: String, manifest: URL): Path? {
    val connection = manifest.openConnection() as? JarURLConnection ?: return null
    connection.useCaches = false
    connection.jarFile.use { jar ->
        val files = jar.getInputStream(connection.jarEntry).bufferedReader().useLines { lines ->
            lines.map(String::trim).filter(String::isNotEmpty).map { name ->
                require(name != "." && name != ".." && name.none { it in "/\\:" })
                requireNotNull(jar.getJarEntry(name)) { "Missing mpv runtime entry $name" }
                    .also { require(!it.isDirectory) }
            }.toList()
        }
        require(files.isNotEmpty())
        val entries = files.joinToString("\n") { "${it.name}:${it.size}:${it.crc}" }
        val digest = MessageDigest.getInstance("SHA-256").digest(entries.encodeToByteArray())
        val fingerprint = HexFormat.of().formatHex(digest, 0, 16)
        val runtime = cacheRoot.resolve("$platform-$fingerprint")
        if (Files.isDirectory(runtime)) return runtime

        Files.createDirectories(cacheRoot)
        val staged = Files.createTempDirectory(cacheRoot, "extract-")
        try {
            for (entry in files) {
                jar.getInputStream(entry).use { Files.copy(it, staged.resolve(entry.name)) }
            }
            try {
                Files.move(staged, runtime, StandardCopyOption.ATOMIC_MOVE)
            } catch (failure: FileAlreadyExistsException) {
                // Another process may have extracted the same complete runtime.
                if (!Files.isDirectory(runtime)) throw failure
            }
        } finally {
            staged.toFile().deleteRecursively()
        }
        return runtime
    }
}
