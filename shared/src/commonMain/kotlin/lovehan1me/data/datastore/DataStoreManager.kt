package lovehan1me.data.datastore

import lovehan1me.core.domain.model.AccountSession
import lovehan1me.site.SiteCatalog
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import lovehan1me.core.domain.model.AppLanguage
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.AutoMirrorGuard
import lovehan1me.core.domain.model.DOWNLOAD_SPEED_BYTES
import lovehan1me.core.domain.model.DisplayDensity
import lovehan1me.core.domain.model.NavBarStyle
import lovehan1me.core.domain.model.ContrastLevel
import lovehan1me.core.domain.model.PlayerKernel
import lovehan1me.core.domain.model.ProxyMode
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.model.SearchFilterPreset
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.core.domain.model.ThemeMode
import lovehan1me.core.domain.model.VideoSiteMirror
import lovehan1me.core.domain.model.VideoAspectMode
import lovehan1me.core.domain.model.normalizeLongPressSpeed
import lovehan1me.data.network.egress.platformSystemProxyUsable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import lovehan1me.core.util.LogUtil
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile
import okio.Path.Companion.toPath

/**
 * 设置项的实际存储实现（P2b：从 :app 下沉到 KMP 共享层，包名不变）。
 *
 * 与旧实现的差异只有「建库」这一步：
 * - 文件路径改由 [dataStoreFilePath] 提供（Android 端与旧 `preferencesDataStoreFile` 完全同址）；
 * - Android 的 SharedPreferences 历史迁移改由 [platformPreferenceMigrations] 在 androidMain 提供；
 * - Android 侧的 `initialize(context)` 入口见 androidMain 的同名扩展函数。
 */
object DataStoreManager : SettingsStore {
    // 旧实现是 preferencesDataStoreFile("settings")，实际落盘名带 .preferences_pb 后缀
    private const val FILE_NAME = "settings.preferences_pb"

    /**
     * 登录态独立文件（P0-1 系统备份排除）。
     *
     * Android 系统备份规则只能按文件排除、不能按 key 排除，而登录态 6 键此前与
     * 90 个普通设置混在同一个 `settings.preferences_pb` 里 —— `AUTH_KEYS` 在手动
     * 备份里能过滤，在系统备份里形同虚设。独立成文件后，两份 xml 只排除它，
     * 普通设置照常漫游。备份导出/导入的 `AUTH_KEYS` 过滤保留（双保险）。
     */
    internal const val AUTH_FILE_NAME = "auth.preferences_pb"

    /** 命名筛选预设整表序列化后放这个键上（见 [AppSettings.searchFilterPresets]）。 */
    private const val KEY_SEARCH_FILTER_PRESETS = "search_filter_presets"

    /** CF clearance 按域存档整表序列化后放这个键上（见 [AppSettings.cfCookies]）。 */
    private const val KEY_ACCOUNT_SESSIONS = "account_sessions"
    private const val KEY_CF_COOKIES = "cf_cookies"

    private const val KEY_INACTIVE_SITE_MIRRORS = "inactive_video_site_mirrors"

    /** 每域出口覆盖整表序列化后放这个键上（见 [AppSettings.perDomainForceMode]）。 */
    private const val KEY_PER_DOMAIN_FORCE_MODE = "per_domain_force_mode"

    /** 旧版单行 clearance（一个值 + 一个 host），只用于读侧升级回落。 */
    private const val LEGACY_KEY_CF_COOKIE = "cf_cookie"
    private const val LEGACY_KEY_CF_COOKIE_HOST = "cf_cookie_host"

    private val defaults = AppSettings()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutableSettings = MutableStateFlow(defaults)
    override val settings: StateFlow<AppSettings> = mutableSettings
    private val mutableInitialSettingsLoaded = MutableStateFlow(false)
    internal val initialSettingsLoaded = mutableInitialSettingsLoaded.asStateFlow()
    private val writeMutex = Mutex()

    private val storedJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** `Map<String,String>` 整表序列化共用（CF clearance 表 / 每域出口覆盖表）。 */
    private val stringMapSerializer = MapSerializer(String.serializer(), String.serializer())
    private val accountSessionSerializer = MapSerializer(String.serializer(), AccountSession.serializer())
    private val siteMirrorSerializer = MapSerializer(String.serializer(), VideoSiteMirror.serializer())

    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var authStore: DataStore<Preferences>
    @Volatile private var initialized = false

