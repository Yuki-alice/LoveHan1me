package lovehan1me.data

import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.data.database.dao.Han1meDatabases
import lovehan1me.data.database.entity.SearchHistoryEntity
import lovehan1me.data.database.entity.WatchHistoryEntity
import lovehan1me.data.database.entity.download.DownloadGroupEntity
import lovehan1me.data.database.entity.download.HanimeDownloadEntity

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2022/06/22 022 23:00
 */
object DatabaseRepo {

    object SearchHistory {
        private val searchHistoryDao = Han1meDatabases.history.searchHistory

        fun loadAll(keyword: String? = null) =
            if (keyword.isNullOrBlank()) searchHistoryDao.loadAll()
            else searchHistoryDao.loadAll(keyword)

        suspend fun delete(history: SearchHistoryEntity) =
            searchHistoryDao.delete(history)

        suspend fun insert(history: SearchHistoryEntity) =
            searchHistoryDao.insertOrUpdate(history)

        suspend fun deleteByKeyword(query: String) =
            searchHistoryDao.deleteByKeyword(query)
    }

    object WatchHistory {
        private val dao = Han1meDatabases.history.watchHistory

        fun loadAll(siteId: SiteId) = dao.loadAll(siteId.value)

        suspend fun delete(history: WatchHistoryEntity) = dao.delete(history)

        suspend fun deleteAll(siteId: SiteId) = dao.deleteForSite(siteId.value)

        suspend fun updateProgress(key: VideoKey, progress: Long) =
            dao.updateProgress(key.videoId, progress, key.siteId.value)

        suspend fun insert(history: WatchHistoryEntity) = dao.insertOrUpdate(history)

        suspend fun findBy(key: VideoKey) = dao.findBy(key.videoId, key.siteId.value)

        suspend fun getWatched(siteId: SiteId, resultList: List<String>) =
            dao.getWatchedCodes(resultList, siteId.value)
    }

    object HanimeDownload {
        private val hanimeDownloadDao = Han1meDatabases.download.hanimeDownloadDao
        private val downloadGroupDao = Han1meDatabases.download.downloadGroupDao
        fun loadAllDownloadingHanime(siteId: SiteId) =
            hanimeDownloadDao.loadAllDownloadingHanime(siteId.value)

        /**
         * 查询所有视频，并且每个视频要有当前他在的分类
         */
        fun loadAllDownloadedHanime(
            sortedBy: HanimeDownloadEntity.SortedBy,
            ascending: Boolean,
            siteId: SiteId,
        ) = when (sortedBy) {
            HanimeDownloadEntity.SortedBy.TITLE ->
                hanimeDownloadDao.loadAllDownloadedHanimeByTitle(ascending, siteId.value)

            HanimeDownloadEntity.SortedBy.ID ->
                hanimeDownloadDao.loadAllDownloadedHanimeById(ascending, siteId.value)
        }
        suspend fun delete(key: VideoKey, quality: String) =
            hanimeDownloadDao.delete(key, quality)

        suspend fun delete(key: VideoKey) =
            hanimeDownloadDao.delete(key)

        suspend fun pauseAll() =
            hanimeDownloadDao.pauseAll()

        suspend fun delete(entity: HanimeDownloadEntity) =
            hanimeDownloadDao.delete(entity)

        suspend fun insert(entity: HanimeDownloadEntity) =
            hanimeDownloadDao.insert(entity)

        suspend fun update(entity: HanimeDownloadEntity) =
            hanimeDownloadDao.update(entity)

        suspend fun updateDownloadedLength(key: VideoKey, quality: String, downloaded: Long) =
            hanimeDownloadDao.updateDownloadedLength(key, quality, downloaded)

        suspend fun find(key: VideoKey, quality: String) =
            hanimeDownloadDao.find(key, quality)

        suspend fun find(key: VideoKey) =
            hanimeDownloadDao.find(key)

        suspend fun insertDefaultGroup() =
            downloadGroupDao.insertDefaultGroup()

        fun getAllGroups()=
            downloadGroupDao.getAllGroups()

        suspend fun getGroupById(id: Int)=
            downloadGroupDao.getGroupById(id)

        suspend fun updateVideoGroup(key: VideoKey, newGroupId: Int)=
            hanimeDownloadDao.updateVideoGroup(key.videoId, newGroupId, key.siteId.value)

        suspend fun createNewGroup(name: String): Long{
            val maxIndex = downloadGroupDao.getMaxOrderIndex() ?: 0
            val newIndex = maxIndex + 1
            val newGroup = DownloadGroupEntity(
                name = name,
                orderIndex = newIndex
            )
            return downloadGroupDao.insert(newGroup)
        }

        suspend fun getOrCreateGroup(name: String): Int =
            downloadGroupDao.getOrCreateGroup(name)

        suspend fun deleteGroup(group: DownloadGroupEntity) {
            downloadGroupDao.deleteGroup(group)
        }

        suspend fun updateGroup(group: DownloadGroupEntity)=
            downloadGroupDao.update(group)
    }
}
