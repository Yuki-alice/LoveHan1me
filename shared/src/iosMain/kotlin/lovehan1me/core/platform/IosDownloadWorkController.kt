package lovehan1me.core.platform

import lovehan1me.core.domain.source.VideoKey
import lovehan1me.site.SiteIdentity
import lovehan1me.core.util.LogUtil
import lovehan1me.core.util.DownloadedVideoName
import lovehan1me.core.util.DownloadThrottle
import lovehan1me.core.constant.EMPTY_STRING
import lovehan1me.core.constant.USER_AGENT
import lovehan1me.data.SettingsRepository
import lovehan1me.data.database.dao.Han1meDatabases
import lovehan1me.data.database.entity.download.DownloadGroupEntity
import lovehan1me.data.database.entity.download.HanimeDownloadEntity
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.core.domain.state.DownloadState
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsChannel
import lovehan1me.data.network.IosProxyClient
import lovehan1me.data.network.createIosTransport
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fseek
import platform.posix.ftruncate
import platform.posix.fileno
import platform.posix.fwrite
import kotlin.time.Clock

/**
 * M8-1a：iOS 下载引擎（B 站式体验的核心执行器）。
 *
 * 1:1 移植 [DesktopDownloadWorkController]（队列结构/分组播种/Range 续传/进度落库语义相同），
 * 平台差异仅三处：
 * - 网络栈：OkHttp → Ktor Darwin（`Range: bytes=n-` 语义相同；Cookie 经 IosCookieBridge，
 *   与 iOS 主网络栈一致，站点防盗链/Referer 头照抄桌面）；
 * - 文件 IO：java.io.RandomAccessFile → posix fopen/fseek/ftruncate/fwrite
 *  （"r+b"+seek+截断 = 桌面 "rwd"+seek+setLength 的等价断点续传）；
 * - 并发容器/线程：ConcurrentHashMap → Mutex 守卫的 MutableMap，
 *   Dispatchers.IO → Dispatchers.Default（Native 无 IO 调度器）。
 *
 * 落盘目录：`Documents/LoveHan1me/downloads/<videoCode>/<title> [<quality>].<suffix>`
 * （与桌面 `<dir>/<videoCode>/…` 同构；根固定 Documents 以便文件 App 导出，
 * 不跟随 safDownloadPath——iOS 无 SAF 且跨端备份可能带入 Android 路径）。
 */
@OptIn(ExperimentalForeignApi::class)
object IosDownloadWorkController : DownloadWorkController {

    private const val TAG = "IosDownload"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** 桌面用 ConcurrentHashMap；Native 无并发 Map，以 Mutex 串行化（见 [withJobs]）。 */
    private val jobsMutex = Mutex()
    private val jobs = mutableMapOf<Pair<VideoKey, String>, Job>()

    private suspend inline fun <T> withJobs(block: MutableMap<Pair<VideoKey, String>, Job>.() -> T): T =
        jobsMutex.withLock { jobs.block() }

    @Volatile
    private var maxConcurrent = 2

    // 并发许可池（对齐桌面 P1-3：通道替代 Semaphore，扩容免重建）。
    private val permits = Channel<Unit>(Channel.UNLIMITED).also { repeat(2) { _ -> it.trySend(Unit) } }

    /** 引擎活性（设置页/调试用；NoOp 平台恒 0） */
    private val activeCount = MutableStateFlow(0)

    override fun prune() {
        // iOS 无 WorkManager 尾账，no-op（对齐桌面）
    }

    override suspend fun initialize() {
        // 全新库 download_groups 为空会导致外键拒绝：先播种再恢复（对齐桌面的播种顺序）
        runCatching { Han1meDatabases.download.downloadGroupDao.insertDefaultGroup() }
            .onFailure { LogUtil.w(TAG, "insertDefaultGroup failed in initialize", it) }
        // 存量自愈：历史 `local://` 占位行回填真实绝对路径（桌面端同因，见其注释）。
        runCatching { repairLegacyVideoUri() }
            .onFailure { LogUtil.w(TAG, "repairLegacyVideoUri failed", it) }
        runCatching {
            Han1meDatabases.download.hanimeDownloadDao.loadAllDownloadingHanimeOnce()
                .filter { it.state == DownloadState.Downloading || it.state == DownloadState.Queued }
                .forEach { startJob(it) }
        }.onFailure { LogUtil.e(TAG, "resume queue failed", it) }
    }

