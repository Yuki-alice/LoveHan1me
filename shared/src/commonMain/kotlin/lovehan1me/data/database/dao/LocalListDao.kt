package lovehan1me.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import lovehan1me.data.database.entity.LocalListEntity
import lovehan1me.data.database.entity.LocalListItemEntity
import kotlinx.coroutines.flow.Flow

data class LocalPlaylistRow(
    val listCode: String,
    val title: String,
    val desc: String,
    val createdAt: Long,
    val updatedAt: Long,
    val total: Int,
    val coverUrl: String?,
)

@Dao
interface LocalListDao {

    @Query(
        """
        SELECT l.listCode, l.title, l.desc, l.createdAt, l.updatedAt,
               (SELECT COUNT(*) FROM LocalListItemEntity i WHERE i.listCode = l.listCode AND i.siteId = :siteId) AS total,
               (SELECT coverUrl FROM LocalListItemEntity i WHERE i.listCode = l.listCode AND i.siteId = :siteId
                ORDER BY addedAt DESC LIMIT 1) AS coverUrl
        FROM LocalListEntity l
        WHERE l.kind = 'playlist'
        ORDER BY l.createdAt DESC
        """
    )
    fun observePlaylists(siteId: String): Flow<List<LocalPlaylistRow>>

    @Query(
        """
        SELECT l.listCode, l.title, l.desc, l.createdAt, l.updatedAt,
               (SELECT COUNT(*) FROM LocalListItemEntity i WHERE i.listCode = l.listCode) AS total,
               (SELECT coverUrl FROM LocalListItemEntity i WHERE i.listCode = l.listCode
                ORDER BY addedAt DESC LIMIT 1) AS coverUrl
        FROM LocalListEntity l
        WHERE l.kind = 'playlist'
        ORDER BY l.createdAt DESC
        """
    )
    suspend fun getPlaylistsOnce(): List<LocalPlaylistRow>

    @Query("SELECT * FROM LocalListEntity WHERE listCode = :listCode LIMIT 1")
    suspend fun getPlaylist(listCode: String): LocalListEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(entity: LocalListEntity)

    @Query("DELETE FROM LocalListEntity WHERE listCode = :listCode")
    suspend fun deletePlaylist(listCode: String)

    @Query("DELETE FROM LocalListItemEntity WHERE listCode = :listCode")
    suspend fun deletePlaylistItems(listCode: String)

    @Query("DELETE FROM LocalListItemEntity")
    suspend fun deleteAllItems()

    @Query("DELETE FROM LocalListEntity")
    suspend fun deleteAllPlaylists()

    @Query("SELECT * FROM LocalListItemEntity WHERE listCode = :listCode AND siteId = :siteId ORDER BY addedAt DESC")
    fun observeItems(listCode: String, siteId: String): Flow<List<LocalListItemEntity>>

    @Query("SELECT * FROM LocalListItemEntity WHERE listCode = :listCode AND siteId = :siteId ORDER BY addedAt DESC")
    suspend fun getItems(listCode: String, siteId: String): List<LocalListItemEntity>

    /**
     * B7-N1：导出专用的一次性全量读取。
     *
     * `exportLocalLists` 原先逐表 `getItems`（P 个播放列表 = P+3 次查询）；
     * 本查询一次拿全表（仍 `addedAt DESC`），调用侧按 `listCode` 分组 ——
     * `groupBy` 保持遭遇顺序，每组内天然仍是 DESC，与逐表查的序列一致。
     */
    @Query("SELECT * FROM LocalListItemEntity ORDER BY addedAt DESC")
    suspend fun getAllItems(): List<LocalListItemEntity>

    @Query(
        "SELECT * FROM LocalListItemEntity WHERE listCode = :listCode AND videoCode = :videoCode AND siteId = :siteId LIMIT 1"
    )
    suspend fun findItem(listCode: String, videoCode: String, siteId: String): LocalListItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItem(entity: LocalListItemEntity)

    @Query("DELETE FROM LocalListItemEntity WHERE listCode = :listCode AND videoCode = :videoCode AND siteId = :siteId")
    suspend fun deleteItem(listCode: String, videoCode: String, siteId: String)

    @Query("SELECT DISTINCT listCode FROM LocalListItemEntity WHERE videoCode = :videoCode AND siteId = :siteId")
    fun observeListCodes(videoCode: String, siteId: String): Flow<List<String>>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM LocalListItemEntity WHERE listCode = 'likes' AND videoCode = :videoCode AND siteId = :siteId)"
    )
    fun observeIsFavorite(videoCode: String, siteId: String): Flow<Boolean>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM LocalListItemEntity WHERE listCode = 'save' AND videoCode = :videoCode AND siteId = :siteId)"
    )
    fun observeIsWatchLater(videoCode: String, siteId: String): Flow<Boolean>
}
