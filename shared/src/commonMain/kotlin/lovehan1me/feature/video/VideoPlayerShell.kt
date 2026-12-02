package lovehan1me.feature.video

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lovehan1me.data.SettingsRepository
import lovehan1me.feature.player.PlaybackController
import lovehan1me.feature.player.PlaybackUiState
import lovehan1me.ui.theme.HanimeTheme
import lovehan1me.ui.theme.ThemeBoard
import lovehan1me.ui.theme.amoled
import lovehan1me.ui.theme.boardColorScheme
import lovehan1me.video.contract.PlaybackPhase
import lovehan1me.video.contract.VideoAspectMode
import lovehan1me.video.player.ui.*
import lovehan1me.video.player.ui.progress.rememberMediaProgressFramePreviewState
import lovehan1me.video.player.ui.support.LocalActiveInputSource
import lovehan1me.video.ui.*
import lovehan1me.video.ui.IconButton as PlayerIconButton
import lovehan1me.video.ui.Res as PlayerRes
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.features.AspectRatioMode
import org.openani.mediamp.features.AudioLevelController
import org.openani.mediamp.features.PlaybackSpeed
import org.openani.mediamp.features.VideoAspectRatio
import org.openani.mediamp.togglePlayWhenReady

@Composable
fun VideoPlayerShell(
    player: MediampPlayer,
    controller: PlaybackController,
    playbackState: PlaybackUiState,
    videoSurface: @Composable BoxScope.() -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    isFullscreen: Boolean = false,
    showControls: Boolean = true,
    fullscreenEnabled: Boolean = true,
    gesturesEnabled: Boolean = true,
    contentWindowInsets: WindowInsets = WindowInsets.safeContent,
    title: String = "",
    cover: (@Composable BoxScope.() -> Unit)? = null,
    showLoading: Boolean = false,
    showResumeButton: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {},
    onReplay: () -> Unit = {},
    onRetry: () -> Unit = {},
    onResumeClick: () -> Unit = {},
    onBackClick: () -> Unit = {},
    onHomeClick: () -> Unit = {},
    isFavVideo: Boolean = false,
    onToggleFavoriteVideo: () -> Unit = {},
    showSidebarToggle: Boolean = false,
    sidebarVisible: Boolean = true,
    onToggleSidebar: (Boolean) -> Unit = {},
    hasNextEpisode: Boolean = false,
    onClickNextEpisode: () -> Unit = {},
    onQualitySelected: (Int) -> Unit = {},
    enhancementLabel: String = "",
    enhancementOptions: List<String> = emptyList(),
    selectedEnhancementIndex: Int = 0,
    onEnhancementSelected: (Int) -> Unit = {},
    frameCaptureEnabled: Boolean = false,
    onOpenGifCapture: () -> Unit = {},
    onCaptureScreenshot: () -> Unit = {},
    danmakuEnabled: Boolean = false,
    onToggleDanmaku: () -> Unit = {},
    danmakuLayer: (@Composable BoxScope.() -> Unit)? = null,
    danmakuEditor: @Composable RowScope.() -> Unit = {},
    dialogHost: (@Composable () -> Unit)? = null,
    currentVolume: Float = 1f,
    onVolumeChange: (Float) -> Unit = {},
    brightnessGestureEnabled: Boolean = false,
    currentBrightness: Float = 0.5f,
    onBrightnessChange: (Float) -> Unit = {},
    fastForwardSpeed: Float = 3f,
) {
    val chrome = remember(player) { PlayerControllerState(ControllerVisibility.Visible) }
    val scrub = remember(player) { PlaybackScrub() }
    val framePreview = if (showControls) rememberMediaProgressFramePreviewState(player) else null
    var locked by remember(player) { mutableStateOf(false) }
    var diagnostics by remember(player) { mutableStateOf(false) }
    val theme by SettingsRepository.themeConfigFlow.collectAsStateWithLifecycle()
    val colors = boardColorScheme(ThemeBoard.fromId(theme.themeId), true, theme.contrastLevel.spec)
        .let { if (theme.amoled) it.amoled() else it }
    val view = chrome.visibility
    val controlsAllowed = showControls && !locked
    val fullControls = controlsAllowed && view == ControllerVisibility.Visible
    val inlineOnly = controlsAllowed && view == ControllerVisibility.InlineSliderOnly

    HanimeTheme(colorScheme = colors) {
        Box(modifier.background(Color.Black).clipToBounds()) {
            Box(Modifier.matchParentSize()) {
                if (!playbackState.hasRenderedFirstFrame) cover?.invoke(this)
                videoSurface()
            }

            if (danmakuLayer != null) {
                val opacity by animateFloatAsState(if (danmakuEnabled) 1f else 0f, label = "danmaku")
                if (opacity > 0f) {
                    Box(
                        Modifier.matchParentSize()
                            .padding(vertical = 8.dp)
                            .windowInsetsPadding(contentWindowInsets.only(WindowInsetsSides.Vertical))
                            .graphicsLayer { alpha = opacity },
                        content = danmakuLayer,
                    )
                }
            }

            if (controlsAllowed && gesturesEnabled) {
                PlaybackInput(
                    player = player,
                    controller = chrome,
                    scrub = scrub,
                    preview = framePreview,
                    isFullscreen = isFullscreen,
                    onFullscreenChange = onFullscreenChange.takeIf { fullscreenEnabled },
                    brightness = currentBrightness,
                    onBrightnessChange = onBrightnessChange.takeIf { brightnessGestureEnabled },
                    volume = currentVolume,
                    onVolumeChange = onVolumeChange,
                    durationFallback = playbackState.durationMs,
                    onCommitSpeed = controller::setPlaybackSpeed,
                    fastForwardSpeed = fastForwardSpeed,
                    onToggleDanmaku = onToggleDanmaku,
                    onToggleStats = { diagnostics = !diagnostics },
                    modifier = Modifier.matchParentSize(),
                )
            }

            if (showControls && diagnostics) {
                PlaybackDiagnosticsPanel(
                    player,
                    Modifier.align(Alignment.TopStart).windowInsetsPadding(contentWindowInsets).padding(10.dp, 62.dp),
                )
            }

            AnimatedVisibility(
                visible = fullControls,
                modifier = Modifier.align(Alignment.TopCenter)
                    .fillMaxWidth().windowInsetsPadding(contentWindowInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                PlaybackTopStrip(
                    title = title.takeIf { expanded }.orEmpty(),
                    expanded = expanded,
                    onBack = onBackClick,
                    onHome = onHomeClick,
                    favorited = isFavVideo,
                    onFavorite = onToggleFavoriteVideo,
                    onSidebar = if (showSidebarToggle) ({ onToggleSidebar(!sidebarVisible) }) else null,
                    sidebarVisible = sidebarVisible,
                    diagnostics = diagnostics,
                    onDiagnostics = { diagnostics = !diagnostics },
                    screenshots = onCaptureScreenshot.takeIf { frameCaptureEnabled },
                    gif = onOpenGifCapture.takeIf { frameCaptureEnabled },
                    chrome = chrome,
                )
            }

            AnimatedVisibility(
                visible = (fullControls || inlineOnly),
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth().windowInsetsPadding(contentWindowInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val hoverInteraction = remember { MutableInteractionSource() }
                val hovering by hoverInteraction.collectIsHoveredAsState()
                KeepPlaybackControls(chrome, hovering)
                Surface(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth()
                        .hoverable(hoverInteraction),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface.copy(alpha = 0.88f),
                    contentColor = colors.onSurface,
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) {
                        PlaybackTimeline(
                            player, playbackState.durationMs, chrome, scrub, framePreview,
                            onSeek = player::seekTo,
                            interactive = true,
                            showHoverImage = expanded,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (inlineOnly && scrub.cancelling) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                SeekCancellationMessage()
                            }
                        }
                        if (!inlineOnly) {
                            PlaybackCommandStrip(
                                player = player,
                                controller = controller,
                                chrome = chrome,
                                scrub = scrub,
                                playbackState = playbackState,
                                expanded = expanded,
                                nextEpisode = onClickNextEpisode.takeIf { hasNextEpisode && expanded },
                                fullscreen = isFullscreen,
                                toggleFullscreen = { onFullscreenChange(!isFullscreen) },
                                fullscreenEnabled = fullscreenEnabled,
                                enhancementLabel = enhancementLabel,
                                enhancementOptions = enhancementOptions,
                                selectedEnhancement = selectedEnhancementIndex,
                                onEnhancement = onEnhancementSelected,
                                onQuality = onQualitySelected,
                                danmakuEnabled = danmakuEnabled,
                                onDanmaku = onToggleDanmaku,
                                danmakuEditor = danmakuEditor,
                                onVolume = onVolumeChange,
                            )
                        }
                    }
                }
            }

            if (controlsAllowed && view == ControllerVisibility.DetachedSliderOnly) {
                PlaybackTimeline(
                    player, playbackState.durationMs, chrome, scrub, framePreview,
                    onSeek = {}, interactive = false, showHoverImage = false,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .windowInsetsPadding(contentWindowInsets.only(WindowInsetsSides.Bottom)),
                )
            }

            if (showControls && expanded && (fullControls || locked)) {
                val label = if (locked) PlayerRes.string.player_unlock_gestures else PlayerRes.string.player_lock_gestures
                Surface(
                    modifier = Modifier.align(Alignment.CenterEnd)
                        .windowInsetsPadding(contentWindowInsets.only(WindowInsetsSides.End)).padding(end = 8.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surface.copy(alpha = 0.86f),
                    contentColor = colors.onSurface,
                ) {
                    PlaybackIcon(if (locked) PlayerRes.drawable.ic_lock else PlayerRes.drawable.ic_unlock, label) {
                        locked = !locked
                        if (!locked) chrome.toggleFullVisible(true)
                    }
                }
            }

            if (showControls && !locked) {
                Column(
                    Modifier.align(Alignment.Center).windowInsetsPadding(contentWindowInsets).padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    when {
                        playbackState.phase == PlaybackPhase.Error ->
                            PlaybackNotice(PlayerRes.string.video_loading_failed, playbackState.errorMessage, PlayerRes.string.retry, onRetry)
                        playbackState.phase == PlaybackPhase.Ended ->
                            PlaybackNotice(PlayerRes.string.playback_finished, null, PlayerRes.string.replay, onReplay)
                        showResumeButton -> PlaybackNotice(null, null, PlayerRes.string.player_play_from_beginning, onResumeClick)
                        showLoading -> VideoLoadingIndicator(true) { Text(stringResource(PlayerRes.string.player_buffering)) }
                    }
                    if (!expanded && inlineOnly && !scrub.cancelling) {
                        scrub.position?.let { PlaybackPreviewCard(it, framePreview) }
                    }
                }
            }
            dialogHost?.invoke()
        }
    }
}

@Composable
private fun PlaybackIcon(image: DrawableResource, label: StringResource, action: () -> Unit) {
    val title = stringResource(label)
    PlayerTooltipBox(text = title) {
        PlayerIconButton(onClick = action) { Icon(painterResource(image), contentDescription = title) }
    }
}

@Composable
private fun KeepPlaybackControls(chrome: PlayerControllerState, retained: Boolean) {
    val owner = remember { Any() }
    DisposableEffect(chrome, retained) {
        chrome.setRequestAlwaysOn(owner, retained)
        onDispose { chrome.setRequestAlwaysOn(owner, false) }
    }
}

@Composable
private fun PlaybackNotice(
    title: StringResource?,
    detail: String?,
    button: StringResource,
    action: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            title?.let { Text(stringResource(it), style = MaterialTheme.typography.titleSmall) }
            detail?.takeIf(String::isNotBlank)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            lovehan1me.video.ui.FilledTonalButton(onClick = action) { Text(stringResource(button)) }
        }
    }
}

