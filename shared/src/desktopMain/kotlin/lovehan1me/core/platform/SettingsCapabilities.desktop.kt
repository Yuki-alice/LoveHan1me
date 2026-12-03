package lovehan1me.core.platform

/**
 * 桌面：能力比 Android 窄一半，且**宽窄与内核设置无关**（`createPlaybackEngine` 忽略 kernel）。
 *
 * 逐项依据：
 * - `secureMode = false` —— `applySecureMode` 在 desktopMain 是空实现
 *   （桌面窗口没有 FLAG_SECURE 对等能力）；
 * - `hapticFeedback = false` —— by-design no-op（桌面无触感硬件，见
 *   `HapticFeedback.desktop.kt`；DoD 允许平台本无语义项）；
 * - `pipMode = false` —— `DesktopVideoPageHost.shouldEnterPip()` 恒 `false`，
 *   注释明确「桌面端恒不进入 PiP，是接口要求的空覆写，不是遗漏实现」；
 * - `meteredDataWarning = false` —— `isActiveNetworkMetered()` 恒 `false`，守卫永不触发；
 * - `mpvAdvancedSettings = true` —— 桌面引擎**就是** mpv，这一页在桌面本应生效
 *   （参数由 `DesktopMpvPlaybackEngine.applyMpvSettings` 下发）；
 * - `mpvVideoOutput = false` —— 渲染面是 `PlatformVideoSurface.desktop` 的 Skia 面，
 *   直接持有 mediamp 的 player 且 `vo` 由 mediamp 持有；运行时改 `vo` 会重建视频输出、
 *   打断与嵌入窗口的绑定，故不提供该开关（不是漏实现）；
 * - `mpvMediacodecHwdec = false` —— 无 mediacodec，hwdec 只保留 auto / HW / SW 三档语义。
 */
actual fun settingsPlatformCapabilities(): SettingsPlatformCapabilities =
    SettingsPlatformCapabilities(
        secureMode = false,
        hapticFeedback = false,
        pipMode = false,
        meteredDataWarning = false,
        mpvAdvancedSettings = true,
        mpvVideoOutput = false,
        mpvMediacodecHwdec = false,
    )

/**
 * 桌面播放能力真值。依据：
 * - `fullscreen = true` —— `DesktopVideoPageHost.applyFullscreen` 用 AWT `setFullScreenWindow` 真实现；
 * - `brightness = false` —— 桌面无调节显示器硬件亮度的 API，`applyBrightness` 是空实现；
 * - `pipMode = false` —— `shouldEnterPip()` 恒 `false`（桌面多窗口语义，非遗漏）；
 * - `gateRewrite = true` / `mediaProxy = true` —— `PlayerWiring.desktop` 两条通道都接了实现
 *   （`gateRewrite` 共用 common 判定，`proxyUrlFor` 在本端真有取值逻辑）。
 */
actual fun playerPlatformCapabilities(): PlayerPlatformCapabilities =
    PlayerPlatformCapabilities(
        fullscreen = true,
        brightness = false,
        pipMode = false,
        gateRewrite = false,
        mediaProxy = true,
    )
