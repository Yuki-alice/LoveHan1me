package lovehan1me.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.data.database.dao.createDownloadDatabase
import lovehan1me.data.database.dao.createHistoryDatabase
import lovehan1me.data.database.dao.createLocalListDatabase
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SourceDatabaseMigrationTest {
    @Test
    fun preservesOldProgressAndTracksIdenticalIdsPerSource() = runBlocking {
        withLegacyDatabase(
            4,
            "CREATE TABLE SearchHistoryEntity (query TEXT NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)",
            """CREATE TABLE WatchHistoryEntity (coverUrl TEXT NOT NULL, title TEXT NOT NULL, releaseDate INTEGER NOT NULL,
                watchDate INTEGER NOT NULL, videoCode TEXT NOT NULL, progress INTEGER NOT NULL,
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)""",
            """CREATE TABLE HanimeAdvancedSearchHistory (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, query TEXT,
                genre TEXT, sort TEXT, broad INTEGER, date TEXT, duration TEXT, tags TEXT, brands TEXT, createdAt INTEGER NOT NULL)""",
            "INSERT INTO WatchHistoryEntity VALUES ('https://javchu.com/cover', 'AV', 0, 20, '17', 9000, 7)",
            "INSERT INTO WatchHistoryEntity VALUES ('https://cdn.example/cover', 'Legacy', 0, 10, '99', 4000, 8)",
        ) { path ->
            val db = createHistoryDatabase(path)
            try {
                val dao = db.watchHistory
                val av = assertNotNull(dao.findBy("17", "javchu"))
                assertEquals(7, av.id)
                assertEquals(9000L, av.progress)
                assertEquals(4000L, dao.findBy("99", "hanime1")?.progress)
                dao.insertOrUpdate(av.copy(id = 0, siteId = "hanime1", progress = 1))
                dao.updateProgress("17", 12000, "hanime1")
                assertEquals(12000L, dao.findBy("17", "hanime1")?.progress)
                assertEquals(9000L, dao.findBy("17", "javchu")?.progress)
                assertEquals(listOf("17"), dao.getWatchedCodes(listOf("17", "99"), "javchu"))
                dao.deleteForSite("hanime1")
                assertNotNull(dao.findBy("17", "javchu"))
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun keepsPlaylistAndBothSitesCanFavoriteTheSameId() = runBlocking {
        withLegacyDatabase(
            1,
            """CREATE TABLE LocalListEntity (listCode TEXT NOT NULL PRIMARY KEY, kind TEXT NOT NULL, title TEXT NOT NULL,
                desc TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""",
            """CREATE TABLE LocalListItemEntity (listCode TEXT NOT NULL, videoCode TEXT NOT NULL, title TEXT NOT NULL,
                coverUrl TEXT NOT NULL, duration TEXT, views TEXT, uploadTime TEXT, genre TEXT, reviews TEXT,
                currentArtist TEXT, addedAt INTEGER NOT NULL, PRIMARY KEY(listCode, videoCode))""",
            "INSERT INTO LocalListEntity VALUES ('local_a', 'playlist', 'Queue', '', 1, 1)",
            """INSERT INTO LocalListItemEntity (listCode, videoCode, title, coverUrl, addedAt)
                VALUES ('likes', '17', 'AV', 'https://javchu.com/cover', 1),
                       ('local_a', '99', 'Legacy', 'https://cdn.example/cover', 1)""",
        ) { path ->
            val db = createLocalListDatabase(path)
            try {
                val dao = db.localListDao
                val av = assertNotNull(dao.findItem("likes", "17", "javchu"))
                dao.upsertItem(av.copy(siteId = "hanime1", title = "Anime"))
                assertTrue(dao.observeIsFavorite("17", "hanime1").first())
                assertTrue(dao.observeIsFavorite("17", "javchu").first())
                assertEquals(1, dao.observePlaylists("hanime1").first().single().total)
                assertEquals(0, dao.observePlaylists("javchu").first().single().total)
                dao.deleteItem("likes", "17", "hanime1")
                assertFalse(dao.observeIsFavorite("17", "hanime1").first())
                assertEquals("AV", dao.findItem("likes", "17", "javchu")?.title)
            } finally {
                db.close()
            }
        }
    }

    @Test
    fun preservesDownloadFileAndCategoryWhileScopingProgressAndDelete() = runBlocking {
        withLegacyDatabase(
            5,
            """CREATE TABLE HanimeDownloadEntity (groupId INTEGER NOT NULL, coverUrl TEXT NOT NULL, coverUri TEXT,
                title TEXT NOT NULL, addDate INTEGER NOT NULL, videoCode TEXT NOT NULL, videoUri TEXT NOT NULL,
                quality TEXT NOT NULL, videoUrl TEXT NOT NULL, length INTEGER NOT NULL, downloadedLength INTEGER NOT NULL,
                state INTEGER NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                FOREIGN KEY(groupId) REFERENCES download_groups(id) ON UPDATE NO ACTION ON DELETE SET DEFAULT)""",
            "CREATE INDEX index_HanimeDownloadEntity_groupId ON HanimeDownloadEntity(groupId)",
            "CREATE TABLE DownloadCategoryEntity (name TEXT NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)",
            "CREATE TABLE HanimeCategoryCrossRef (videoId INTEGER NOT NULL, categoryId INTEGER NOT NULL, PRIMARY KEY(videoId, categoryId))",
            "CREATE INDEX index_HanimeCategoryCrossRef_categoryId ON HanimeCategoryCrossRef(categoryId)",
            "CREATE TABLE download_groups (name TEXT NOT NULL, orderIndex INTEGER NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)",
            "INSERT INTO download_groups VALUES ('Old group', 0, 5)",
            "INSERT INTO DownloadCategoryEntity VALUES ('Old category', 3)",
            "INSERT INTO HanimeCategoryCrossRef VALUES (7, 3)",
            """INSERT INTO HanimeDownloadEntity
                VALUES (5, 'https://javchu.com/cover', null, 'AV', 1, '17', '/downloads/17/AV.mp4',
                        '1080P', 'https://cdn.example/video', 100, 12, 3, 7)""",
        ) { path ->
            val db = createDownloadDatabase(path)
            try {
                val dao = db.hanimeDownloadDao
                val avKey = VideoKey(SiteId.Javchu, "17")
                val animeKey = VideoKey(SiteId.Hanime1, "17")
                val av = assertNotNull(dao.find(avKey, "1080P"))
                assertEquals(7, av.id)
                assertEquals(5, av.groupId)
                assertEquals("17", av.downloadFolder)
                assertEquals("/downloads/17/AV.mp4", av.videoUri)
                assertEquals(7, db.downloadCategoryDao.getAllCrossRefs().single().videoId)
                dao.insert(av.copy(id = 0, siteId = "hanime1", downloadedLength = 0))
                dao.updateDownloadedLength(animeKey, "1080P", 20)
                assertEquals(20L, dao.find(animeKey, "1080P")?.downloadedLength)
                assertEquals(12L, dao.find(avKey, "1080P")?.downloadedLength)
                dao.delete(animeKey, "1080P")
                assertNull(dao.find(animeKey, "1080P"))
                assertEquals(7, dao.find(avKey, "1080P")?.id)
            } finally {
                db.close()
            }
        }
    }

    private suspend fun withLegacyDatabase(
        version: Int,
        vararg statements: String,
        check: suspend (String) -> Unit,
    ) {
        val directory = Files.createTempDirectory("source-migration").toFile()
        try {
            val path = directory.resolve("legacy.db").absolutePath
            BundledSQLiteDriver().open(path).use { db ->
                statements.forEach(db::execSQL)
                db.execSQL("PRAGMA user_version = $version")
            }
            check(path)
        } finally {
            directory.deleteRecursively()
        }
    }
}