    fun initialize() {
        if (initialized) return
        withInitLock {
            if (initialized) return@withInitLock
            dataStore = PreferenceDataStoreFactory.createWithPath(
                migrations = platformPreferenceMigrations(),
                produceFile = { dataStoreFilePath(FILE_NAME).toPath() },
            )
            authStore = PreferenceDataStoreFactory.createWithPath(
                produceFile = { dataStoreFilePath(AUTH_FILE_NAME).toPath() },
            )
            initialized = true
            scope.launch {
                writeMutex.withLock {
                    runCatching { migrateAuthKeysToDedicatedStore(dataStore, authStore) }
                    val initial = try {
                        readSettings()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LogUtil.w("DataStoreManager", "设置读取失败：${e.message}")
                        null
                    }
                    if (initial != null) mutableSettings.value = initial
                    mutableInitialSettingsLoaded.value = true
                    if (initial != null) {
                        runCatching {
                            dataStore.edit { it.writeMain(initial) }
                            authStore.edit { it.writeAuth(initial) }
                        }
                    }
                }
            }
        }
    }

    private suspend fun readSettings(): AppSettings =
        mergeAuthPreferences(dataStore.data.first(), authStore.data.first()).toAppSettings()

    override suspend fun update(transform: (AppSettings) -> AppSettings) = writeMutex.withLock {
        check(initialized) { "DataStoreManager must be initialized before use" }
        val updated = transform(readSettings())
        dataStore.edit { it.writeMain(updated) }
        authStore.edit { it.writeAuth(updated) }
        mutableSettings.value = updated
    }

    private val current: AppSettings get() = settings.value

    suspend fun restoreBackup(values: Map<String, Any>) = writeMutex.withLock {
        dataStore.edit { preferences ->
            values.filterKeys { it !in AUTH_KEYS }.forEach { (name, value) -> preferences.putRaw(name, value) }
        }
        // 登录态不随备份走：auth 存原样不动；合并视图重算，避免主存缺 auth 键
        // 把登录态读成默认值（否则恢复后会闪现一次"未登录"再纠正）。
        val restored = readSettings()
        dataStore.edit { it.writeMain(restored) }
        mutableSettings.value = restored
    }

    fun exportBackup(): Map<String, Any> = current.toMap().filterKeys { it !in AUTH_KEYS }

