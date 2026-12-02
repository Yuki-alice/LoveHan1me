package lovehan1me.feature.player

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class MpvNativeRuntimeTest {
    @Test
    fun runtimeCacheTracksBundledContentsAndPreservesLegacyDirectory() {
        val workspace = Files.createTempDirectory("mpv-runtime-test")
        try {
            val cache = Files.createDirectory(workspace.resolve("mpv_runtime"))
            val name = "libmediampv.dylib"
            Files.writeString(cache.resolve(name), "legacy")
            val firstJar = runtimeJar(workspace.resolve("first.jar"), name, "first")
            val secondJar = runtimeJar(workspace.resolve("second.jar"), name, "other")

            val first = assertNotNull(extractBundledMpvRuntime(cache, PLATFORM, firstJar))
            val second = assertNotNull(extractBundledMpvRuntime(cache, PLATFORM, secondJar))

            assertNotEquals(first, second)
            assertEquals(first, extractBundledMpvRuntime(cache, PLATFORM, firstJar))
            assertEquals("first", Files.readString(first.resolve(name)))
            assertEquals("other", Files.readString(second.resolve(name)))
            assertEquals("legacy", Files.readString(cache.resolve(name)))
        } finally {
            workspace.toFile().deleteRecursively()
        }
    }

    private fun runtimeJar(path: Path, name: String, contents: String): java.net.URL {
        val manifest = "mpv-natives-$PLATFORM.txt"
        JarOutputStream(Files.newOutputStream(path)).use { jar ->
            for ((file, text) in mapOf(manifest to "$name\n", name to contents)) {
                jar.putNextEntry(JarEntry(file))
                jar.write(text.encodeToByteArray())
                jar.closeEntry()
            }
        }
        return URI("jar:${path.toUri()}!/$manifest").toURL()
    }

    private companion object {
        const val PLATFORM = "macos-arm64"
    }
}