@Composable
private fun PlaybackTopStrip(
    title: String,
    expanded: Boolean,
    onBack: () -> Unit,
    onHome: () -> Unit,
    favorited: Boolean,
    onFavorite: () -> Unit,
    onSidebar: (() -> Unit)?,
    sidebarVisible: Boolean,
    diagnostics: Boolean,
    onDiagnostics: () -> Unit,
    screenshots: (() -> Unit)?,
    gif: (() -> Unit)?,
    chrome: PlayerControllerState,
) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PlaybackIcon(PlayerRes.drawable.ic_arrow_back, PlayerRes.string.player_back, onBack)
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall)
            if (expanded && !desktopPlaybackInput) PlaybackClock(Modifier.padding(horizontal = 6.dp))
            PlaybackIcon(if (favorited) PlayerRes.drawable.ic_heart else PlayerRes.drawable.ic_heart_outline,
                if (favorited) PlayerRes.string.player_favorited else PlayerRes.string.player_favorite, onFavorite)
            onSidebar?.let {
                PlaybackIcon(if (sidebarVisible) PlayerRes.drawable.ic_panel_close else PlayerRes.drawable.ic_panel_open,
                    if (sidebarVisible) PlayerRes.string.player_collapse_sidebar else PlayerRes.string.player_expand_sidebar, it)
            }
            if (expanded || screenshots != null || gif != null) {
                var menuOpen by remember { mutableStateOf(false) }
                KeepPlaybackControls(chrome, menuOpen)
                Box {
                    PlaybackIcon(PlayerRes.drawable.ic_more_vert, PlayerRes.string.player_more_options) { menuOpen = true }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (screenshots != null) {
                            DropdownMenuItem(text = { Text(stringResource(PlayerRes.string.screenshot)) }, onClick = {
                                menuOpen = false
                                screenshots()
                            })
                        }
                        if (gif != null) {
                            DropdownMenuItem(text = { Text(stringResource(PlayerRes.string.gif_capture)) }, onClick = {
                                menuOpen = false
                                gif()
                            })
                        }
                        if (expanded) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (diagnostics) PlayerRes.string.player_stats_title_hide else PlayerRes.string.player_stats_title_show)) },
                                onClick = {
                                    menuOpen = false
                                    onDiagnostics()
                                },
                            )
                        }
                    }
                }
            }
            val home = stringResource(PlayerRes.string.player_home)
            PlayerTooltipBox(text = home) {
                PlayerIconButton(onClick = onHome) { Icon(Icons.Rounded.Home, contentDescription = home) }
            }
        }
    }
}