    private fun Preferences.toAppSettings(): AppSettings = AppSettings(
        appLanguage = AppLanguage.fromPreference(string("app_language", defaults.appLanguage.preferenceValue)),
        themeMode = ThemeMode.fromValue(string("use_dark_mode", defaults.themeMode.value)),
        themeId = string("app_theme_id", defaults.themeId),
        amoled = bool("amoled_black", defaults.amoled),
        dynamicSubjectTheme = bool("dynamic_subject_theme", defaults.dynamicSubjectTheme),
        contrastLevel = ContrastLevel.fromValue(string("app_contrast_level", defaults.contrastLevel.value)),
        allowPipMode = bool("allow_pip_mode", defaults.allowPipMode),
        secureMode = bool("secure_mode", defaults.secureMode),
        disableComments = bool("disable_comments", defaults.disableComments),
        hapticFeedbackEnabled = bool("haptic_feedback_enabled", defaults.hapticFeedbackEnabled),
        navBarStyle = NavBarStyle.fromValue(
            string("nav_bar_style", defaults.navBarStyle.value)
        ),
        usageNoticeAccepted = bool("usage_notice_accepted_v2", defaults.usageNoticeAccepted),
        accountSessions = this[stringPreferencesKey(KEY_ACCOUNT_SESSIONS)]?.let { encoded ->
            runCatching { storedJson.decodeFromString(accountSessionSerializer, encoded) }.getOrDefault(emptyMap())
        } ?: migrateLegacySession(
            bool("already_login", false), string("cookie", ""), string("saved_user_id", ""),
        ),
        localListNoticeDismissed = bool(
            "local_list_notice_dismissed",
            defaults.localListNoticeDismissed,
        ),
        cfCookies = decodeCfCookies(
            raw = nullableString(KEY_CF_COOKIES),
            legacyCookie = nullableString(LEGACY_KEY_CF_COOKIE),
            legacyHost = nullableString(LEGACY_KEY_CF_COOKIE_HOST),
        ),
        desktopBrowserUserAgent = string("desktop_browser_user_agent", defaults.desktopBrowserUserAgent),
        domainName = string("domain_name", defaults.domainName), selectedBaseUrl = string("selectedBaseUrl", defaults.selectedBaseUrl),
        useCustomMirrorSite = bool("use_custom_mirror_site", defaults.useCustomMirrorSite), customMirrorSite = string("custom_mirror_site", defaults.customMirrorSite),
        inactiveVideoSiteMirrors = runCatching {
            storedJson.decodeFromString(siteMirrorSerializer, string(KEY_INACTIVE_SITE_MIRRORS, "{}"))
        }.getOrDefault(emptyMap()),
        appendCustomMirrorPath = bool("append_custom_mirror_path", defaults.appendCustomMirrorPath), useBuiltInHosts = bool("use_built_in_hosts", defaults.useBuiltInHosts),
        autoBuiltInHosts = bool("auto_built_in_hosts", defaults.autoBuiltInHosts),
        // 条件默认开：仅当用户没有可用代理时才默认开网关。
        // 键已存在时 bool() 直接返回盘上的值，本默认值不参与 —— 老用户的选择不会被悄悄改掉。
        useEchGate = bool("use_ech_gate", defaults.useEchGate && !hasConfiguredProxy()),
        egressForceMode = string("egress_force_mode", defaults.egressForceMode),
        perDomainForceMode = decodeStringMap(string(KEY_PER_DOMAIN_FORCE_MODE, "")),
        customHostsData = string("custom_hosts_data", defaults.customHostsData), useDoH = bool("use_doh", defaults.useDoH), dohPreset = string("doh_preset", defaults.dohPreset),
        dohCustomUrl = string("doh_custom_url", defaults.dohCustomUrl), dohBootstrapIps = string("doh_bootstrap_ips", defaults.dohBootstrapIps), dohTimeoutSeconds = int("doh_timeout_seconds", defaults.dohTimeoutSeconds),
        proxyType = ProxyType.fromId(int("proxy_type", defaults.proxyType.id)), proxyIp = string("proxy_ip", defaults.proxyIp), proxyPort = int("proxy_port", defaults.proxyPort), proxyMode = ProxyMode.fromId(int("proxy_mode", defaults.proxyMode.id)), proxyRuleHosts = string("proxy_rule_hosts", defaults.proxyRuleHosts), autoMirrorGuard = AutoMirrorGuard.fromId(int("auto_mirror_guard", defaults.autoMirrorGuard.id)), echGateTimeoutSec = int("ech_gate_timeout_sec", defaults.echGateTimeoutSec), echGateDohUrl = string("ech_gate_doh_url", defaults.echGateDohUrl), echGateEchB64 = string("ech_gate_ech_b64", defaults.echGateEchB64),
        cachedUpdateJson = nullableString("app_update_cached_json"), ignoredVersionCode = int("app_update_ignored_version_code", defaults.ignoredVersionCode),
        updateCheckedAtMs = long("update_checked_at_ms", defaults.updateCheckedAtMs),
        cachedAnnouncementJson = nullableString("announcement_cached_json"),
        readAnnouncementKeys = nullableString("announcement_read_keys")?.split(',')?.filter(String::isNotBlank).orEmpty(),
        downloadCountLimit = int("download_count_limit", defaults.downloadCountLimit),
        downloadSpeedLimitIndex = intInRange("download_speed_limit", defaults.downloadSpeedLimitIndex, DOWNLOAD_SPEED_BYTES.indices),
        usePrivateStorage = bool("use_private_storage", defaults.usePrivateStorage), safDownloadPath = nullableString("saf_download_path"), collapseDownloadedGroup = bool("collapse_downloaded_group", defaults.collapseDownloadedGroup),
        playerKernel = PlayerKernel.fromValue(string("switch_player_kernel", defaults.playerKernel.value)),
        playerSpeed = floatString("player_speed", defaults.playerSpeed), longPressSpeedTime = normalizeLongPressSpeed(floatString("long_press_speed_times", defaults.longPressSpeedTime)),
        videoLanguage = string("video_language", defaults.videoLanguage), videoQuality = string("default_video_quality", defaults.videoQuality), showPlayedIndicator = bool("show_played_indicator", defaults.showPlayedIndicator),
        videoAspect = VideoAspectMode.fromValue(string("video_aspect", defaults.videoAspect.value)),
        superResolutionLevel = int("super_resolution", defaults.superResolutionLevel),
        pictureBrightness = floatString("picture_brightness", defaults.pictureBrightness), pictureContrast = floatString("picture_contrast", defaults.pictureContrast), pictureSaturation = floatString("picture_saturation", defaults.pictureSaturation),
        allowResumePlayback = bool("allow_resume_playback", defaults.allowResumePlayback),
        autoPlayOnEnter = bool("auto_play_on_enter", defaults.autoPlayOnEnter),
        autoPlayNext = bool("auto_play_next", defaults.autoPlayNext),
        loopSingle = bool("loop_single", defaults.loopSingle),
        danmakuEnabled = bool("danmaku_enabled", defaults.danmakuEnabled), danmakuCommentEnabled = bool("danmaku_comment_enabled", defaults.danmakuCommentEnabled), danmakuProxyBase = string("danmaku_proxy_base", defaults.danmakuProxyBase), danmakuAppId = danmakuCredentials().first, danmakuAppSecret = danmakuCredentials().second,
        danmakuFontSizeSp = int("danmaku_font_size", defaults.danmakuFontSizeSp), danmakuOpacityPercent = int("danmaku_opacity", defaults.danmakuOpacityPercent), danmakuDisplayAreaPercent = int("danmaku_display_area", defaults.danmakuDisplayAreaPercent), danmakuSpeedPercent = int("danmaku_speed", defaults.danmakuSpeedPercent), danmakuShowScroll = bool("danmaku_show_scroll", defaults.danmakuShowScroll), danmakuShowTop = bool("danmaku_show_top", defaults.danmakuShowTop), danmakuShowBottom = bool("danmaku_show_bottom", defaults.danmakuShowBottom),
        mpvProfile = string("mpv_profile", defaults.mpvProfile), enableGpuNextRenderer = bool("mpv_gpu_next_render", defaults.enableGpuNextRenderer), mpvInterpolation = bool("mpv_interpolation", defaults.mpvInterpolation),
        mpvDeband = bool("mpv_deband", defaults.mpvDeband), mpvFramedrop = bool("mpv_framedrop", defaults.mpvFramedrop), mpvHwdec = string("mpv_hwdecx", defaults.mpvHwdec),
        mpvCacheSecs = int("mpv_cache_secs", defaults.mpvCacheSecs), mpvTlsVerify = bool("mpv_tls_verify", defaults.mpvTlsVerify), mpvNetworkTimeout = int("mpv_network_timeout", defaults.mpvNetworkTimeout), customMpvParams = string("mpv_custom_parameters", defaults.customMpvParams),
        searchArtistIgnoreVideoType = bool("search_artist_ignore_video_type", defaults.searchArtistIgnoreVideoType), disableMobileDataWarning = bool("disable_mobile_data_warning", defaults.disableMobileDataWarning),
        funLoadingHints = bool("fun_loading_hints", defaults.funLoadingHints), checkInEnabled = bool("check_in_enabled", defaults.checkInEnabled),
        searchGridColumnsCompact = int("search_grid_columns_compact", defaults.searchGridColumnsCompact), searchGridColumnsMedium = int("search_grid_columns_medium", defaults.searchGridColumnsMedium),
        searchGridColumnsExpanded = int("search_grid_columns_expanded", defaults.searchGridColumnsExpanded), searchGridColumnsLarge = int("search_grid_columns_large", defaults.searchGridColumnsLarge),
        searchGridColumnsExtraLarge = int("search_grid_columns_extra_large", defaults.searchGridColumnsExtraLarge),
        subscriptionArtistRows = intInRange("subscription_artist_rows", defaults.subscriptionArtistRows, 1..3),
        homeCategoryOrder = nullableString("home_category_order")?.split(',')?.filter(String::isNotBlank).orEmpty(),
        hiddenHomeCategoryKeys = nullableString("home_category_hidden")?.split(',')?.filter(String::isNotBlank)?.toSet().orEmpty(),
        searchFilterPresets = decodeFilterPresets(nullableString(KEY_SEARCH_FILTER_PRESETS)),
        alwaysShowUpdateCard = bool("developer_always_show_update_card", defaults.alwaysShowUpdateCard),
        displayDensity = DisplayDensity.fromPercent(int("developer_display_density_percent", defaults.displayDensity.percent)),
    )

