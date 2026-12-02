package lovehan1me.data

import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.core.platform.downloadFolderFor
import lovehan1me.core.platform.storageFolderName
import lovehan1me.core.platform.videoKeyForDownloadFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class VideoStorageKeyTest {
    @Test
    fun separateDownloadFoldersRoundTripAndLegacyLocationStaysValid() {
        val anime = VideoKey(SiteId.Hanime1, "123")
        val jav = VideoKey(SiteId.Javchu, "123")
        assertNotEquals(anime.storageFolderName(), jav.storageFolderName())
        assertEquals(anime, videoKeyForDownloadFolder(anime.storageFolderName()))
        assertEquals(jav, videoKeyForDownloadFolder(jav.storageFolderName()))
        assertEquals(anime, videoKeyForDownloadFolder("123"))
        assertEquals("123", jav.downloadFolderFor(""))
        assertEquals(jav.storageFolderName(), jav.downloadFolderFor(jav.storageFolderName()))
        val unsafe = VideoKey(SiteId.Javchu, "../other")
        assertEquals(unsafe.storageFolderName(), unsafe.downloadFolderFor("../other"))
    }
}
