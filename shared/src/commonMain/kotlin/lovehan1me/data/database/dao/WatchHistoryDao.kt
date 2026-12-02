package lovehan1me.data.database.dao

import androidx.room.*
import lovehan1me.data.database.entity.WatchHistoryEntity
import kotlinx.coroutines.flow.Flow

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2022/07/02 002 16:47
 */
@Dao
abstract class WatchHistoryDao {

    @Query("SELECT * FROM WatchHistoryEntity WHERE siteId = :siteId ORDER BY watchDate DESC")
    abstract fun loadAll(siteId: String): Flow<MutableList<WatchHistoryEntity>>

    @Query("SELECT * FROM WatchHistoryEntity ORDER BY watchDate DESC")
    abstract suspend fun getAll(): List<WatchHistoryEntity>

    @Delete
    abstract suspend fun delete(history: WatchHistoryEntity)

    @Query("DELETE FROM WatchHistoryEntity")
    abstract suspend fun deleteAll()

    @Query("DELETE FROM WatchHistoryEntity WHERE siteId = :siteId")
    abstract suspend fun deleteForSite(siteId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insert(history: WatchHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(histories: List<WatchHistoryEntity>)

    @Update(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun update(history: WatchHistoryEntity)

    @Query("SELECT * FROM WatchHistoryEntity WHERE siteId = :siteId AND videoCode = :videoCode ORDER BY watchDate DESC, id DESC LIMIT 1")
    abstract suspend fun findBy(videoCode: String, siteId: String): WatchHistoryEntity?

    @Query("SELECT videoCode FROM WatchHistoryEntity WHERE siteId = :siteId AND videoCode IN (:codes)")
    abstract suspend fun getWatchedCodes(codes: List<String>, siteId: String): List<String>

    @Query("UPDATE WatchHistoryEntity SET progress = :progress WHERE siteId = :siteId AND videoCode = :videoCode")
    abstract suspend fun updateProgress(videoCode: String, progress: Long, siteId: String)

    @Transaction
    open suspend fun insertOrUpdate(history: WatchHistoryEntity) {
        val dbEntity = findBy(history.videoCode, history.siteId)
        if (dbEntity != null) {
            val merged = history.copy(
                id = dbEntity.id,
                progress = if (history.progress == 0L) dbEntity.progress else history.progress
            )
            update(merged)
        } else {
            insert(history)
        }
    }
}