    private fun MutablePreferences.writeMain(value: AppSettings) {
        remove(stringPreferencesKey("app_update_cached_json"))
        remove(stringPreferencesKey("saf_download_path"))
        // 旧单行 clearance 已并入 cf_cookies，这里彻底删掉：留着的话用户清掉验证后、
        // 读侧升级回落会把它再捞回来（复活一把已经作废的钥匙）。
        remove(stringPreferencesKey(LEGACY_KEY_CF_COOKIE))
        remove(stringPreferencesKey(LEGACY_KEY_CF_COOKIE_HOST))
        value.toMap().filterKeys { it !in AUTH_KEYS }.forEach { (name, raw) -> putRaw(name, raw) }
    }

    private fun MutablePreferences.writeAuth(value: AppSettings) {
        remove(booleanPreferencesKey("already_login"))
        remove(stringPreferencesKey("saved_user_id"))
        remove(stringPreferencesKey("cookie"))
        value.toMap().filterKeys { it in AUTH_KEYS }.forEach { (name, raw) -> putRaw(name, raw) }
    }

    private fun AppSettings.toMap(): Map<String, Any> = buildMap {
        put("app_language", appLanguage.preferenceValue); put("use_dark_mode", themeMode.value); put("app_theme_id", themeId); put("amoled_black", amoled); put("dynamic_subject_theme", dynamicSubjectTheme); put("app_contrast_level", contrastLevel.value)
        put("allow_pip_mode", allowPipMode); put("secure_mode", secureMode); put("disable_comments", disableComments); put("haptic_feedback_enabled", hapticFeedbackEnabled); put("nav_bar_style", navBarStyle.value)
        put("usage_notice_accepted_v2", usageNoticeAccepted); put("local_list_notice_dismissed", localListNoticeDismissed); put(KEY_CF_COOKIES, encodeCfCookies(cfCookies)); put("desktop_browser_user_agent", desktopBrowserUserAgent)
        put(KEY_ACCOUNT_SESSIONS, storedJson.encodeToString(accountSessionSerializer, accountSessions))
        put(KEY_INACTIVE_SITE_MIRRORS, storedJson.encodeToString(siteMirrorSerializer, inactiveVideoSiteMirrors))
        put("domain_name", domainName); put("selectedBaseUrl", selectedBaseUrl); put("use_custom_mirror_site", useCustomMirrorSite); put("custom_mirror_site", customMirrorSite); put("append_custom_mirror_path", appendCustomMirrorPath); put("use_built_in_hosts", useBuiltInHosts); put("auto_built_in_hosts", autoBuiltInHosts); put("use_ech_gate", useEchGate); put("egress_force_mode", egressForceMode); put(KEY_PER_DOMAIN_FORCE_MODE, encodeStringMap(perDomainForceMode)); put("custom_hosts_data", customHostsData); put("use_doh", useDoH); put("doh_preset", dohPreset); put("doh_custom_url", dohCustomUrl); put("doh_bootstrap_ips", dohBootstrapIps); put("doh_timeout_seconds", dohTimeoutSeconds); put("proxy_type", proxyType.id); put("proxy_ip", proxyIp); put("proxy_port", proxyPort); put("proxy_mode", proxyMode.id); put("proxy_rule_hosts", proxyRuleHosts); put("auto_mirror_guard", autoMirrorGuard.id); put("ech_gate_timeout_sec", echGateTimeoutSec); put("ech_gate_doh_url", echGateDohUrl); put("ech_gate_ech_b64", echGateEchB64)
        cachedUpdateJson?.let { put("app_update_cached_json", it) }; put("app_update_ignored_version_code", ignoredVersionCode); put("update_checked_at_ms", updateCheckedAtMs)
        cachedAnnouncementJson?.let { put("announcement_cached_json", it) }; put("announcement_read_keys", readAnnouncementKeys.joinToString(",")); put("download_count_limit", downloadCountLimit); put("download_speed_limit", downloadSpeedLimitIndex); put("use_private_storage", usePrivateStorage); safDownloadPath?.let { put("saf_download_path", it) }; put("collapse_downloaded_group", collapseDownloadedGroup)
        put("switch_player_kernel", playerKernel.value); put("player_speed", playerSpeed.toString()); put("long_press_speed_times", longPressSpeedTime.toString()); put("video_language", videoLanguage); put("default_video_quality", videoQuality); put("show_played_indicator", showPlayedIndicator); put("allow_resume_playback", allowResumePlayback); put("auto_play_on_enter", autoPlayOnEnter); put("auto_play_next", autoPlayNext); put("loop_single", loopSingle)
        put("video_aspect", videoAspect.value); put("super_resolution", superResolutionLevel); put("picture_brightness", pictureBrightness.toString()); put("picture_contrast", pictureContrast.toString()); put("picture_saturation", pictureSaturation.toString())
        put("danmaku_enabled", danmakuEnabled); put("danmaku_comment_enabled", danmakuCommentEnabled); put("danmaku_proxy_base", danmakuProxyBase)
        put("danmaku_font_size", danmakuFontSizeSp); put("danmaku_opacity", danmakuOpacityPercent); put("danmaku_display_area", danmakuDisplayAreaPercent); put("danmaku_speed", danmakuSpeedPercent); put("danmaku_show_scroll", danmakuShowScroll); put("danmaku_show_top", danmakuShowTop); put("danmaku_show_bottom", danmakuShowBottom)
        val (storedAppId, storedAppSecret) = danmakuCredentialsToPersist(
            danmakuAppId, danmakuAppSecret, defaults.danmakuAppId, defaults.danmakuAppSecret,
        )
        put("danmaku_app_id", storedAppId); put("danmaku_app_secret", storedAppSecret)
        put("mpv_profile", mpvProfile); put("mpv_gpu_next_render", enableGpuNextRenderer); put("mpv_interpolation", mpvInterpolation); put("mpv_deband", mpvDeband); put("mpv_framedrop", mpvFramedrop); put("mpv_hwdecx", mpvHwdec); put("mpv_cache_secs", mpvCacheSecs); put("mpv_tls_verify", mpvTlsVerify); put("mpv_network_timeout", mpvNetworkTimeout); put("mpv_custom_parameters", customMpvParams)
        put("search_artist_ignore_video_type", searchArtistIgnoreVideoType); put("disable_mobile_data_warning", disableMobileDataWarning); put("fun_loading_hints", funLoadingHints); put("check_in_enabled", checkInEnabled)
        put("search_grid_columns_compact", searchGridColumnsCompact); put("search_grid_columns_medium", searchGridColumnsMedium); put("search_grid_columns_expanded", searchGridColumnsExpanded); put("search_grid_columns_large", searchGridColumnsLarge); put("search_grid_columns_extra_large", searchGridColumnsExtraLarge)
        put("subscription_artist_rows", subscriptionArtistRows)
        put("home_category_order", homeCategoryOrder.joinToString(",")); put("home_category_hidden", hiddenHomeCategoryKeys.joinToString(","))
        put(KEY_SEARCH_FILTER_PRESETS, encodeFilterPresets(searchFilterPresets))
        put("developer_always_show_update_card", alwaysShowUpdateCard); put("developer_display_density_percent", displayDensity.percent)
    }

