package lovehan1me.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.site.legacyVideoSite
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2022/07/02 002 13:13
 */
@Serializable
@Entity(indices = [Index(value = ["siteId", "videoCode"])])
data class WatchHistoryEntity(
    val coverUrl: String,
    val title: String,
    val releaseDate: Long,
    val watchDate: Long,
    val videoCode: String,
    val progress: Long = 0L,
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    @ColumnInfo(defaultValue = "'hanime1'")
    val siteId: String = legacyVideoSite(coverUrl).value,
) {

    val videoKey: VideoKey get() = VideoKey(SiteId(siteId), videoCode)

    val releaseDateDays: Int
        get() = (releaseDate / (24 * 60 * 60 * 1000)).toInt()
}
