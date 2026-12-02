package lovehan1me.core.platform

import lovehan1me.core.domain.source.VideoKey
import androidx.work.WorkManager
import lovehan1me.data.database.dao.Han1meDatabases
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.data.database.entity.download.HanimeDownloadEntity
import lovehan1me.core.util.SafFileManager
import lovehan1me.worker.HanimeDownloadManager
import lovehan1me.worker.HanimeDownloadWorker
import lovehan1me.core.util.application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Android 引擎 = WorkManager 转发；SAF 导入经 CurrentActivityHolder 取 Context。 */
object AndroidDownloadWorkController : DownloadWorkController {
    override fun prune() {
        WorkManager.getInstance(application).pruneWork()
    }

    override suspend fun initialize() {
        HanimeDownloadManager.init()
    }

    override fun runningCount(): Flow<Int> =
        HanimeDownloadWorker.getRunningWorkInfoCount(application)

    override fun updateDownloadLimit(count: Int) {
        HanimeDownloadManager.maxConcurrentDownloadCount = count
    }

    override fun pauseTask(entity: HanimeDownloadEntity) {
        HanimeDownloadManager.stopTask(entity)
    }

    override fun resumeTask(entity: HanimeDownloadEntity) {
        HanimeDownloadManager.resumeTask(entity)
    }

    override fun deleteTask(entity: HanimeDownloadEntity) {
        HanimeDownloadManager.deleteTask(entity)
    }

    override suspend fun addTask(
        video: lovehan1me.core.domain.model.HanimeVideo,
        key: VideoKey,
        quality: String?,
        groupId: Int,
        redownload: Boolean,
    ) {
        val q = quality ?: video.videoUrls.keys.firstOrNull() ?: return
        val previous = Han1meDatabases.download.hanimeDownloadDao.find(key, q)
        if (previous != null && !redownload) return
        val storageFolder = previous?.storageFolder ?: key.storageFolderName()
        HanimeDownloadManager.addTask(
            HanimeDownloadWorker.Args(
                quality = q,
                downloadUrl = video.videoUrls[q]?.link,
                videoType = video.videoUrls[q]?.suffix,
                hanimeName = video.title,
                key = key,
                storageFolder = storageFolder,
                coverUrl = video.coverUrl,
                groupId = groupId,
            ),
            redownload = redownload,
        )
        // M8-1b：恢复迁移前 VideoRouteActions 的入队即写 info.json（本地播放读它）；
        // 写失败不阻塞入队（读侧有 DB 兜底）。
        runCatching {
            lovehan1me.HanimeCacheManager.saveHanimeVideoInfo(
                application, key.downloadFolderFor(storageFolder), video,
            )
        }.onFailure {
            lovehan1me.core.util.LogUtil.w("AndroidDownload", "save info.json failed: ${key.videoId}", it)
        }
    }

    override suspend fun importDownloaded(): Boolean = withContext(Dispatchers.IO) {
        try {
            val context = CurrentActivityHolder.activity ?: return@withContext false
            if (!SafFileManager.checkSafPermissions(context)) return@withContext false
            SafFileManager.scanAndImportHanimeDownloads(context, Han1meDatabases.download.hanimeDownloadDao)
            true
        } catch (e: Exception) {
            false
        }
    }
}
