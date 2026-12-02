package lovehan1me.data

import lovehan1me.data.database.dao.Han1meDatabases
import lovehan1me.data.database.dao.LocalListDao
import lovehan1me.data.database.dao.LocalPlaylistRow
import lovehan1me.data.database.entity.LocalListEntity
import lovehan1me.data.database.entity.LocalListItemEntity
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.site.SiteIdentity
import lovehan1me.site.legacyVideoSite
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.core.domain.model.ListItemExport
import lovehan1me.core.domain.model.ListsExport
import lovehan1me.core.domain.model.PlaylistExport
import lovehan1me.core.domain.model.Playlists
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import lovehan1me.core.platform.randomUUIDString
import lovehan1me.core.platform.currentEpochMillis
/**
 * 免登录本地列表仓库：稍后再看 / 我喜欢的影片 / 自定义播放清单。
 */
object LocalListRepository {

    const val FAVORITE_CODE = "likes"
    const val WATCH_LATER_CODE = "save"
    const val PLAYLIST_KIND = "playlist"

    private val dao: LocalListDao = Han1meDatabases.localList.localListDao

    fun observeWatchLater(siteId: SiteId = SiteIdentity.currentVideoSite.id): Flow<List<HanimeInfo>> =
        dao.observeItems(WATCH_LATER_CODE, siteId.value).map { rows -> rows.map { it.toHanimeInfo() } }

    fun observeFavorites(siteId: SiteId = SiteIdentity.currentVideoSite.id): Flow<List<HanimeInfo>> =
        dao.observeItems(FAVORITE_CODE, siteId.value).map { rows -> rows.map { it.toHanimeInfo() } }

    fun observePlaylistItems(listCode: String, siteId: SiteId = SiteIdentity.currentVideoSite.id): Flow<List<HanimeInfo>> =
        dao.observeItems(listCode, siteId.value).map { rows -> rows.map { it.toHanimeInfo() } }

    fun observePlaylists(siteId: SiteId = SiteIdentity.currentVideoSite.id): Flow<List<Playlists.Playlist>> =
        dao.observePlaylists(siteId.value).map { rows -> rows.map { it.toPlaylist() } }

    fun observeIsFavorite(key: VideoKey): Flow<Boolean> =
        dao.observeIsFavorite(key.videoId, key.siteId.value)

    fun observeIsWatchLater(key: VideoKey): Flow<Boolean> =
        dao.observeIsWatchLater(key.videoId, key.siteId.value)

    fun observeListCodes(key: VideoKey): Flow<List<String>> =
        dao.observeListCodes(key.videoId, key.siteId.value)

    suspend fun isFavorite(key: VideoKey): Boolean =
        dao.findItem(FAVORITE_CODE, key.videoId, key.siteId.value) != null

    suspend fun isWatchLater(key: VideoKey): Boolean =
        dao.findItem(WATCH_LATER_CODE, key.videoId, key.siteId.value) != null

    suspend fun setFavorite(key: VideoKey, video: HanimeVideo, add: Boolean) =
        setItem(FAVORITE_CODE, key, video, add)

    suspend fun setWatchLater(key: VideoKey, video: HanimeVideo, add: Boolean) =
        setItem(WATCH_LATER_CODE, key, video, add)

    suspend fun setPlaylistContains(
        listCode: String,
        key: VideoKey,
        video: HanimeVideo,
        add: Boolean,
    ) = setItem(listCode, key, video, add)

    suspend fun removeItem(listCode: String, key: VideoKey) =
        dao.deleteItem(listCode, key.videoId, key.siteId.value)

    suspend fun createPlaylist(title: String, desc: String): Playlists.Playlist {
        val now = currentEpochMillis()
        val code = "local_" + randomUUIDString().replace("-", "")
        dao.upsertPlaylist(
            LocalListEntity(
                listCode = code,
                kind = PLAYLIST_KIND,
                title = title,
                desc = desc,
                createdAt = now,
                updatedAt = now,
            )
        )
        return Playlists.Playlist(listCode = code, title = title, total = 0, coverUrl = null)
    }

    suspend fun updatePlaylist(listCode: String, title: String, desc: String) {
        val current = dao.getPlaylist(listCode) ?: return
        dao.upsertPlaylist(
            current.copy(
                title = title,
                desc = desc,
                updatedAt = currentEpochMillis(),
            )
        )
    }

    suspend fun deletePlaylist(listCode: String) {
        dao.deletePlaylistItems(listCode)
        dao.deletePlaylist(listCode)
    }

    suspend fun getPlaylistDesc(listCode: String): String? =
        dao.getPlaylist(listCode)?.desc

    suspend fun getPlaylistsOnce(): List<Playlists.Playlist> =
        dao.getPlaylistsOnce().map { it.toPlaylist() }

    suspend fun getPlaylistItemsOnce(listCode: String, siteId: SiteId = SiteIdentity.currentVideoSite.id): List<HanimeInfo> =
        dao.getItems(listCode, siteId.value).map { it.toHanimeInfo() }

    suspend fun exportLocalLists(): ListsExport =
        assembleListsExport(dao.getAllItems(), dao.getPlaylistsOnce())

