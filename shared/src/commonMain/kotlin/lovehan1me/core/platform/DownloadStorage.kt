package lovehan1me.core.platform

import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8

/** 新任务使用单个安全目录段，旧任务继续使用其已保存的位置。 */
internal fun VideoKey.storageFolderName(): String =
    "v2-${siteId.value.encodeUtf8().hex()}-${videoId.encodeUtf8().hex()}"

internal fun videoKeyForDownloadFolder(folder: String): VideoKey {
    val parts = folder.split('-', limit = 3)
    if (parts.size == 3 && parts[0] == "v2" && parts[1].isNotEmpty() && parts[2].isNotEmpty()) {
        val key = runCatching {
            VideoKey(SiteId(parts[1].decodeHex().utf8()), parts[2].decodeHex().utf8())
        }.getOrNull()
        if (key != null && key.storageFolderName() == folder) return key
    }
    return VideoKey(SiteId.Hanime1, folder)
}

internal fun VideoKey.downloadFolderFor(recordedFolder: String): String {
    val currentFolder = storageFolderName()
    if (recordedFolder == currentFolder) return currentFolder
    return videoId.takeIf {
        it.isNotBlank() && !it.endsWith('.') && !it.endsWith(' ') && it.none { c -> c in "/\\:" || c.isISOControl() }
    } ?: currentFolder
}
