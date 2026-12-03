package lovehan1me.core.platform

import lovehan1me.core.domain.source.VideoKey
import lovehan1me.core.util.LogUtil
import lovehan1me.core.constant.DESKTOP_USER_AGENT
import lovehan1me.core.constant.EMPTY_STRING
import lovehan1me.core.util.DownloadedVideoName
import lovehan1me.core.util.DownloadThrottle
import lovehan1me.core.constant.USER_AGENT
import lovehan1me.data.SettingsRepository
import lovehan1me.data.database.dao.Han1meDatabases
import lovehan1me.data.database.entity.download.DownloadGroupEntity
import lovehan1me.data.database.entity.download.HanimeDownloadEntity
import lovehan1me.data.network.HanimeDns
import lovehan1me.data.network.HCookieJar
import lovehan1me.data.network.HanimeProxySelector
import lovehan1me.data.network.ServiceCreator
import lovehan1me.data.network.egress.EgressPurpose
import lovehan1me.data.network.interceptor.DirectEchInterceptor
import lovehan1me.data.network.interceptor.RetryInterceptor
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.core.domain.state.DownloadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * 桌面下载引擎（B 站式体验的核心执行器）。
 *
 * - Room 库是唯一事实源：任务/进度全部落库，UI 直接观察 DB 流；
 * - 协程队列 + [Semaphore] 并发上限，进程重启经 [initialize] 从 DB 恢复未完成任务；
 * - OkHttp 流式下载：`Range: bytes=downloaded-` 断点续传（对齐 Android Worker 的
 *   RandomAccessFile + seek 行为），每秒把 `downloadedLength` 写回 DB；
 * - UA 与播放层一致（站点直链有防盗链，Referer 取当前站点）；
 * - 落盘目录：`SettingsRepository.safDownloadPath`（桌面复用该设置语义=下载目录），
 *   未配置时默认 `~/LoveHan1me/downloads`；结构 `<dir>/<videoCode>/<title> [<quality>].<suffix>`
 *   与 Android 的 getDownloadVideoFolder 对齐，删除逻辑直接删目录。
 */
object DesktopDownloadWorkController : DownloadWorkController {

    private const val TAG = "DesktopDownload"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Pair<VideoKey, String>, Job>()

    @Volatile
    private var maxConcurrent = 2

    /**
     * P1-3：并发许可池（替代 `Semaphore`）。
     *
     * `kotlinx.coroutines.Semaphore.release()` 禁止无归还的凭空放行，
     * 扩容只能重建实例 —— 而重建瞬间在飞任务的归还会落到旧实例上丢失。
     * 通道方案无此约束：扩容只管塞、缩容只管取，在飞任务的收发永远配对。
     * 不变量：`permits.size + 在飞任务数 == maxConcurrent`（静稳时 `permits.size` 即上限）。
     */
    private val permits = Channel<Unit>(Channel.UNLIMITED).also { repeat(2) { _ -> it.trySend(Unit) } }

    /** 引擎活性（设置页/调试用；NoOp 平台恒 0） */
    private val activeCount = MutableStateFlow(0)

    /**
     * 空闲许可数记账（仅测试/诊断读；正常路径看 runningCount / DB 状态）。
     *
     * 与通道配对维护：塞许可时 +1、取走时 -1，调用处均在取/塞同一行紧随其后。
     * 测试场景无在飞任务，不存在读写竞态；生产环境仅作诊断读数，不参与调度。
     */
    private val freePermits = AtomicInteger(2)

    /** 当前可用许可数（测试用）。 */
    internal val availableDownloadPermits: Int get() = freePermits.get()

    override fun prune() {
        // 桌面无 WorkManager 尾账，no-op
    }