@Composable
private fun PlaybackCommandStrip(
    player: MediampPlayer,
    controller: PlaybackController,
    chrome: PlayerControllerState,
    scrub: PlaybackScrub,
    playbackState: PlaybackUiState,
    expanded: Boolean,
    nextEpisode: (() -> Unit)?,
    fullscreen: Boolean,
    toggleFullscreen: () -> Unit,
    fullscreenEnabled: Boolean,
    enhancementLabel: String,
    enhancementOptions: List<String>,
    selectedEnhancement: Int,
    onEnhancement: (Int) -> Unit,
    onQuality: (Int) -> Unit,
    danmakuEnabled: Boolean,
    onDanmaku: () -> Unit,
    danmakuEditor: @Composable RowScope.() -> Unit,
    onVolume: (Float) -> Unit,
) {
    val playing by player.state.collectAsStateWithLifecycle()
    val pointer = LocalActiveInputSource.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = expanded && maxWidth >= 580.dp
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                PlaybackIcon(if (playing.playWhenReady) PlayerRes.drawable.ic_pause else PlayerRes.drawable.ic_play_arrow,
                    if (playing.playWhenReady) PlayerRes.string.player_pause else PlayerRes.string.player_play, player::togglePlayWhenReady)
                nextEpisode?.let { PlaybackIcon(PlayerRes.drawable.ic_skip, PlayerRes.string.player_next_episode, it) }
                if (expanded && (desktopPlaybackInput || pointer.hasSeenMouse || pointer.current == PointerType.Mouse)) {
                    player.features[AudioLevelController]?.let { PlaybackVolume(it, chrome, onVolume) }
                }
                val danmakuLabel = stringResource(if (danmakuEnabled) PlayerRes.string.player_disable_danmaku else PlayerRes.string.player_enable_danmaku)
                PlayerTooltipBox(text = danmakuLabel) {
                    PlayerIconButton(onClick = onDanmaku) {
                        Text("弹", color = if (danmakuEnabled) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                            modifier = Modifier.semanticsForAction(danmakuLabel))
                    }
                }
                PlaybackTimeLabel(player, playbackState.durationMs, scrub)
                Spacer(Modifier.weight(1f))
                danmakuEditor()
                if (wide) {
                    PlaybackOptions(player, controller, chrome, playbackState, enhancementLabel,
                        enhancementOptions, selectedEnhancement, onEnhancement, onQuality)
                }
                if (fullscreenEnabled) {
                    PlaybackIcon(if (fullscreen) PlayerRes.drawable.ic_fullscreen_exit else PlayerRes.drawable.ic_fullscreen,
                        if (fullscreen) PlayerRes.string.player_exit_fullscreen else PlayerRes.string.player_enter_fullscreen, toggleFullscreen)
                }
            }
            if (expanded && !wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    PlaybackOptions(player, controller, chrome, playbackState, enhancementLabel,
                        enhancementOptions, selectedEnhancement, onEnhancement, onQuality)
                }
            }
        }
    }
}