    /**
     * 预设整表 ↔ JSON 串。
     *
     * 读侧必须容错：这一串是「用户数据 + 未来版本可能写坏的形状」，解析失败只该丢掉预设，
     * 不该让 [toAppSettings] 直接抛异常把整个设置体系带崩（那样连主题都读不出来）。
     */
    private fun decodeFilterPresets(raw: String?): List<SearchFilterPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { storedJson.decodeFromString<List<SearchFilterPreset>>(raw) }
            .getOrElse { emptyList() }
    }

    private fun encodeFilterPresets(value: List<SearchFilterPreset>): String =
        runCatching { storedJson.encodeToString(value) }.getOrElse { "" }

    /**
     * 读 CF clearance 表。[raw] 缺失（老存档从没写过 `cf_cookies`）时，把旧版单行
     * `cf_cookie` + `cf_cookie_host` 升上来 —— 否则每次改存储形状都要用户重验一次。
     *
     * [raw] 存在但解析失败只当没有凭据，不能让设置整体读崩。
     */
    internal fun decodeCfCookies(
        raw: String?,
        legacyCookie: String?,
        legacyHost: String?,
    ): Map<String, String> {
        if (!raw.isNullOrBlank()) {
            val decoded = runCatching {
                storedJson.decodeFromString(stringMapSerializer, raw)
            }.getOrNull().orEmpty()
            return decoded.lowercaseKeys().filterValues { it.isNotBlank() }
        }
        val host = legacyHost?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val cookie = legacyCookie?.takeIf { it.isNotBlank() }
        return if (host != null && cookie != null) mapOf(host to cookie) else emptyMap()
    }

    internal fun encodeCfCookies(value: Map<String, String>): String =
        storedJson.encodeToString(stringMapSerializer, value.lowercaseKeys())

    /** 每域出口覆盖表：缺失/坏 JSON 一律当空表（= 全部跟随全局），绝不炸设置读取。 */
    internal fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { storedJson.decodeFromString(stringMapSerializer, raw) }.getOrNull().orEmpty()
    }

    internal fun encodeStringMap(value: Map<String, String>): String =
        storedJson.encodeToString(stringMapSerializer, value)

    private fun Map<String, String>.lowercaseKeys(): Map<String, String> =
        entries.associate { (host, cookie) -> host.lowercase() to cookie }

    private fun Preferences.bool(name: String, default: Boolean) = runCatching { this[booleanPreferencesKey(name)] }.getOrNull() ?: default

    /**
     * 首次运行（`use_ech_gate` 键缺失）时，网关默认值的从属条件：**用户没有可用代理**。
     *
     * 由来：设置项自称「免代理直连」，即网关是代理的**替代品**；而代理档默认是
     * `System`，两者叠在一起等于"默认状态下网关把系统代理整个绕开"。网关被阻断时，
     * 原本能用的代理路径就没了 —— 见 [lovehan1me.data.network.egress.RouteHealth]。
     *
     * `System` 档在公共层判不出来，交给平台（[lovehan1me.data.network.egress.platformSystemProxyUsable]）；
     * 解析不出来即视为"没有可用代理"，与运行期 [lovehan1me.data.network.egress.currentProxyState] 同一口径。
     */
    private fun Preferences.hasConfiguredProxy(): Boolean {
        val type = ProxyType.fromId(int("proxy_type", defaults.proxyType.id))
        val configured = string("proxy_ip", defaults.proxyIp).isNotBlank() &&
            int("proxy_port", defaults.proxyPort) in 1..65535
        return when (type) {
            ProxyType.Http, ProxyType.Socks -> configured
            ProxyType.System -> platformSystemProxyUsable()
            ProxyType.Direct -> false
        }
    }
    private fun Preferences.int(name: String, default: Int) = intOrNull(name) ?: default
    private fun Preferences.long(name: String, default: Long) = longOrNull(name) ?: default
    private fun Preferences.longOrNull(name: String) = runCatching { this[longPreferencesKey(name)] }.getOrNull() ?: runCatching { this[stringPreferencesKey(name)]?.toLongOrNull() }.getOrNull()
    private fun Preferences.intOrNull(name: String) = runCatching { this[intPreferencesKey(name)] }.getOrNull() ?: runCatching { this[stringPreferencesKey(name)]?.toIntOrNull() }.getOrNull()
    private fun Preferences.intInRange(name: String, default: Int, range: IntRange) = intOrNull(name)?.takeIf { it in range } ?: default
    private fun Preferences.string(name: String, default: String) = nullableString(name) ?: default
    private fun Preferences.nullableString(name: String) = runCatching { this[stringPreferencesKey(name)] }.getOrNull()
    private fun Preferences.floatString(name: String, default: Float) = nullableString(name)?.toFloatOrNull() ?: default
    private fun Preferences.danmakuCredentials(): Pair<String, String> = resolveDanmakuCredentials(
        storedAppId = nullableString("danmaku_app_id"),
        storedAppSecret = nullableString("danmaku_app_secret"),
        builtInAppId = defaults.danmakuAppId,
        builtInAppSecret = defaults.danmakuAppSecret,
    )
    private fun MutablePreferences.putRaw(name: String, value: Any) { when (value) { is Boolean -> this[booleanPreferencesKey(name)] = value; is Int -> this[intPreferencesKey(name)] = value; is Long -> this[longPreferencesKey(name)] = value; is Float -> this[floatPreferencesKey(name)] = value; is String -> this[stringPreferencesKey(name)] = value; is Set<*> -> this[stringSetPreferencesKey(name)] = value.filterIsInstance<String>().toSet() } }
    /**
     * 备份导出/导入都跳过这些键。
     *
     * 弹幕 AppID 单独导出去没有意义（签名需要 secret 才成立），留着反而会让
     * 导入方出现"填了 ID 却总是鉴权失败"的半截配置，故与 secret 成对排除。
     */
    private val AUTH_KEYS = setOf(
        "already_login", "saved_user_id", "cookie", KEY_ACCOUNT_SESSIONS, KEY_CF_COOKIES,
        "danmaku_app_id", "danmaku_app_secret",
    )

    private val AUTH_BOOL_KEYS = listOf("already_login")
    private val AUTH_STRING_KEYS = listOf(
        "saved_user_id", "cookie", KEY_ACCOUNT_SESSIONS, KEY_CF_COOKIES,
        "danmaku_app_id", "danmaku_app_secret",
    )

    /**
     * 合并视图：主存 + 登录态独立存。auth 侧有值才覆盖（缺键回落主存的老值/默认），
     * 故迁移窗口内（主存还有、auth 还没有）读到的仍是老值，不闪断。
     */
    internal fun mergeAuthPreferences(main: Preferences, auth: Preferences): Preferences =
        mutablePreferencesOf().apply {
            @Suppress("UNCHECKED_CAST")
            for ((key, value) in main.asMap()) {
                this[key as Preferences.Key<Any?>] = value
            }
            for (name in AUTH_BOOL_KEYS) {
                val key = booleanPreferencesKey(name)
                auth[key]?.let { this[key] = it }
            }
            for (name in AUTH_STRING_KEYS) {
                val key = stringPreferencesKey(name)
                auth[key]?.let { this[key] = it }
            }
        }

    /**
     * 老存档一次性迁移：主存里的登录态键搬到独立存。
     *
     * auth 侧已有不覆盖（崩溃在"写 auth 后、删主存前"会留下双份，以 auth 为准）；
     * 搬完从主存删除 —— 此后主存永不再出现这 6 个键（`writeMain` 本来就不写它们）。
     * 幂等：主存无残留即 no-op。
     */
    internal suspend fun migrateAuthKeysToDedicatedStore(
        main: DataStore<Preferences>,
        auth: DataStore<Preferences>,
    ) {
        val mainFirst = main.data.first()
        val boolKeys = AUTH_BOOL_KEYS.map(::booleanPreferencesKey)
        val stringKeys = AUTH_STRING_KEYS.map(::stringPreferencesKey)
        if (boolKeys.none { mainFirst.contains(it) } && stringKeys.none { mainFirst.contains(it) }) return
        auth.edit { a ->
            for (key in boolKeys) {
                if (!a.contains(key)) mainFirst[key]?.let { a[key] = it }
            }
            for (key in stringKeys) {
                if (!a.contains(key)) mainFirst[key]?.let { a[key] = it }
            }
        }
        main.edit { m ->
            boolKeys.forEach { m.remove(it) }
            stringKeys.forEach { m.remove(it) }
        }
    }
}