    override suspend fun initialize() {
        // 全新桌面库按 v5 直接建表不走 Migration4To5，download_groups 为空会导致外键拒绝
        runCatching { Han1meDatabases.download.downloadGroupDao.insertDefaultGroup() }
            .onFailure { LogUtil.w(TAG, "insertDefaultGroup failed in initialize", it) }
        // 存量修复：历史版本 addTask 落盘写的是 `local://<code>` 占位（finish 也未回填），
        // 导致缓存解析（File("local://…").isFile ≡ false）恒判文件缺失、本地播放进 NoContent。
        // 此处把能还原的逐行回填为绝对路径；还原不了的保留（播放时仍提示缺文件）。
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
            // 扩容即时生效：塞差额许可（持有者为零，无人受影响）。
            repeat(target - old) { permits.trySend(Unit); freePermits.incrementAndGet() }
        } else {
            // 缩容后台慢慢收回差额许可（不阻塞设置页调用方；在飞任务不受影响，
            // 归还的许可被这里消化，新任务上限自然落到 target）。
            scope.launch {
                repeat(old - target) { permits.receive(); freePermits.decrementAndGet() }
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
    ) = withContext(Dispatchers.IO) {
        val q = quality ?: video.videoUrls.keys.firstOrNull() ?: return@withContext
        val link = video.videoUrls[q]?.link ?: return@withContext
        val suffix = video.videoUrls[q]?.suffix ?: "mp4"
        val db = Han1meDatabases.download
        val dao = db.hanimeDownloadDao

        // 全新桌面库按 v5 直接建表不走 Migration4To5，download_groups 为空会导致外键拒绝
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
            addDate = Instant.now().toEpochMilli(),
            videoCode = key.videoId,
            siteId = key.siteId.value,
            storageFolder = folder,
            // 落盘即写绝对路径（缓存解析/本地播放/外部打开三处直接 stat 该字段）：
            // 历史占位 `local://` 已证明会连环炸（解析恒 false → NoContent），不再使用。
            videoUri = File(
                File(downloadDir(), folder),
                "${sanitizeFileName(video.title)} [${sanitizeFileName(q)}].${sanitizeFileName(suffix)}",
            ).absolutePath,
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
        jobs.remove(taskKey(entity))?.cancel()
        scope.launch {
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
        jobs.remove(taskKey(entity))?.cancel()
        scope.launch {
            Han1meDatabases.download.hanimeDownloadDao.delete(entity.videoKey, entity.quality)
            videoFile(entity).delete()
        }
    }

    // ── 内部：执行器 ──

    private fun taskKey(entity: HanimeDownloadEntity) = entity.videoKey to entity.quality

    private fun downloadDir(): File {
        val configured = SettingsRepository.current.safDownloadPath
        return File(configured?.takeIf { it.isNotBlank() } ?: System.getProperty("user.home"))
            .let { if (it.name == "downloads") it else File(it, "LoveHan1me/downloads") }
    }

    /** 设置页展示用（与落盘同源，不分头写第二份目录推导）。 */
    internal fun currentDownloadDir(): File = downloadDir()

    /**
     * 把 DB 行的 `videoUri` 还原为本地文件（含遗留 `local://` 占位兼容）。
     *
     * - 绝对路径 / `file://`：直接 stat；
     * - `local://<code>`：按落盘约定重算期望文件名，命中则返回；标题被外部改名时
     *   退化为目录扫描（`[quality]` 优先，否则首个视频文件），扫不到返回 null。
     */
    internal fun resolveVideoFile(videoUriPath: String, quality: String?, title: String?): File? {
        val raw = videoUriPath.removePrefix("file://")
        if (!raw.startsWith("local://")) {
            val f = File(raw)
            return f.takeIf { it.isFile }
        }
        val code = raw.removePrefix("local://").substringBefore('?').trim()
        if (code.isBlank()) return null
        val dir = File(downloadDir(), code)
        if (!dir.isDirectory) return null
        if (!title.isNullOrBlank() && !quality.isNullOrBlank()) {
            // 后缀从 title 反解不到时按 mp4 试（历史占位 suffix 恒 mp4，与落盘一致）。
            val expected = File(dir, "${sanitizeFileName(title)} [$quality].mp4")
            if (expected.isFile) return expected
            dir.listFiles()?.firstOrNull {
                it.isFile && it.name.contains("[$quality]")
            }?.let { return it }
        }
        return dir.listFiles()?.firstOrNull {
            it.isFile && it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov", "m4v")
        }
    }

    /** 存量自愈：把 `local://` 行回填为真实绝对路径（见 initialize 调用处）。 */
    private suspend fun repairLegacyVideoUri() {
        val dao = Han1meDatabases.download.hanimeDownloadDao
        // 全量直读一次（未完成 + 已完成都在 HanimeDownloadEntity 同表，state 区分即可）；
        // downloaded 流是 StateFlow 快照，initialize 时可能尚未订阅，直读最稳。
        val legacy = runCatching { dao.getAll() }.getOrDefault(emptyList())
            .filter { it.videoUri.startsWith("local://") }
        legacy.forEach { entity ->
            val file = resolveVideoFile(entity.videoUri, entity.quality, entity.title)
            if (file != null) {
                runCatching { dao.update(entity.copy(videoUri = file.absolutePath)) }
            }
        }
    }

    override suspend fun openVideoExternally(videoUriPath: String): ExternalOpenOutcome =
        withContext(Dispatchers.IO) {
            val dao = Han1meDatabases.download.hanimeDownloadDao
            // videoUri → (quality,title) 需要反查 DB 做遗留还原；查不到则按裸路径试。
            val entity = runCatching {
                dao.getAll().firstOrNull { it.videoUri == videoUriPath }
            }.getOrNull()
            val file = resolveVideoFile(videoUriPath, entity?.quality, entity?.title)
                ?: return@withContext ExternalOpenOutcome.FileMissing
            try {
                if (!java.awt.Desktop.isDesktopSupported() ||
                    !java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)
                ) {
                    return@withContext ExternalOpenOutcome.Unsupported
                }
                java.awt.Desktop.getDesktop().open(file)
                ExternalOpenOutcome.Opened
            } catch (_: Exception) {
                ExternalOpenOutcome.Unsupported
            }
        }

    private fun sanitizeFileName(name: String) =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "video" }

