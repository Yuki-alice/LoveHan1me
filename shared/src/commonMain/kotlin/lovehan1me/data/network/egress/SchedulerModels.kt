package lovehan1me.data.network.egress

/**
 * 调度器的共享模型（路由 / 用途 / 强制模式 / 记账口径 / 预算）。
 *
 * 全部纯数据，可进 commonTest；判定在 [EgressScheduler]，记账在 [EgressReporter]。
 */

/**
 * 一条出站路由。
 *
 * ## 为什么没有 UserProxy / SystemProxy / Direct（阶段 0.1 折叠）
 * 那三者在两个执行器里**物理等价**：JVM 侧都只是 `chain.proceed(request)`，出口由
 * client 级 `HanimeProxySelector` 在连接时按设置决定；Darwin 侧都是 `proceed(request)`，
 * 出口由 NSURLSession 决定（手填代理在 Darwin 引擎上根本不生效）。把它们排成三条
 * 只会把**同一个物理出口**的成败记到三个假名字上（审阅 F4）——"设置是代理时，Direct 步
 * 实际走代理，成功却记到 Direct 头上"。
 *
 * 折叠成 [Default]（"客户端当前出口"，代理/直连由设置决定，本层不区分）后，记账字段
 * 说的就是真值；诊断里也诚实地叫"当前网络出口"，不谎称"直连"。
 * 播放层仍需细分（SOCKS 解析不出时退隧道），那份区分改由 `EgressState.proxy` 推导，
 * 不再依赖路由名（见 `PlayerWiring.desktop.kt` 的 `proxyUrlFor`）。
 */
enum class RouteId {
    /** 本地 ECH 网关改写道（唯一真能按请求切换的出口）。 */
    Gate,

    /** 客户端当前出口：代理还是直连由设置决定，HTTP 执行层不区分。 */
    Default,

    /** 网关 CONNECT 隧道（播放器 / CF 验证窗用，非 HTTP 执行器的路由）。 */
    GateTunnel,
}

/** 出站用途：决定预算档位。执行器由建 client 处打标透传，见 Phase 1 方案。 */
enum class EgressPurpose {
    Api,
    Image,
    Video,
    Download,
    Probe,
}

/**
 * 手动强制选路（决策第 7 条逃生舱，Phase 4 由设置页写入）。
 *
 * [Auto] 之外全部短路健康度：ForceGate 无视熔断，ForceDirect 在受限域上预期撞 RST
 * （设置页弹警告），ForceProxy 在无代理时直接诚实失败。
 */
enum class ForceMode {
    Auto,
    ForceGate,
    ForceDirect,
    ForceProxy,
    ;

    companion object {
        /** 未知名一律回 Auto：枚举增删不炸老数据与脏备份。 */
        fun fromName(name: String): ForceMode =
            entries.firstOrNull { it.name == name } ?: Auto
    }
}

/** 单步结局。Blocked = 网关出口被封（403 类），一次即熔该域；其余失败攒够阈值才熔。 */
enum class AttemptOutcome {
    Success,
    TransportError,
    GatewayErrorPage,
    Blocked,
}