/**
 * 弹幕凭据的读法：**盘面上的空串不能把内置凭据顶掉**。
 *
 * [DataStoreManager.initialize] 首启就把全部默认值落盘（`write(initial)`），
 * 而 `string()` 只要键存在就返回盘上的值。于是"凭据改为构建期注入"之前
 * 跑过一次的那份数据，会留下 `danmaku_app_id=""`，此后无论构建里注了什么
 * 都读成空 —— `DanmakuProvider.from` 判为未配置，播放器上表现为"根本没有弹幕"。
 *
 * 两项**都**空才回落到内置（清空 = 用内置，与设置页文案同一套语义）；
 * 只填了一项则原样交出去，让 `DanmakuProvider.from` 按"配对不成立"处理 ——
 * 把用户手填的 ID 和项目的内置 secret 拼成一对四不像，报的会是更难查的 403。
 */
internal fun resolveDanmakuCredentials(
    storedAppId: String?,
    storedAppSecret: String?,
    builtInAppId: String,
    builtInAppSecret: String,
): Pair<String, String> =
    if (storedAppId.isNullOrBlank() && storedAppSecret.isNullOrBlank()) {
        builtInAppId to builtInAppSecret
    } else {
        storedAppId.orEmpty() to storedAppSecret.orEmpty()
    }