    /**
     * 阶段一⑦：从下载目录导入已存在的视频。
     *
     * 目录结构与 [addTask] 的落盘约定一致：`<dir>/<videoCode>/<title> [<quality>].<suffix>`。
     * 桌面端不写 info.json（Android 端靠 SAF 扫描 + info.json 还原），所以这里只能
     * **从目录名/文件名反解** videoCode、标题与清晰度；封面等元信息缺失（走占位图）。
     *
     * 已在库中的（videoCode + quality）跳过，可重复调用。
     */
    override suspend fun importDownloaded(): Boolean = withContext(Dispatchers.IO) {
        val root = downloadDir()
        if (!root.isDirectory) return@withContext false
        val db = Han1meDatabases.download
        db.downloadGroupDao.insertDefaultGroup()
        val dao = db.hanimeDownloadDao
        var imported = 0
        root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val folder = dir.name.trim()
            if (folder.isBlank()) return@forEach
            dir.listFiles()?.filter(File::isFile)?.forEach { file ->
                val parsed = DownloadedVideoName.parse(file.name) ?: return@forEach
                val key = videoKeyForDownloadFolder(folder)
                if (dao.find(key, parsed.second) != null ||
                    (folder == key.videoId && dao.findLegacyDownload(folder, parsed.second) != null)
                ) return@forEach
                val size = file.length()
                dao.insert(
                    HanimeDownloadEntity(
                        groupId = DownloadGroupEntity.DEFAULT_GROUP_ID,
                        coverUrl = EMPTY_STRING,
                        title = parsed.first,
                        addDate = file.lastModified().takeIf { it > 0L }
                            ?: Instant.now().toEpochMilli(),
                        videoCode = key.videoId,
                        siteId = key.siteId.value,
                        storageFolder = folder.takeUnless { it == key.videoId }.orEmpty(),
                        videoUri = file.absolutePath,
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

    private fun videoFile(entity: HanimeDownloadEntity): File = File(
        File(downloadDir(), entity.downloadFolder),
        "${sanitizeFileName(entity.title)} [${sanitizeFileName(entity.quality)}].${sanitizeFileName(entity.suffix)}",
    )

    private fun startJob(entity: HanimeDownloadEntity) {
        val key = taskKey(entity)
        if (jobs.containsKey(key)) return
        jobs[key] = scope.launch {
            permits.receive()
            freePermits.decrementAndGet()
            try {
                runDownload(entity)
            } finally {
                permits.trySend(Unit)
                freePermits.incrementAndGet()
            }
        }
    }

    private suspend fun runDownload(entity0: HanimeDownloadEntity) {
        val dao = Han1meDatabases.download.hanimeDownloadDao
        val entity = dao.find(entity0.videoKey, entity0.quality) ?: return
        val file = videoFile(entity)
        file.parentFile?.mkdirs()

        dao.update(entity.copy(state = DownloadState.Downloading))
        activeCount.value = jobs.size

        var downloaded = entity.downloadedLength
        if (downloaded < 0 || (entity.length in 1 until downloaded)) downloaded = 0

        // B5-0：按当前设置快照限速（0 = 不限速，await 直接返回）。
        val throttle = DownloadThrottle(SettingsRepository.downloadSpeedLimitBytes)

        val request = Request.Builder()
            .url(entity.videoUrl)
            .header("User-Agent", USER_AGENT)
            .header("Referer", SettingsRepository.baseUrl)
            .apply { if (downloaded > 0) header("Range", "bytes=$downloaded-") }
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful || response.code == 206) { "HTTP ${response.code}" }
                val body = response.body ?: throw IOException("empty body")
                val isPartial = response.code == 206
                val contentLength = body.contentLength()
                // 服务器不支持 Range（返回 200 全量）时必须从头重写，否则文件前段重复损坏
                if (!isPartial && downloaded > 0) {
                    LogUtil.d(TAG, "server ignored Range, restart from 0")
                    downloaded = 0
                }
                if (contentLength > 0) {
                    val total = downloaded + contentLength
                    if (entity.length != total) {
                        dao.update(entity.copy(length = total, state = DownloadState.Downloading))
                    }
                }

                RandomAccessFile(file, "rwd").use { raf ->
                    raf.seek(downloaded)
                    raf.setLength(downloaded) // 截断到断点，清除可能的旧尾
                    val buffer = ByteArray(64 * 1024)
                    var lastFlush = 0L
                    body.byteStream().use { input ->
                        while (currentCoroutineContext().isActive) {
                            val n = input.read(buffer)
                            if (n == -1) break
                            raf.write(buffer, 0, n)
                            downloaded += n
                            throttle.await(n)
                            val now = System.currentTimeMillis()
                            if (now - lastFlush >= 1_000) {
                                lastFlush = now
                                dao.updateDownloadedLength(entity.videoKey, entity.quality, downloaded)
                            }
                        }
                    }
                }
            }

            // 正常读完流 = 完成；length 未知（chunked）时用实际字节数回填，否则 UI 进度除零
            val fresh = dao.find(entity.videoKey, entity.quality)
            if (fresh != null) {
                val finalLength = maxOf(fresh.length, downloaded)
                // 完成即回填真实落盘路径（addTask 已预写；存量 local:// 行在此自愈，
                // 避免缓存解析拿到占位符进 NoContent）。
                val realPath = file.absolutePath
                dao.update(
                    fresh.copy(
                        length = finalLength,
                        downloadedLength = finalLength,
                        state = DownloadState.Finished,
                        videoUri = realPath,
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
            // 文件以 "rwd" 打开，每次 write 已同步落盘，故这里的 downloaded 是真实字节数。
            dao.find(entity.videoKey, entity.quality)?.let {
                dao.update(it.copy(state = DownloadState.Failed, downloadedLength = downloaded))
            }
        } finally {
            jobs.remove(taskKey(entity0))
            activeCount.value = jobs.size
        }
    }

    /**
     * 与浏览同一条出口：DNS（内置 hosts/DoH）+ 代理选择器 + ECH 网关
     * （视频直链同样被 SNI 阻断；网关失败时拦截器自己回退直连）。
     * 此前这里是裸 client——开着网关/代理时"能看不能下"的桌面版。
     */
    /**
     * 惰性持有（而不是直接 `by lazy { … }`）：[ServiceCreator.registerConnectionPoolEvictor]
     * 需要在换网时**判断它建过没有** —— 没建过就不该为了复位把它建出来。
     */
    private val httpClientLazy = lazy {
        OkHttpClient.Builder()
            .connectTimeout(java.time.Duration.ofSeconds(15))
            .readTimeout(java.time.Duration.ofSeconds(30))
            .addInterceptor(RetryInterceptor())
            .dns(HanimeDns.SHARED)
            .proxySelector(HanimeProxySelector.SHARED)
            // 下载走 Download 档（预算 UNLIMITED、熔断记视频域下访客行为）——
            // 此前用默认 Api 档，与 Android downloadClient / iOS 下载链对不齐。
            .addInterceptor(DirectEchInterceptor(EgressPurpose.Download))
            .cookieJar(HCookieJar())
            .build()
    }

    private val httpClient: OkHttpClient by httpClientLazy

    init {
        // 本客户端是**独立的一组连接池**（不在 ServiceCreator 的三条链里），
        // 此前不在换网复位清单中 —— 桌面一旦接上网络变化检测，切网后首批下载就会先撞
        // 旧网络的空闲连接。谁建池谁登记，见 registerConnectionPoolEvictor。
        ServiceCreator.registerConnectionPoolEvictor {
            if (httpClientLazy.isInitialized()) httpClientLazy.value.connectionPool.evictAll()
        }
    }
}

/** 平台壳入口的公开薄封装（[downloadWorkController] 是 internal）。 */
suspend fun initializeDesktopDownloadQueue() {
    DesktopDownloadWorkController.initialize()
}

/** 跨模块薄封装（[downloadWorkController] 是 internal；供 :desktopApp 冒烟/壳层用）。 */
fun desktopDownloadWorkController(): DownloadWorkController = DesktopDownloadWorkController