    override fun runningCount(): Flow<Int> = activeCount

    override fun updateDownloadLimit(count: Int) {
        val target = count.coerceAtLeast(1)
        val old = maxConcurrent
        maxConcurrent = target
        if (target == old) return
        if (target > old) {
            // 扩容即时生效：塞差额许可（对齐桌面）。
            repeat(target - old) { permits.trySend(Unit) }
        } else {
            // 缩容后台收回差额许可，不阻塞调用方；在飞任务不受影响（对齐桌面）。
            scope.launch {
                repeat(old - target) { permits.receive() }
            }
        }
    }

    // ── 发起下载（视频页「下载」按钮 → 选清晰度）──

    override suspend fun addTask(
        video: HanimeVideo,
        key: VideoKey,
        quality: String?,
        groupId: Int,
        redownload: Boolean,
    ) = withContext(Dispatchers.Default) {
        val q = quality ?: video.videoUrls.keys.firstOrNull() ?: return@withContext
        val link = video.videoUrls[q]?.link ?: return@withContext
        val suffix = video.videoUrls[q]?.suffix ?: "mp4"
        val db = Han1meDatabases.download
        val dao = db.hanimeDownloadDao

        // 全新库 download_groups 为空会导致外键拒绝（对齐桌面）
        db.downloadGroupDao.insertDefaultGroup()

        if (redownload) {
            dao.delete(key, q)
        } else if (dao.find(key, q) != null) {
            return@withContext
        }

        // 防御：调用方传入的 groupId 对应分组可能已被删除，降级为默认分组
        val safeGroupId = if (db.downloadGroupDao.getGroupById(groupId) != null) {
            groupId
        } else {
            LogUtil.w(TAG, "groupId=$groupId not found, fallback to DEFAULT_GROUP_ID")
            DownloadGroupEntity.DEFAULT_GROUP_ID
        }

        val folder = key.storageFolderName()
        val entity = HanimeDownloadEntity(
            groupId = safeGroupId,
            coverUrl = video.coverUrl,
            title = video.title,
            addDate = Clock.System.now().toEpochMilliseconds(),
            videoCode = key.videoId,
            siteId = key.siteId.value,
            storageFolder = folder,
            // 落盘即写绝对路径（与桌面同因：`local://` 占位会导致缓存解析恒 false → NoContent）。
            videoUri = "${downloadDir()}/$folder/${sanitizeFileName(video.title)} [${sanitizeFileName(q)}].${sanitizeFileName(suffix)}",
            coverUri = null,
            quality = q,
            videoUrl = link,
            length = 0L,
            downloadedLength = 0L,
            state = DownloadState.Queued,
        )
        if (dao.insertIfMissing(entity)) startJob(entity)
    }

    override fun pauseTask(entity: HanimeDownloadEntity) {
        // Map 操作进 scope 串行化（Native 无 ConcurrentHashMap）；取消后落库逻辑对齐桌面
        scope.launch {
            withJobs { remove(taskKey(entity)) }?.cancel()
            Han1meDatabases.download.hanimeDownloadDao.find(entity.videoKey, entity.quality)
                ?.takeIf { it.state == DownloadState.Downloading || it.state == DownloadState.Queued }
                ?.let {
                    Han1meDatabases.download.hanimeDownloadDao.update(
                        it.copy(state = DownloadState.Paused),
                    )
                }
        }
    }

    override fun resumeTask(entity: HanimeDownloadEntity) {
        scope.launch {
            Han1meDatabases.download.hanimeDownloadDao.update(entity.copy(state = DownloadState.Queued))
            startJob(entity)
        }
    }