@Composable
private fun PlaybackOptions(
    player: MediampPlayer,
    controller: PlaybackController,
    chrome: PlayerControllerState,
    playbackState: PlaybackUiState,
    enhancementLabel: String,
    enhancementOptions: List<String>,
    selectedEnhancement: Int,
    onEnhancement: (Int) -> Unit,
    onQuality: (Int) -> Unit,
) {
    val aspect = player.features[VideoAspectRatio]
    if (aspect != null && controller.supportsVideoAspect) {
        val mode by aspect.mode.collectAsStateWithLifecycle()
        val choices = controller.supportedAspectModes
        val selected = choices.indexOf(when (mode) {
            AspectRatioMode.STRETCH -> VideoAspectMode.Stretch
            AspectRatioMode.CROP -> VideoAspectMode.Crop
            else -> VideoAspectMode.Fit
        })
        val labels = choices.map {
            stringResource(when (it) {
                VideoAspectMode.Fit -> PlayerRes.string.player_aspect_fit
                VideoAspectMode.Stretch -> PlayerRes.string.player_aspect_stretch
                VideoAspectMode.Crop -> PlayerRes.string.player_aspect_crop
            })
        }
        PlaybackOptionMenu(labels.getOrNull(selected) ?: stringResource(PlayerRes.string.player_video_aspect), labels, selected, chrome) {
            choices.getOrNull(it)?.let(controller::setVideoAspect)
        }
    }
    player.features[PlaybackSpeed]?.let { PlaybackRate(it, chrome, controller::setPlaybackSpeed) }
    if (enhancementOptions.size > 1) {
        PlaybackOptionMenu(enhancementOptions.getOrElse(selectedEnhancement) { enhancementLabel },
            enhancementOptions, selectedEnhancement, chrome, onEnhancement)
    }
    if (playbackState.qualities.isNotEmpty()) {
        val selected = playbackState.selectedQualityIndex
        val labels = playbackState.qualities.map { it.label }
        PlaybackOptionMenu(labels.getOrNull(selected) ?: stringResource(PlayerRes.string.player_quality), labels, selected, chrome, onQuality)
    }
}

