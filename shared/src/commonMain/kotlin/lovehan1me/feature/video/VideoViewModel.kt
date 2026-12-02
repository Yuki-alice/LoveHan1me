package lovehan1me.feature.video

import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.core.util.LogUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import lovehan1me.core.constant.EMPTY_STRING
import lovehan1me.site.hanime1.HanimeResolution
import lovehan1me.Res
import lovehan1me.add_success
import lovehan1me.delete_success
import lovehan1me.data.DatabaseRepo
import lovehan1me.data.LocalListRepository
import lovehan1me.data.NetworkRepo
import lovehan1me.data.SettingsRepository
import lovehan1me.core.platform.ioDispatcher
import lovehan1me.modify_success
import lovehan1me.data.database.entity.WatchHistoryEntity
import lovehan1me.data.database.entity.download.HanimeDownloadEntity
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.core.platform.VideoCacheStore
import lovehan1me.core.platform.toPlayableLocalUri
import lovehan1me.core.platform.videoCacheStore
import lovehan1me.core.domain.state.VideoLoadingState
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.data.network.CsrfTokenProvider.csrfToken
import lovehan1me.core.util.TagLocalizer
import lovehan1me.site.hanime1.ResolutionLinkMap
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import lovehan1me.ui.foundation.launchSafely
import lovehan1me.video.contract.safeCombine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import org.jetbrains.compose.resources.getString

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2022/06/17 017 19:01
 */