    suspend fun importLocalLists(data: ListsExport, merge: Boolean) {
        if (!merge) {
            dao.deleteAllItems()
            dao.deleteAllPlaylists()
        }
        val now = currentEpochMillis()
        val existingPlaylists =
            if (merge) dao.getPlaylistsOnce().associateBy { it.title } else emptyMap()
        val createdCodes = mutableMapOf<String, String>()
        data.playlists.forEach { playlist ->
            val listCode = createdCodes[playlist.title]
                ?: existingPlaylists[playlist.title]?.listCode
                ?: createPlaylist(playlist.title, playlist.desc).listCode
            createdCodes[playlist.title] = listCode
            playlist.items.forEachIndexed { index, item ->
                dao.upsertItem(item.toEntity(listCode, now - index))
            }
        }
        data.watchLater.forEachIndexed { index, item ->
            dao.upsertItem(item.toEntity(WATCH_LATER_CODE, now - index))
        }
        data.favorites.forEachIndexed { index, item ->
            dao.upsertItem(item.toEntity(FAVORITE_CODE, now - index))
        }
    }

    private suspend fun setItem(
        listCode: String,
        key: VideoKey,
        video: HanimeVideo,
        add: Boolean,
    ) {
        if (add) {
            dao.upsertItem(video.toLocalListItem(listCode, key))
        } else {
            dao.deleteItem(listCode, key.videoId, key.siteId.value)
        }
    }

    private fun LocalListItemEntity.toHanimeInfo(): HanimeInfo =
        HanimeInfo(
            title = title,
            coverUrl = coverUrl,
            videoCode = videoCode,
            duration = duration,
            views = views,
            uploadTime = uploadTime,
            genre = genre,
            isPlaying = false,
            itemType = HanimeInfo.NORMAL,
            reviews = reviews ?: "",
            currentArtist = currentArtist ?: "",
            watched = false,
        )

    private fun HanimeVideo.toLocalListItem(
        listCode: String,
        key: VideoKey,
    ): LocalListItemEntity =
        LocalListItemEntity(
            listCode = listCode,
            videoCode = key.videoId,
            siteId = key.siteId.value,
            title = title,
            coverUrl = coverUrl,
            duration = null,
            views = views,
            uploadTime = uploadTime?.toString(),
            genre = null,
            reviews = null,
            currentArtist = artist?.name,
            addedAt = currentEpochMillis(),
        )

    private fun LocalPlaylistRow.toPlaylist(): Playlists.Playlist =
        Playlists.Playlist(
            listCode = listCode,
            title = title,
            total = total,
            coverUrl = coverUrl,
        )

    private fun ListItemExport.toEntity(
        listCode: String,
        fallbackAddedAt: Long,
    ): LocalListItemEntity =
        LocalListItemEntity(
            listCode = listCode,
            videoCode = videoCode,
            title = title,
            coverUrl = coverUrl,
            duration = duration,
            views = views,
            uploadTime = uploadTime,
            genre = genre,
            reviews = reviews,
            currentArtist = currentArtist,
            addedAt = if (addedAt > 0) addedAt else fallbackAddedAt,
            siteId = siteId?.takeIf(String::isNotBlank) ?: legacyVideoSite(coverUrl).value,
        )
}

/**
 * B7-N1：导出组装纯函数（`exportLocalLists` 的全部语义）。
 *
 * 输入是一次性拿到的全表（`LocalListDao.getAllItems`，全局 `addedAt DESC`）；
 * 按 `listCode` 分组后各组天然仍是 DESC —— `groupBy` 保持遭遇顺序，
 * 与原来逐表 `getItems`（同为 `ORDER BY addedAt DESC`）的序列一致。
 *
 * 抽成纯函数是因为 `LocalListRepository` 是直连 Room 的 object、
 * headless 起不来，而"分组装配"正是本项的全部语义 —— 同 B3 `mergeSearchPage` 的路子。
 * 不在任何已知桶里的条目直接丢弃（旧实现根本不会去查它们）。
 */
internal fun assembleListsExport(
    allItems: List<LocalListItemEntity>,
    playlistRows: List<LocalPlaylistRow>,
): ListsExport {
    val byList = allItems.groupBy { it.listCode }
    return ListsExport(
        watchLater = byList[LocalListRepository.WATCH_LATER_CODE].orEmpty().map { it.toExport() },
        favorites = byList[LocalListRepository.FAVORITE_CODE].orEmpty().map { it.toExport() },
        playlists = playlistRows.map { row ->
            PlaylistExport(
                title = row.title,
                desc = row.desc,
                items = byList[row.listCode].orEmpty().map { it.toExport() },
            )
        },
    )
}

internal fun LocalListItemEntity.toExport(): ListItemExport =
    ListItemExport(
        videoCode = videoCode,
        title = title,
        coverUrl = coverUrl,
        duration = duration,
        views = views,
        uploadTime = uploadTime,
        genre = genre,
        reviews = reviews,
        currentArtist = currentArtist,
        addedAt = addedAt,
        siteId = siteId,
    )