@Composable
private fun PlaybackOptionMenu(
    label: String,
    choices: List<String>,
    selected: Int,
    chrome: PlayerControllerState,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    KeepPlaybackControls(chrome, open)
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEachIndexed { index, text ->
                DropdownMenuItem(
                    text = { Text(text) },
                    leadingIcon = if (index == selected) ({ Icon(Icons.Rounded.Check, contentDescription = null) }) else null,
                    onClick = {
                        open = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}

@Composable
private fun PlaybackRate(speedFeature: PlaybackSpeed, chrome: PlayerControllerState, commit: (Float) -> Unit) {
    val rate by speedFeature.valueFlow.collectAsStateWithLifecycle(speedFeature.value)
    var open by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<Float?>(null) }
    var originalRate by remember { mutableStateOf<Float?>(null) }
    DisposableEffect(speedFeature) {
        onDispose { originalRate?.let(speedFeature::set) }
    }
    KeepPlaybackControls(chrome, open)
    Box {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(stringResource(PlayerRes.string.player_speed_format, rate.toString().removeSuffix(".0")))
        }
        DropdownMenu(expanded = open, onDismissRequest = {
            originalRate?.let(speedFeature::set)
            originalRate = null
            draft = null
            open = false
        }) {
            Column(Modifier.width(216.dp).padding(horizontal = 14.dp, vertical = 4.dp)) {
                Text(stringResource(PlayerRes.string.speed))
                Slider(
                    value = (draft ?: rate).coerceIn(0.5f, 2.5f),
                    valueRange = 0.5f..2.5f,
                    steps = 7,
                    onValueChange = {
                        if (originalRate == null) originalRate = speedFeature.value
                        draft = it
                        speedFeature.set(it)
                    },
                    onValueChangeFinished = {
                        draft?.let(commit)
                        originalRate = null
                        draft = null
                    },
                )
            }
            DropdownMenuItem(text = { Text("1×") }, onClick = {
                commit(1f)
                originalRate = null
                draft = null
                open = false
            })
        }
    }
}

@Composable
private fun PlaybackVolume(audio: AudioLevelController, chrome: PlayerControllerState, onVolume: (Float) -> Unit) {
    val volume by audio.volume.collectAsStateWithLifecycle()
    val muted by audio.isMute.collectAsStateWithLifecycle()
    val enter = remember { MutableInteractionSource() }
    val popupEnter = remember { MutableInteractionSource() }
    val buttonHover by enter.collectIsHoveredAsState()
    val popupHover by popupEnter.collectIsHoveredAsState()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(buttonHover, popupHover) {
        if (buttonHover || popupHover) open = true
        else {
            kotlinx.coroutines.delay(175)
            open = false
        }
    }
    KeepPlaybackControls(chrome, open)
    val label = stringResource(if (muted) PlayerRes.string.player_unmute else PlayerRes.string.player_mute)
    Box(Modifier.hoverable(enter)) {
        PlayerIconButton(onClick = { audio.setMute(!muted) }) {
            Icon(painterResource(if (muted || volume <= 0f) PlayerRes.drawable.ic_volume_off else PlayerRes.drawable.ic_volume_up), contentDescription = label)
        }
        if (open) {
            PlaybackVolumePopup(
                volume, audio.maxVolume.coerceAtLeast(0.01f), popupEnter,
                onChange = {
                    audio.setVolume(it)
                    audio.setMute(false)
                    onVolume(it)
                },
            )
        }
    }
}

@Composable
private fun PlaybackVolumePopup(
    volume: Float,
    maximum: Float,
    hoverSource: MutableInteractionSource,
    onChange: (Float) -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopCenter,
        offset = androidx.compose.ui.unit.IntOffset(0, with(density) { -102.dp.roundToPx() }),
    ) {
        Surface(Modifier.width(44.dp).height(108.dp).hoverable(hoverSource),
            shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            PlaybackVolumeRail(volume.coerceIn(0f, maximum), maximum, onChange)
        }
    }
}

private fun Modifier.semanticsForAction(label: String): Modifier =
    semantics { contentDescription = label }
