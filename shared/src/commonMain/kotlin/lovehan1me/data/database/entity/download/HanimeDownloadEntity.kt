package lovehan1me.data.database.entity.download

import androidx.room.ColumnInfo
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.site.legacyVideoSite
import lovehan1me.core.platform.downloadFolderFor
import androidx.annotation.IntRange
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import lovehan1me.core.domain.state.DownloadState
import lovehan1me.core.constant.DEF_VIDEO_TYPE
import kotlinx.serialization.Serializable

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2023/08/18 018 21:50
 */
@Serializable
@Entity(
    foreignKeys = [
        ForeignKey(
            entity = DownloadGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.SET_DEFAULT
        )
    ],
    indices = [
        Index(value = ["groupId"]),
        Index(value = ["siteId", "videoCode", "quality"]),
    ]
)
@TypeConverters(HanimeDownloadEntity.StateTypeConverter::class)
data class HanimeDownloadEntity(
    /**
     * 已下载视频的分组ID
     */
    val groupId: Int = DownloadGroupEntity.DEFAULT_GROUP_ID,
    /**
     * 封面地址
     */
    val coverUrl: String,
    /**
     * 封面图片本地地址
     */
    var coverUri: String?,
    /**
     * 影片标题
     */
    val title: String,
    /**
     * 添加日期
     */
    val addDate: Long,
    /**
     * 影片代码
     */
    val videoCode: String,
    /**
     * 影片存储在本地的位置
     */
    val videoUri: String,
    /**
     * 影片质量
     */
    val quality: String,

    /**
     * 影片下载地址
     */
    val videoUrl: String,
    /**
     * 影片长度
     */
    val length: Long,
    /**
     * 影片已下载长度
     */
    val downloadedLength: Long,
    /**
     * 当前状态
     */
    val state: DownloadState = DownloadState.Unknown,

    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    @ColumnInfo(defaultValue = "'hanime1'")
    val siteId: String = legacyVideoSite(coverUrl, videoUrl).value,
    /** 旧任务保留原目录名称。 */
    @ColumnInfo(defaultValue = "''")
    val storageFolder: String = "",

) {
    /**
     * 下载进度
     *
     * 新任务刚入库时 `length == 0`（总长度尚未经 HEAD/首包回填），直接除会抛
     * ArithmeticException 导致下载中列表整页崩溃；此时进度按 0 处理。
     */
    @get:IntRange(from = 0, to = 100)
    val progress get() = if (length <= 0L) 0 else (downloadedLength * 100 / length).toInt().coerceIn(0, 100)

    val videoKey: VideoKey get() = VideoKey(SiteId(siteId), videoCode)
    val downloadFolder: String get() = videoKey.downloadFolderFor(storageFolder)

    val isDownloading get() = state == DownloadState.Downloading

    // 默认后缀唯一源见 lovehan1me.core.constant.DEF_VIDEO_TYPE。
    val suffix get() = videoUri.substringAfterLast(".", DEF_VIDEO_TYPE)

    /**
     * 排序方式
     */
    enum class SortedBy {
        ID, TITLE
    }

    class StateTypeConverter {
        @TypeConverter
        fun from(state: DownloadState): Int = state.mask

        @TypeConverter
        fun to(state: Int): DownloadState = DownloadState.from(state)
    }
}