    override fun deleteTask(entity: HanimeDownloadEntity) {
        scope.launch {
            withJobs { remove(taskKey(entity)) }?.cancel()
            Han1meDatabases.download.hanimeDownloadDao.delete(entity.videoKey, entity.quality)
            deletePath(videoFilePath(entity))
        }
    }

    override suspend fun importDownloaded(): Boolean = withContext(Dispatchers.Default) {
        // 阶段一⑦：与桌面同构的自家目录扫描（Documents/LoveHan1me/downloads）。
        // 沙盒固定根，无需选目录器；命名解析复用共享 DownloadedVideoName。
        val fm = NSFileManager.defaultManager
        val root = downloadDir()
        val top = fm.contentsOfDirectoryAtPath(root, null)?.filterIsInstance<String>()
            ?: return@withContext false
        val db = Han1meDatabases.download
        db.downloadGroupDao.insertDefaultGroup()
        val dao = db.hanimeDownloadDao
        var imported = 0
        top.forEach { child ->
            val sub = "$root/$child"
            // 非目录（散文件）在 contentsOfDirectoryAtPath 返回 null → 跳过
            val files = fm.contentsOfDirectoryAtPath(sub, null)?.filterIsInstance<String>()
                ?: return@forEach
            val folder = child.trim()
            if (folder.isBlank()) return@forEach
            files.forEach { name ->
                if (!name.endsWith(".mp4", ignoreCase = true)) return@forEach
                val parsed = DownloadedVideoName.parse(name) ?: return@forEach
                val key = videoKeyForDownloadFolder(folder)
                if (dao.find(key, parsed.second) != null ||
                    (folder == key.videoId && dao.findLegacyDownload(folder, parsed.second) != null)
                ) return@forEach
                val full = "$sub/$name"
                val size = fileSizeOf(full)
                dao.insert(
                    HanimeDownloadEntity(
                        groupId = DownloadGroupEntity.DEFAULT_GROUP_ID,
                        coverUrl = EMPTY_STRING,
                        title = parsed.first,
                        addDate = fileModifiedAt(full),
                        videoCode = key.videoId,
                        siteId = key.siteId.value,
                        storageFolder = folder.takeUnless { it == key.videoId }.orEmpty(),
                        // 落盘即写绝对路径（此前写 `local://` 占位导致缓存解析恒 false）。
                        videoUri = full,
                        coverUri = null,
                        quality = parsed.second,
                        videoUrl = EMPTY_STRING,
                        length = size,
                        downloadedLength = size,
                        state = DownloadState.Finished,
                    )
                )
                imported++
            }
        }
        LogUtil.d(TAG, "importDownloaded: $imported 条")
        imported > 0
    }

    override fun supportsExternalImport(): Boolean = true

    /**
     * 阶段一⑦：导入经 DocumentPicker 选中的单个外部文件。
     *
     * @param tempPath 选择器拷贝到临时目录的路径（文件名即原文件名，见
     * copyPickedToTemp）。mp4 之外拒绝（suffix 反解约束，见 importDownloaded）。
     * 文件按自家落盘约定搬进下载树后再走同一套扫描入库：
     * - 已是 `title [quality].mp4` 形式：保留名，目录挂靠 `imported-<title>`；
     * - 否则：重命名为 `<stem> [imported].mp4`，目录 `imported-<stem>`。
     */
    override suspend fun importExternalFile(tempPath: String): Boolean =
        withContext(Dispatchers.Default) {
            val fm = NSFileManager.defaultManager
            val origName = tempPath.substringAfterLast('/')
            if (!origName.endsWith(".mp4", ignoreCase = true)) {
                LogUtil.w(TAG, "importExternalFile: only mp4 supported: $origName")
                fm.removeItemAtPath(tempPath, null)
                return@withContext false
            }
            val parsed = DownloadedVideoName.parse(origName)
            val dirName: String
            val fileName: String
            if (parsed != null) {
                dirName = "imported-${sanitizeFileName(parsed.first)}"
                fileName = origName
            } else {
                val safe = sanitizeFileName(origName.substringBeforeLast('.'))
                dirName = "imported-$safe"
                fileName = "$safe [imported].mp4"
            }
            val quality = DownloadedVideoName.parse(fileName)?.second ?: return@withContext false
            val dao = Han1meDatabases.download.hanimeDownloadDao
            val key = VideoKey(SiteIdentity.currentVideoSite.id, dirName)
            if (dao.find(key, quality) != null) {
                fm.removeItemAtPath(tempPath, null)
                return@withContext true
            }
            val destDir = videoFolderPath(key.storageFolderName())
            ensureDir(destDir)
            val dest = "$destDir/$fileName"
            fm.removeItemAtPath(dest, null)
            if (!fm.moveItemAtPath(tempPath, dest, null)) {
                LogUtil.e(TAG, "importExternalFile: move failed: $tempPath")
                return@withContext false
            }
            importDownloaded()
        }