class VideoViewModel(
    // P6c：P6b-F 工厂（android=:app provider 注册；desktop/ios no-op）
    private val cacheStore: VideoCacheStore = videoCacheStore(),
    private val siteId: SiteId = SiteId.Hanime1,
    private val loadVideo: (String) -> Flow<VideoLoadingState<HanimeVideo>> = { NetworkRepo.getHanimeVideo(it, siteId) },
) : ViewModel() {

    fun keyFor(videoId: String) = VideoKey(siteId, videoId)

    data class IntroScrollState(
        val firstVisibleItemIndex: Int = 0,
        val firstVisibleItemScrollOffset: Int = 0,
    )

    data class VideoHostUiState(
        val selectedTabIndex: Int = 0,
        val commentBadgeCount: Int = 0,
        val isScrollDisabled: Boolean = false,
        val isInPipMode: Boolean = false,
        val playerHeightDp: Dp? = 250.dp,
    )

    private data class VideoIntroUiState(
        val playlistFirstVisibleIndex: Int? = null,
        val cachedVideo: HanimeVideo? = null,
        val introRestored: Boolean = false,
        val scrollState: IntroScrollState = IntroScrollState(),
        val selectedTabIndex: Int = 0,
    )

    private val videoIntroUiStateMap = mutableMapOf<String, VideoIntroUiState>()
    private val _videoCodeFlow = MutableStateFlow(EMPTY_STRING)
    var videoCode: String = EMPTY_STRING
        set(value) {
            field = value
            _videoCodeFlow.value = value
        }

    var fromDownload = false

    // 平板横屏模式下，左栏不显示相关视频（右栏已显示）
    var hideRelatedInIntro by mutableStateOf(false)
    // P4b（E 专项）：LiveData -> StateFlow（无 UI observe 消费点，转换安全，便于 P6 下沉 commonMain）
    private val _videoList = MutableStateFlow<List<HanimeInfo>>(emptyList())
    val videoList: StateFlow<List<HanimeInfo>> = _videoList.asStateFlow()
    private val _hanimeVideoStateFlow =
        MutableStateFlow<VideoLoadingState<HanimeVideo>>(VideoLoadingState.Loading)
    val hanimeVideoStateFlow = _hanimeVideoStateFlow.asStateFlow()

    private val _hanimeVideoFlow = MutableStateFlow<HanimeVideo?>(null)
    val hanimeVideoFlow = _hanimeVideoFlow.asStateFlow()

    /**
     * 详情页展示用视频流：未登录时把本地喜欢/清单状态合成到视频上，
     * 登录时与 [hanimeVideoFlow] 保持一致。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val displayVideoFlow: StateFlow<HanimeVideo?> = safeCombine(
        _hanimeVideoFlow,
        _videoCodeFlow,
        SettingsRepository.loginStateFlow,
    ) { video, code, isLoggedIn -> Triple(video, code, isLoggedIn) }
        .flatMapLatest { (video, code, isLoggedIn) ->
            if (video == null || isLoggedIn || code.isBlank()) {
                flowOf(video)
            } else {
                safeCombine(
                    LocalListRepository.observeIsFavorite(keyFor(code)),
                    LocalListRepository.observeIsWatchLater(keyFor(code)),
                    LocalListRepository.observeListCodes(keyFor(code)),
                    LocalListRepository.observePlaylists(siteId),
                ) { isFavorite, isWatchLater, listCodes, playlists ->
                    video.copy(
                        isFav = isFavorite,
                        myList = HanimeVideo.MyList(
                            isWatchLater = isWatchLater,
                            myListInfo = buildList {
                                add(
                                    HanimeVideo.MyList.MyListInfo(
                                        code = LocalListRepository.WATCH_LATER_CODE,
                                        // P6c：commonMain 无同步资源读；由 UI 对 WATCH_LATER_CODE 条目特判显示
                                        title = "", 
                                        isSelected = isWatchLater,
                                    )
                                )
                                playlists.forEach { playlist ->
                                    add(
                                        HanimeVideo.MyList.MyListInfo(
                                            code = playlist.listCode,
                                            title = playlist.title,
                                            isSelected = playlist.listCode in listCodes,
                                        )
                                    )
                                }
                            },
                        ),
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _videoHostUiStateFlow = MutableStateFlow(VideoHostUiState())
    val videoHostUiStateFlow = _videoHostUiStateFlow.asStateFlow()

    fun setVideoList(list: List<HanimeInfo>) {
        _videoList.value = list
    }

    fun getPlaylistFirstVisibleIndex(videoCode: String): Int? {
        return videoIntroUiStateMap[videoCode]?.playlistFirstVisibleIndex
    }

    fun setPlaylistFirstVisibleIndex(videoCode: String, index: Int) {
        updateVideoIntroUiState(videoCode) { copy(playlistFirstVisibleIndex = index) }
    }

    fun setVideoIntroCachedData(videoCode: String, video: HanimeVideo?) {
        updateVideoIntroUiState(videoCode) {
            copy(
                cachedVideo = video,
                introRestored = video != null,
            )
        }
    }

    fun clearVideoIntroRestoredFlag(videoCode: String) {
        updateVideoIntroUiState(videoCode) { copy(introRestored = false) }
    }

    fun getIntroScrollState(videoCode: String): IntroScrollState {
        return videoIntroUiStateMap[videoCode]?.scrollState ?: IntroScrollState()
    }

    fun getSelectedTabIndex(videoCode: String): Int {
        return _videoHostUiStateFlow.value.selectedTabIndex
    }

    fun setSelectedTabIndex(videoCode: String, selectedTabIndex: Int) {
        _videoHostUiStateFlow.update { it.copy(selectedTabIndex = selectedTabIndex) }
        updateVideoIntroUiState(videoCode) { copy(selectedTabIndex = selectedTabIndex) }
    }

    fun setCommentBadgeCount(commentBadgeCount: Int) {
        _videoHostUiStateFlow.update { it.copy(commentBadgeCount = commentBadgeCount) }
    }

    fun setScrollDisabled(isScrollDisabled: Boolean) {
        _videoHostUiStateFlow.update { it.copy(isScrollDisabled = isScrollDisabled) }
    }

    fun setPipMode(isInPipMode: Boolean) {
        _videoHostUiStateFlow.update { it.copy(isInPipMode = isInPipMode) }
    }

    fun setPlayerHeightDp(playerHeightDp: Dp?) {
        _videoHostUiStateFlow.update { it.copy(playerHeightDp = playerHeightDp) }
    }

    fun setIntroScrollState(
        videoCode: String,
        firstVisibleItemIndex: Int,
        firstVisibleItemScrollOffset: Int,
    ) {
        updateVideoIntroUiState(videoCode) {
            copy(
                scrollState = IntroScrollState(
                    firstVisibleItemIndex = firstVisibleItemIndex,
                    firstVisibleItemScrollOffset = firstVisibleItemScrollOffset,
                )
            )
        }
    }

    private inline fun updateVideoIntroUiState(
        videoCode: String,
        transform: VideoIntroUiState.() -> VideoIntroUiState,
    ) {
        val current = videoIntroUiStateMap[videoCode] ?: VideoIntroUiState()
        videoIntroUiStateMap[videoCode] = current.transform()
    }

    fun resolveTagSearchKey(tag: String): String = TagLocalizer.resolveSearchKey(tag)

    private fun HanimeVideo.withLocalizedLabels(): HanimeVideo {
        val localArtist = artist
        return copy(
            tags = TagLocalizer.localizeTags(tags),
            artist = localArtist?.copy(genre = TagLocalizer.localizeTag(localArtist.genre)),
        )
    }

    fun buildLocalPlayInfo(localPath: String? = null): HanimeVideo {
        val playable = localPath?.toPlayableLocalUri().orEmpty()
        val resolution = HanimeResolution()
        resolution.parseResolution(
            HanimeResolution.RES_1080P,
            resLink = playable,
            type = "video/mp4"
        )
        return HanimeVideo(
            title = "",
            coverUrl = "",
            // P4b（E 专项）：androidx toUri 不可下沉 commonMain，改等价纯 Kotlin（剥 query 后取末段）
            chineseTitle = localPath?.substringBefore('?')?.substringAfterLast('/'),
            introduction = "",
            uploadTime = null,
            views = "0",
            videoUrls = resolution.toResolutionLinkMap(),
            tags = emptyList(),
        )
    }
    fun getHanimeVideo(videoCode: String,localUri: String? = null) {
        if (videoCode == "-1"){
            val localPlayInfo = buildLocalPlayInfo(localUri)
            _hanimeVideoStateFlow.value = VideoLoadingState.Success(localPlayInfo)
            _hanimeVideoFlow.value = localPlayInfo
            return
        }
        if (videoIntroUiStateMap[videoCode]?.introRestored == true) return
        // A-1：watch 请求 + 解析的起止（此前盲区：PlayerTrace 从简介到货才起算）。
        // fetch-start 卡在 LaunchedEffect 调度后，新增一个同步点标记动画帧就绪
        PlayerTrace.mark("vm-getHanimeVideo-called")
        PlayerTrace.mark("fetch-start")
        launchSafely("VideoViewModel.getHanimeVideo") {
            PlayerTrace.mark("fetch-coroutine-start")
            // 本地播放（带 localUri 的下载项）：缓存直链 + 网络简介合并，见
            // [collectLocalWithNetworkMeta]（简介只读不断播，离线回落缓存）。
            if (fromDownload && localUri != null) {
                collectLocalWithNetworkMeta(videoCode, localUri)
                return@launchSafely
            }
            val flow = if (fromDownload) {
                cacheStore.load(keyFor(videoCode)).map { hv ->
                    if (hv == null) {
                        VideoLoadingState.NoContent
                    } else {
                        VideoLoadingState.Success(hv)
                    }
                }
            } else {
                loadVideo(videoCode)
            }
            flow.collect { state ->
                val emitState = when {
                    localUri != null && state is VideoLoadingState.Success -> {
                        val resolution = HanimeResolution()
                        resolution.parseResolution(
                            HanimeResolution.RES_1080P,
                            resLink = localUri.toPlayableLocalUri(),
                            type = "video/mp4"
                        )
                        VideoLoadingState.Success(
                            state.info.copy(videoUrls = resolution.toResolutionLinkMap())
                                .withLocalizedLabels()
                        )
                    }

                    state is VideoLoadingState.Success -> {
                        VideoLoadingState.Success(state.info.withLocalizedLabels())
                    }

                    else -> state
                }
                _hanimeVideoStateFlow.value = emitState
                if (emitState is VideoLoadingState.Success) {
                    PlayerTrace.mark("fetch-end")
                    _hanimeVideoFlow.update { emitState.info }
                    csrfToken = emitState.info.csrfToken
                    // 成功即记内存简介缓存：下次点进来先秒画旧简介再刷新。
                    // 本地播放（-1/带 localUri）不记——videoCode "-1" 会串台。
                    if (localUri == null && videoCode != "-1") {
                        setVideoIntroCachedData(videoCode, emitState.info)
                    }
                }
            }
        }
    }

    /**
     * 本地播放的简介合并：先以缓存最小信息秒播（离线可用），网络简介到货后把
     * 中文标题/简介/tags/作者/上传时间/播放量等元数据补全，直链始终锁定本地文件。
     *
     * 系列影片（`playlist`）与相关影片（`relatedHanimes`）按下载页约定剥掉——
     * 简介 UI 对 `fromDownload` 本就隐藏这两区（见 `VideoIntroductionScreen`），
     * 且本地文件没有"下一集"可连（`VideoRouteHostScreen` 的连播入口依赖 playlist）。
     *
     * 缺文件（缓存无行）直接 `NoContent`，不碰网络（与此前行为一致）。
     * 本地会话不写简介内存缓存：写进去会被在线页 `restoreFromCacheIfExists`
     * 秒展、把本地直链闪一下带回去。
     */
    private suspend fun collectLocalWithNetworkMeta(videoCode: String, localUri: String) {
        val playable = localUri.toPlayableLocalUri()
        if (cacheStore.load(keyFor(videoCode)).firstOrNull() == null) {
            _hanimeVideoStateFlow.value = VideoLoadingState.NoContent
            return
        }
        combine(
            cacheStore.load(keyFor(videoCode)),
            loadVideo(videoCode),
        ) { cached, netState ->
            mergeLocalPlaybackState(cached, netState, playable)
        }.distinctUntilChanged().collect { emitState ->
            _hanimeVideoStateFlow.value = emitState
            if (emitState is VideoLoadingState.Success) {
                PlayerTrace.mark("fetch-end")
                _hanimeVideoFlow.update { emitState.info }
                csrfToken = emitState.info.csrfToken
            }
        }
    }

    /**
     * 本地合并的纯规则（供单测）：网络元数据 + 本地直链，系列/相关剥掉。
     *
     * @param cached 缓存快照（null=行缺失；调用方已保证首帧非空，这里只防抖动）
     * @param netState 网络简介状态
     * @param playable 归一化后的本地可播 URI（缓存无直链时的兜底）
     */
    internal fun mergeLocalPlaybackState(
        cached: HanimeVideo?,
        netState: VideoLoadingState<HanimeVideo>,
        playable: String,
    ): VideoLoadingState<HanimeVideo> {
        // 直链唯一真相：缓存行的真实清晰度 + 本地文件；缓存抖动时才用单档兜底。
        val localUrls = cached?.videoUrls?.takeIf { it.isNotEmpty() }
            ?: singleLocalUrlMap(playable)
        return when {
            netState is VideoLoadingState.Success -> VideoLoadingState.Success(
                netState.info.copy(
                    videoUrls = localUrls,
                    // 本地封面优先（离线可显）；没随下封面时用网络的。
                    coverUrl = cached?.coverUrl?.takeIf { it.isNotBlank() }
                        ?: netState.info.coverUrl,
                    playlist = null,
                    relatedHanimes = emptyList(),
                ).withLocalizedLabels()
            )

            cached != null -> VideoLoadingState.Success(
                cached.copy(videoUrls = localUrls).withLocalizedLabels()
            )

            netState is VideoLoadingState.Loading -> VideoLoadingState.Loading
            else -> netState
        }
    }

    /** 缓存抖动/缺质量标签时的单档本地直链兜底（与既有覆盖逻辑同形）。 */
    private fun singleLocalUrlMap(playable: String): ResolutionLinkMap {
        val resolution = HanimeResolution()
        resolution.parseResolution(
            HanimeResolution.RES_1080P,
            resLink = playable,
            type = "video/mp4"
        )
        return resolution.toResolutionLinkMap()
    }

    fun restoreFromCacheIfExists(code: String): Boolean {
        val cached = videoIntroUiStateMap[code]?.cachedVideo?.withLocalizedLabels() ?: return false
        updateVideoIntroUiState(code) { copy(introRestored = true) }
        _hanimeVideoFlow.value = cached
        _hanimeVideoStateFlow.value = VideoLoadingState.Success(cached)
        return true
    }



    private val _addToFavVideoFlow = MutableSharedFlow<WebsiteState<Boolean>>()
    val addToFavVideoFlow = _addToFavVideoFlow.asSharedFlow()

    private val _loadDownloadedFlow = MutableSharedFlow<HanimeDownloadEntity?>()
    val loadDownloadedFlow = _loadDownloadedFlow.asSharedFlow()

    fun addToFavVideo(
        videoCode: String,
        currentUserId: String?,
    ) = modifyFavVideoInternal(videoCode, likeStatus = false, currentUserId)

    fun removeFromFavVideo(
        videoCode: String,
        currentUserId: String?,
    ) = modifyFavVideoInternal(videoCode, likeStatus = true, currentUserId)

    private fun modifyFavVideoInternal(
        videoCode: String,
        likeStatus: Boolean,
        currentUserId: String?,
    ) {
        launchSafely("VideoViewModel.modifyFavVideoInternal") {
            NetworkRepo.addToMyFavVideo(
                videoCode, likeStatus, currentUserId, csrfToken
            ).collect { state ->
                _addToFavVideoFlow.emit(state)
                if (likeStatus) {
                    _hanimeVideoFlow.update { it?.rateVideo(isPositive = true) }
                } else {
                    _hanimeVideoFlow.update { it?.rateVideo(isPositive = true) }
                }
            }
        }
    }

    fun rateVideo(video: HanimeVideo, isPositive: Boolean) {
        launchSafely("VideoViewModel.rateVideo") {
            NetworkRepo.rateVideo(
                videoCode = videoCode,
                isPositive = isPositive,
                likeStatus = video.isFav,
                unlikeStatus = video.isUnlike,
                likesCount = video.favTimes ?: 0,
                unlikesCount = video.unlikesCount ?: 0,
                currentUserId = video.currentUserId,
                token = csrfToken,
            ).collect { state ->
                _addToFavVideoFlow.emit(state)
                if (state is WebsiteState.Success) {
                    _hanimeVideoFlow.update { it?.rateVideo(isPositive) }
                }
            }
        }
    }

    private val _modifyMyListFlow = MutableSharedFlow<WebsiteState<Int>>()
    val modifyMyListFlow = _modifyMyListFlow.asSharedFlow()

    fun modifyMyList(
        listCode: String,
        videoCode: String,
        isChecked: Boolean,
        position: Int,
    ) {
        launchSafely("VideoViewModel.modifyMyList") {
            NetworkRepo.addToMyList(listCode, videoCode, isChecked, position, csrfToken).collect {
                _modifyMyListFlow.emit(it)
                _hanimeVideoFlow.update { prev ->
                    val myList = prev?.myList?.myListInfo.orEmpty().toMutableList()
                    myList[position] = myList[position].copy(isSelected = isChecked)
                    prev?.copy(myList = prev.myList?.copy(myListInfo = myList))
                }
            }
        }
    }

    private val _localFavoriteActionFlow = MutableSharedFlow<WebsiteState<Boolean>>()
    val localFavoriteActionFlow = _localFavoriteActionFlow.asSharedFlow()

    private val _localMyListActionFlow = MutableSharedFlow<WebsiteState<Boolean>>()
    val localMyListActionFlow = _localMyListActionFlow.asSharedFlow()

    fun toggleLocalFavorite() {
        val video = _hanimeVideoFlow.value ?: return
        launchSafely("VideoViewModel.toggleLocalFavorite", ioDispatcher) {
            runCatching {
                val isFavorite = LocalListRepository.isFavorite(keyFor(videoCode))
                if (isFavorite) {
                    LocalListRepository.removeItem(LocalListRepository.FAVORITE_CODE, keyFor(videoCode))
                } else {
                    LocalListRepository.setFavorite(keyFor(videoCode), video, add = true)
                }
                !isFavorite
            }.onSuccess { isFavorite ->
                _localFavoriteActionFlow.emit(WebsiteState.Success(isFavorite))
            }.onFailure {
                _localFavoriteActionFlow.emit(WebsiteState.Error(it))
            }
        }
    }

    fun updateLocalMyListSelection(
        myList: HanimeVideo.MyList,
        selectedStates: List<Boolean>,
    ) {
        val video = _hanimeVideoFlow.value ?: return
        val changes = myList.myListInfo.mapIndexedNotNull { index, info ->
            val newChecked = selectedStates.getOrNull(index) ?: return@mapIndexedNotNull null
            if (info.isSelected == newChecked) null else info to newChecked
        }
        if (changes.isEmpty()) return
        launchSafely("VideoViewModel.updateLocalMyListSelection", ioDispatcher) {
            runCatching {
                changes.forEach { (info, newChecked) ->
                    if (info.code == LocalListRepository.WATCH_LATER_CODE) {
                        LocalListRepository.setWatchLater(keyFor(videoCode), video, newChecked)
                    } else {
                        LocalListRepository.setPlaylistContains(
                            info.code,
                            keyFor(videoCode),
                            video,
                            newChecked,
                        )
                    }
                }
            }.onSuccess {
                _localMyListActionFlow.emit(WebsiteState.Success(true))
            }.onFailure {
                _localMyListActionFlow.emit(WebsiteState.Error(it))
            }
        }
    }

    fun insertWatchHistory(history: WatchHistoryEntity) {
        launchSafely("VideoViewModel.insertWatchHistory", ioDispatcher) {
            DatabaseRepo.WatchHistory.insert(history.copy(siteId = siteId.value))
            LogUtil.d("insert_watch_hty", "$history DONE!")
        }
    }

    fun insertWatchHistoryWithCover(history: WatchHistoryEntity) {
        launchSafely("VideoViewModel.insertWatchHistoryWithCover", ioDispatcher) {
            DatabaseRepo.WatchHistory.insert(history.copy(siteId = siteId.value))
        }
    }

    fun findDownloadedHanime(videoCode: String) {
        launchSafely("VideoViewModel.findDownloadedHanime", ioDispatcher) {
            val info = DatabaseRepo.HanimeDownload.find(keyFor(videoCode))
            _loadDownloadedFlow.emit(info)
        }
    }

    // true代表已关注成功，false代表取消关注成功
    private val _subscribeArtistFlow = MutableSharedFlow<WebsiteState<Boolean>>()
    val subscribeArtistFlow = _subscribeArtistFlow.asSharedFlow()

    fun subscribeArtist(
        userId: String,
        artistId: String,
    ) {
        launchSafely("VideoViewModel.subscribeArtist") {
            NetworkRepo.subscribeArtist(csrfToken, userId, artistId, true).collect { state ->
                _subscribeArtistFlow.emit(state)
                if (state is WebsiteState.Success) {
                    _hanimeVideoFlow.update {
                        it?.copy(artist = it.artist?.let { artist -> artist.copy(post = artist.post?.copy(isSubscribed = true)) })
                    }
                }
            }
        }
    }

    fun unsubscribeArtist(
        userId: String,
        artistId: String,
    ) {
        launchSafely("VideoViewModel.unsubscribeArtist") {
            NetworkRepo.subscribeArtist(csrfToken, userId, artistId, false).collect { state ->
                _subscribeArtistFlow.emit(state)
                if (state is WebsiteState.Success) {
                    _hanimeVideoFlow.update {
                        it?.copy(artist = it.artist?.let { artist -> artist.copy(post = artist.post?.copy(isSubscribed = false)) })
                    }
                }
            }
        }
    }

}