/**
 * 弹幕凭据的写法：[resolveDanmakuCredentials] 的反向操作 —— **内置那对不落盘**。
 *
 * 读侧把盘上的空值补成内置凭据，写侧若原样回写就把内置凭据伪装成了"用户自己填的"：
 * 下一次构建换了注入的那对，旧值仍然非空 ⇒ 继续顶在新值上面，弹幕会静默 403 且
 * 界面上看不出原因。顺带一个好处是明文密钥不再进 `settings.preferences_pb`
 * （那个文件不受 [DataStoreManager] 的备份排除保护）。
 *
 * 写空串而不是删键：读侧本来就按"空白 = 未配置"处理，于是老存档里已经写进去的
 * 那份也会在下次启动时被洗掉。
 */
internal fun danmakuCredentialsToPersist(
    appId: String,
    appSecret: String,
    builtInAppId: String,
    builtInAppSecret: String,
): Pair<String, String> =
    if (appId == builtInAppId && appSecret == builtInAppSecret) {
        "" to ""
    } else {
        appId to appSecret
    }

internal fun migrateLegacySession(loggedIn: Boolean, cookie: String, userId: String): Map<String, AccountSession> =
    if (loggedIn || cookie.isNotBlank() || userId.isNotBlank()) {
        mapOf(SiteCatalog.HANIME_ACCOUNT_SCOPE to AccountSession(loggedIn, cookie, userId))
    } else {
        emptyMap()
    }