    private fun fileSizeOf(path: String): Long {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null)
        return (attrs?.get(NSFileSize) as? NSNumber)?.longLongValue() ?: 0L
    }

    private fun fileModifiedAt(path: String): Long {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null)
        val date = attrs?.get(NSFileModificationDate) as? NSDate
        return date?.timeIntervalSince1970?.times(1000)?.toLong()
            ?: Clock.System.now().toEpochMilliseconds()
    }

    // ── 内部：执行器 ──

    private fun taskKey(entity: HanimeDownloadEntity) = entity.videoKey to entity.quality

    private fun documentsDir(): String =
        (NSSearchPathForDirectoriesInDomains(
            NSDocumentDirectory,
            NSUserDomainMask,
            true,
        ).first() as String)

    private fun downloadDir(): String = "${documentsDir()}/LoveHan1me/downloads"

    /** 设置页展示用（与落盘同源）。iOS 沙盒固定，不可改。 */
    internal fun currentDownloadDir(): String = downloadDir()

    private fun videoFolderPath(videoCode: String) = "${downloadDir()}/$videoCode"

    private fun sanitizeFileName(name: String) =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "video" }

    private fun videoFilePath(entity: HanimeDownloadEntity): String =
        "${videoFolderPath(entity.downloadFolder)}/${sanitizeFileName(entity.title)} [${sanitizeFileName(entity.quality)}].${sanitizeFileName(entity.suffix)}"

    private fun ensureDir(path: String) {
        NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)
    }

    private fun deletePath(path: String) {
        val fm = NSFileManager.defaultManager
        if (fm.fileExistsAtPath(path)) {
            // 目录递归删除（等价 File.deleteRecursively）
            fm.removeItemAtPath(path, null)
        }
    }

    /**
     * 把 DB 行的 `videoUri` 还原为本地绝对路径（含遗留 `local://` 占位兼容，对齐桌面）。
     *
     * @return 存在的文件绝对路径；不存在返回 null。
     */
    internal fun resolveVideoFile(videoUriPath: String, quality: String?, title: String?): String? {
        val fm = NSFileManager.defaultManager
        if (!videoUriPath.startsWith("local://")) {
            val raw = videoUriPath.removePrefix("file://")
            return raw.takeIf { fm.fileExistsAtPath(it) }
        }
        val code = videoUriPath.removePrefix("local://").substringBefore('?').trim()
        if (code.isBlank()) return null
        if (!title.isNullOrBlank() && !quality.isNullOrBlank()) {
            val expected = "${videoFolderPath(code)}/${sanitizeFileName(title)} [$quality].mp4"
            if (fm.fileExistsAtPath(expected)) return expected
            fm.contentsOfDirectoryAtPath(videoFolderPath(code), null)
                ?.filterIsInstance<String>()
                ?.firstOrNull { it.contains("[$quality]") }
                ?.let { return "${videoFolderPath(code)}/$it" }
        }
        return fm.contentsOfDirectoryAtPath(videoFolderPath(code), null)
            ?.filterIsInstance<String>()
            ?.firstOrNull { it.endsWith(".mp4", ignoreCase = true) }
            ?.let { "${videoFolderPath(code)}/$it" }
    }

    /** 存量自愈：把 `local://` 行回填为真实绝对路径（见 initialize 调用处）。 */
    private suspend fun repairLegacyVideoUri() {
        val dao = Han1meDatabases.download.hanimeDownloadDao
        val legacy = runCatching { dao.getAll() }.getOrDefault(emptyList())
            .filter { it.videoUri.startsWith("local://") }
        legacy.forEach { entity ->
            val path = resolveVideoFile(entity.videoUri, entity.quality, entity.title)
            if (path != null) {
                runCatching { dao.update(entity.copy(videoUri = path)) }
            }
        }
    }

    override suspend fun openVideoExternally(videoUriPath: String): ExternalOpenOutcome =
        withContext(Dispatchers.Default) {
            val dao = Han1meDatabases.download.hanimeDownloadDao
            val entity = runCatching {
                dao.getAll().firstOrNull { it.videoUri == videoUriPath }
            }.getOrNull()
            val path = resolveVideoFile(videoUriPath, entity?.quality, entity?.title)
                ?: return@withContext ExternalOpenOutcome.FileMissing
            try {
                val url = platform.Foundation.NSURL.fileURLWithPath(path)
                // 分享面板已呈现即算成功（用户取消不报错；iPad 无锚点时 present 返回 false，
                // 但文件仍在「文件」App 可见，按已调起处理，调用方 toast 提示位置即可）。
                lovehan1me.core.util.presentActivitySheet(listOf(url))
                ExternalOpenOutcome.Opened
            } catch (_: Exception) {
                ExternalOpenOutcome.Unsupported
            }
        }

    /**
     * suspend 以保证注册同步（对齐桌面 `jobs[key] = scope.launch{}` 的同步语义：
     * 调用方 addTask/initialize/resume 均为 suspend 上下文；若改为异步注册，
     * 紧随的 pauseTask 会因查不到 job 而漏取消）。
     */
    private suspend fun startJob(entity: HanimeDownloadEntity) {
        val key = taskKey(entity)
        withJobs {
            if (containsKey(key)) return
            put(key, scope.launch {
                permits.receive()
                try {
                    runDownload(entity)
                } finally {
                    permits.trySend(Unit)
                }
            })
        }
    }

    private suspend fun runDownload(entity0: HanimeDownloadEntity) {
        val dao = Han1meDatabases.download.hanimeDownloadDao
        val entity = dao.find(entity0.videoKey, entity0.quality) ?: return
        val filePath = videoFilePath(entity)
        ensureDir(filePath.substringBeforeLast('/'))

        dao.update(entity.copy(state = DownloadState.Downloading))
        activeCount.value = withJobs { size }

        var downloaded = entity.downloadedLength
        if (downloaded < 0 || (entity.length in 1 until downloaded)) downloaded = 0

        // B5-0：按当前设置快照限速（0 = 不限速，await 直接返回）。
        val throttle = DownloadThrottle(SettingsRepository.downloadSpeedLimitBytes)

        try {
            httpClient.withClient { client ->
                client.prepareGet {
                    url(entity.videoUrl)
                    header("User-Agent", USER_AGENT)
                    header("Referer", SettingsRepository.baseUrl)
                    if (downloaded > 0) header("Range", "bytes=$downloaded-")
                }.execute { response ->
                    val code = response.status.value
                    check(response.status.isSuccess() || code == 206) { "HTTP $code" }
                    val isPartial = code == 206
                    val contentLength = response.contentLength()
                    // 服务器不支持 Range（返回 200 全量）时必须从头重写，否则文件前段重复损坏
                    if (!isPartial && downloaded > 0) {
                        LogUtil.d(TAG, "server ignored Range, restart from 0")
                        downloaded = 0
                    }
                    if (contentLength != null && contentLength > 0) {
                        val total = downloaded + contentLength
                        if (entity.length != total) {
                            dao.update(entity.copy(length = total, state = DownloadState.Downloading))
                        }
                    }

                    // 等价 RandomAccessFile("rwd")+seek+setLength：续传位 seek 并截断旧尾
                    val fp = if (downloaded > 0) {
                        fopen(filePath, "r+b")?.also {
                            fseek(it, downloaded, SEEK_SET)
                            ftruncate(fileno(it), downloaded)
                        }
                    } else {
                        null
                    } ?: fopen(filePath, "wb")?.also { downloaded = 0 }
                    ?: throw IllegalStateException("cannot open file: $filePath")
                    try {
                        val channel = response.bodyAsChannel()
                        val buffer = ByteArray(64 * 1024)
                        var lastFlush = 0L
                        while (currentCoroutineContext().isActive) {
                            val n = channel.readAvailable(buffer, 0, buffer.size)
                            if (n == -1) break
                            buffer.usePinned { pinned ->
                                fwrite(pinned.addressOf(0), 1UL, n.toULong(), fp)
                            }
                            downloaded += n
                            throttle.await(n)
                            val now = Clock.System.now().toEpochMilliseconds()
                            if (now - lastFlush >= 1_000) {
                                lastFlush = now
                                fflush(fp)
                                dao.updateDownloadedLength(entity.videoKey, entity.quality, downloaded)
                            }
                        }
                        fflush(fp)
                    } finally {
                        fclose(fp)
                    }
                }
            }

            // 正常读完流 = 完成；length 未知（chunked）时用实际字节数回填，否则 UI 进度除零
            val fresh = dao.find(entity.videoKey, entity.quality)
            if (fresh != null) {
                val finalLength = maxOf(fresh.length, downloaded)
                // 完成即回填真实落盘路径（addTask 已预写；存量 local:// 行在此自愈）。
                dao.update(
                    fresh.copy(
                        length = finalLength,
                        downloadedLength = finalLength,
                        state = DownloadState.Finished,
                        videoUri = filePath,
                    )
                )
                LogUtil.d(TAG, "finished: ${entity.title} (${finalLength} bytes)")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 暂停/删除：pauseTask 已把状态落库，这里只保证不误标失败
            dao.find(entity.videoKey, entity.quality)?.let {
                if (it.state == DownloadState.Downloading) {
                    dao.update(it.copy(state = DownloadState.Paused, downloadedLength = downloaded))
                }
            }
            throw e
        } catch (e: Exception) {
            LogUtil.e(TAG, "download failed: ${entity.title}", e)
            // 带上已下字节：续传靠 downloadedLength 定位，只落 1s 前的进度等于白下最后一段。
            // 内层 finally 已 fclose（会先 flush），故这里的 downloaded 是真实落盘字节数。
            dao.find(entity.videoKey, entity.quality)?.let {
                dao.update(it.copy(state = DownloadState.Failed, downloadedLength = downloaded))
            }
        } finally {
            withJobs { remove(taskKey(entity0)) }
            activeCount.value = withJobs { size }
        }
    }

    /**
     * 下载专用 Darwin 客户端（不对齐主网络栈的 15s 整请求超时——流式下载必然超限；
     * 超时语义对齐桌面 OkHttp：connect 15s / 读空闲 30s；Cookie 照抄主栈 Bridge）。
     *
     * 重试与主栈同谓词（幂等 GET + 传输异常才重试，诚实失败不重试）：
     * 只覆盖建连/响应头阶段；body 中途断流落在调用方循环里，
     * 按已落盘字节标失败、用户手动重试走 Range 续传（重试整个请求反而会重下）。
     */
    private val httpClient = IosProxyClient { proxy ->
        // 网络优化 1.1：装配细节（ECH/Cookie/重试/会话钩子）收进 createIosTransport，
        // 此处只保留下载链的档位取值。超时语义不变（对齐桌面 OkHttp connect 15s / 读空闲 30s）。
        createIosTransport(

            connectTimeoutMillis = 15_000,
            socketTimeoutMillis = 30_000,
            retry = true,
            proxyDictionary = proxy,
        )
    }
}

/** M8-1a：跨模块薄封装（[downloadWorkController] 是 internal；供冒烟/壳层用，对齐桌面）。 */
fun iosDownloadWorkController(): DownloadWorkController = IosDownloadWorkController
