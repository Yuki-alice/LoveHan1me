package lovehan1me.data.database.dao.download

import lovehan1me.core.domain.source.VideoKey
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import lovehan1me.data.database.entity.download.HanimeDownloadEntity
import lovehan1me.data.database.entity.download.VideoWithCategories
import lovehan1me.core.domain.state.DownloadState
import kotlinx.coroutines.flow.Flow

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2023/08/18 018 23:07
 */
@Dao
abstract class HanimeDownloadDao {
    /**
     * 获取所有未下载完成的任务
     *
     * 名字起得不好
     */
    @Query("SELECT * FROM HanimeDownloadEntity WHERE siteId = :siteId AND state != ${DownloadState.Mask.FINISHED} ORDER BY id DESC")
    abstract fun loadAllDownloadingHanime(siteId: String): Flow<MutableList<HanimeDownloadEntity>>

    @Query("SELECT * FROM HanimeDownloadEntity ORDER BY id ASC")
    abstract suspend fun getAll(): List<HanimeDownloadEntity>

    /**
     * 获取所有正在下载的任务，单次
     */
    //@Query("SELECT * FROM HanimeDownloadEntity WHERE isDownloading = 1 ORDER BY id DESC")
    @Query("SELECT * FROM HanimeDownloadEntity WHERE state != ${DownloadState.Mask.FINISHED} ORDER BY id DESC")
    abstract suspend fun loadAllDownloadingHanimeOnce(): MutableList<HanimeDownloadEntity>

    /**
     * 获取部分正在下载的任务，单次
     */
    //@Query("SELECT * FROM HanimeDownloadEntity WHERE isDownloading = 1 ORDER BY id DESC LIMIT :limit")
    @Query("SELECT * FROM HanimeDownloadEntity WHERE state != ${DownloadState.Mask.FINISHED} ORDER BY id DESC LIMIT :limit")
    abstract suspend fun loadDownloadingHanimeOnce(limit: Int): MutableList<HanimeDownloadEntity>

    @Query(
        "SELECT * FROM HanimeDownloadEntity WHERE siteId = :siteId AND state = ${DownloadState.Mask.FINISHED} ORDER BY " +
                "CASE WHEN :ascending THEN title END ASC, CASE WHEN NOT :ascending THEN title END DESC"
    )
    @Transaction
    abstract fun loadAllDownloadedHanimeByTitle(ascending: Boolean, siteId: String): Flow<MutableList<VideoWithCategories>>

    @Query(
        "SELECT * FROM HanimeDownloadEntity WHERE siteId = :siteId AND state = ${DownloadState.Mask.FINISHED} ORDER BY " +
                "CASE WHEN :ascending THEN id END ASC, CASE WHEN NOT :ascending THEN id END DESC"
    )
    @Transaction
    abstract fun loadAllDownloadedHanimeById(ascending: Boolean, siteId: String): Flow<MutableList<VideoWithCategories>>

    @Query("DELETE FROM HanimeDownloadEntity WHERE (siteId = :siteId AND `videoCode` = :videoCode AND `quality` = :quality)")
//    @Deprecated("查屁")
    abstract suspend fun delete(videoCode: String, quality: String, siteId: String)

    @Query("DELETE FROM HanimeDownloadEntity WHERE (siteId = :siteId AND `videoCode` = :videoCode)")
    abstract suspend fun deleteForSite(videoCode: String, siteId: String)

    //@Query("UPDATE HanimeDownloadEntity SET `isDownloading` = 0")
    @Query("UPDATE HanimeDownloadEntity SET `state` = ${DownloadState.Mask.PAUSED}")
    abstract suspend fun pauseAll()

    @Delete
    abstract suspend fun delete(entity: HanimeDownloadEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(entity: HanimeDownloadEntity)

    @Transaction
    open suspend fun insertIfMissing(entity: HanimeDownloadEntity): Boolean {
        if (find(entity.videoKey, entity.quality) != null) return false
        insert(entity)
        return true
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(entities: List<HanimeDownloadEntity>)

    @Query("DELETE FROM HanimeDownloadEntity")
    abstract suspend fun deleteAll()

    @Update(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun update(entity: HanimeDownloadEntity): Int

    /**
     * 进度高频落盘专用偏更新：只写已下字节数。
     *
     * 三端下载循环每秒调一次 —— 全行 `@Update` 要先读整行再整行写回，
     * 还会把循环开始时快照里的旧 `state` 盖回去（暂停/失败竞态）。
     * 状态流转（Queued/Downloading/Paused/Failed/Finished）走各自的整行写入，
     * 这里**故意不碰 state**。
     */
    @Query("UPDATE HanimeDownloadEntity SET downloadedLength = :downloaded WHERE siteId = :siteId AND videoCode = :videoCode AND quality = :quality")
    abstract suspend fun updateDownloadedLength(videoCode: String, quality: String, downloaded: Long, siteId: String): Int

    @Query("SELECT * FROM HanimeDownloadEntity WHERE (siteId = :siteId AND `videoCode` = :videoCode AND `quality` = :quality) ORDER BY id DESC LIMIT 1")
    abstract suspend fun find(videoCode: String, quality: String, siteId: String): HanimeDownloadEntity?

    @Query("SELECT * FROM HanimeDownloadEntity WHERE siteId = :siteId AND videoCode = :videoCode ORDER BY (state = ${DownloadState.Mask.FINISHED}) DESC, id DESC LIMIT 1")
    abstract suspend fun findForSite(videoCode: String, siteId: String): HanimeDownloadEntity?

    @Query("SELECT COUNT(*) FROM HanimeDownloadEntity WHERE (siteId = :siteId AND `videoCode` = :videoCode)")
//    @Deprecated("查屁")
    abstract suspend fun countBy(videoCode: String, siteId: String): Int
    // 更新已下载的某视频的分组
    @Query("UPDATE HanimeDownloadEntity SET groupId = :newGroupId WHERE siteId = :siteId AND videoCode = :videoCode")
    abstract suspend fun updateVideoGroup(videoCode: String, newGroupId: Int, siteId: String)


    @Query("SELECT * FROM HanimeDownloadEntity WHERE videoCode = :code AND quality = :quality AND storageFolder = '' ORDER BY id DESC LIMIT 1")
    abstract suspend fun findLegacyDownload(code: String, quality: String): HanimeDownloadEntity?

    suspend fun find(key: VideoKey, quality: String) = find(key.videoId, quality, key.siteId.value)
    suspend fun find(key: VideoKey) = findForSite(key.videoId, key.siteId.value)
    suspend fun delete(key: VideoKey, quality: String) = delete(key.videoId, quality, key.siteId.value)
    suspend fun delete(key: VideoKey) = deleteForSite(key.videoId, key.siteId.value)
    suspend fun updateDownloadedLength(key: VideoKey, quality: String, downloaded: Long) =
        updateDownloadedLength(key.videoId, quality, downloaded, key.siteId.value)

}
