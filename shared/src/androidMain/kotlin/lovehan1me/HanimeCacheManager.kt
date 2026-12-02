package lovehan1me

import lovehan1me.core.domain.source.VideoKey
import lovehan1me.data.SettingsRepository
import lovehan1me.data.HJson

import android.content.Context
import lovehan1me.core.util.LogUtil
import lovehan1me.core.constant.DEF_VIDEO_TYPE
import androidx.annotation.WorkerThread
import lovehan1me.data.DatabaseRepo
import lovehan1me.site.hanime1.HanimeLink
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.core.util.SafFileManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @since 2025/3/5 20:11
 */
object HanimeCacheManager {

    private const val CACHE_INFO_FILE = "info.json"
    private val _storageSwitchNotice = MutableStateFlow(false)
    val storageSwitchNotice = _storageSwitchNotice.asStateFlow()

    /**
     * 保存 HanimeVideo 信息，用于下载后直接在 APP 内观看
     */
    @OptIn(ExperimentalSerializationApi::class)
    @WorkerThread
    suspend fun saveHanimeVideoInfo(context: Context, videoCode: String, info: HanimeVideo) {
        val folder = HanimeFileManager.getDownloadVideoFolder(context, videoCode) // 已封装 SAF/普通路径
        val cacheFile = File(folder, CACHE_INFO_FILE)
        val cacheUri = SafFileManager.getDownloadVideoFileUri(context, videoCode, CACHE_INFO_FILE)

        try {
            if (cacheUri != null) {
                // --- SAF 写入 ---
                context.contentResolver.openOutputStream(cacheUri, "rwt")?.use { os ->
                    HJson.encodeToStream(info, os)
                    LogUtil.d("FileSave", "✅ SAF write completed")
                } ?: throw IOException("无法打开 SAF Uri 输出流: $cacheUri")
            } else {
                LogUtil.d("FileSave", "📝 Using regular file write method")
                // --- 普通文件写入 ---
                cacheFile.atomicWrite { outputStream ->
                    HJson.encodeToStream(info, outputStream)
                    LogUtil.d("FileSave", "✅ Regular write completed")
                }
            }

            LogUtil.i("FileSave", "✅ Save video info OK: ${cacheFile.absolutePath}\n${info}")

        } catch (e: IOException) {
            val errorMsg = e.message.orEmpty()
            val isPathRelatedError = (errorMsg.contains("ENOENT") ||
                    errorMsg.contains("EEXIST") ||
                    errorMsg.contains("Permission denied") ||
                    errorMsg.contains("failed"))
            val shouldSwitch = isPathRelatedError && !SettingsRepository.isUsePrivateStorage

            if (shouldSwitch) {
                notifyStorageSwitch()
                LogUtil.w("FileSave", "⛔ 写入失败 (${e.message})，切换为私有路径")
                SettingsRepository.setUsePrivateStorage(true)
                return saveHanimeVideoInfo(context, videoCode, info) // ⬅️ 重试一次
            }

            LogUtil.e("FileSave", "❌ Save video info failed: ${cacheFile.absolutePath}", e)
            throw e
        } catch (e: Exception) {
            LogUtil.e("FileSave", "❌ Unexpected error: ${cacheFile.absolutePath}", e)
            throw e
        }
    }
    private fun notifyStorageSwitch() {
        _storageSwitchNotice.value = true
    }

    fun dismissStorageSwitchNotice() {
        _storageSwitchNotice.value = false
    }

    // 缓解写入冲突 (仅 File 模式下用)
    private fun File.atomicWrite(block: (OutputStream) -> Unit) {
        parentFile?.mkdirs()
        val tempFile = File("$absolutePath.tmp")
        if (tempFile.exists()) tempFile.delete()
        if (this.exists()) this.delete()
        try {
            FileOutputStream(tempFile,false).use { fos ->
                block(fos)
                fos.fd.sync()
            }
            if (!tempFile.renameTo(this)) {
                tempFile.copyTo(this, overwrite = true)
                tempFile.delete()
            }
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    /**
     * 加载 HanimeVideo 信息，用于下载后直接在 APP 内观看
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun loadHanimeVideoInfo(context: Context, key: VideoKey): Flow<HanimeVideo?> {
        return flow {
            val entity = DatabaseRepo.HanimeDownload.find(key)
            if (entity != null) {
                val folder = HanimeFileManager.getDownloadVideoFolder(context, entity.downloadFolder)
                val cacheFile = File(folder, CACHE_INFO_FILE)
                val cacheUri = SafFileManager.getDownloadVideoFileUri(context, entity.downloadFolder, CACHE_INFO_FILE)
                val info = kotlin.runCatching {
                    when {
                        cacheUri != null -> context.contentResolver.openInputStream(cacheUri)?.use {
                            HJson.decodeFromStream<HanimeVideo?>(it)
                        }
                        cacheFile.exists() -> cacheFile.inputStream().use {
                            HJson.decodeFromStream<HanimeVideo?>(it)
                        }
                        else -> null
                    }
                }.getOrNull()
                // M8-1b：迁移后 saveHanimeVideoInfo 调用点丢失，存量 info.json 缺失时
                // 此处曾 emit(null) → NoContent →「可能该影片不存在」。缺失则用 DB 行兜底，
                // 播放仅需 title/videoUrls/cover（下文 copy 回填），简介等元数据为空。
                val base = info ?: HanimeVideo(
                    title = entity.title,
                    coverUrl = entity.coverUrl,
                    chineseTitle = null,
                    introduction = null,
                    uploadTime = null,
                    videoUrls = linkedMapOf(),
                    tags = emptyList(),
                )
                emit(
                    base.copy(
                        videoUrls = linkedMapOf(
                            entity.quality to HanimeLink(
                                entity.videoUri, DEF_VIDEO_TYPE
                            )
                        ),
                        coverUrl = entity.coverUri ?: entity.coverUrl
                    )
                )
            } else {
                emit(null)
            }
        }.flowOn(Dispatchers.IO)
    }
}
