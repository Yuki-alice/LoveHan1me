import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.compose.compiler)
}

dependencies {
    implementation(project(":shared"))
    // M5-5：PlatformScreens 槽位 lambda 引用 CloudflareRoute（NavKey 子类型），需运行时可见
    implementation(libs.navigation3.runtime.cmp)
    implementation(compose.desktop.currentOs)
    implementation(compose.material)
    // P6c-D：骨架屏用 shared 同款 CMP material3（与 :shared 版本一致，含 Expressive opt-in）
    implementation(libs.cmp.material3)

    // P3a 验证切片：图片（Coil 3 桌面，网络引擎 ktor3）与 HTML 解析
    implementation(libs.coil.compose.core)
    implementation(libs.coil.network.ktor3)
    // coil-compose-core 的 AsyncImage 必须显式传 imageLoader；带默认 imageLoader / 单例注册的
    // API 在 coil-compose 完整构件里（desktop 需 setSingletonImageLoaderFactory 才能用网络组件）。
    implementation(libs.coil.compose.full)
    // P4：ksoup 统一走版本目录（P3a 曾硬编码同坐标）
    implementation(libs.ksoup)
}

compose.desktop {
    application {
        mainClass = "lovehan1me.desktop.MainKt"

        jvmArgs(
            // 桌面"系统代理"模式（ProxyType.System，也是设置里的默认值）依赖 JVM 去查 Windows 系统代理，
            // 但 **JVM 默认不查**：sun.net.spi.DefaultProxySelector 只认 -Dhttp.proxyHost 这类系统属性，
            // 于是 TYPE_SYSTEM 实际落到 DIRECT。后果不是"慢"，而是**完全连不上站点** ——
            // 请求超时 → 连 CF 挑战页都拿不到 → 用户看到"根本不弹 Cloudflare 验证窗口"（2026-09-13 实测）。
            // 置 true 后 DefaultProxySelector 才去读系统设置，与用户浏览器同出口
            // （cf_clearance 绑定出口 IP，两边不同出口则验证必然无效）。
            // Main.kt 里还有一次 System.setProperty 兜底；两处都要在 DefaultProxySelector 类加载前生效。
            "-Djava.net.useSystemProxies=true",
        )

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "LoveHan1me"
            // macOS 的 jpackage 拒绝首位为 0 的版本号（原值 "0.1.0" 报
            // 「app-version 中的第一个数字不能为零或负数」→ createDistributable 直接失败）。
            // 该值同时用于 dmg 文件名与 CFBundleShortVersionString，与代码版本无关。
            packageVersion = "1.0.0"
            // 打包产物用 jlink 裁剪运行时，只带被引用的模块。DataStore 的 protobuf
            // 反射实现依赖 sun.misc.Unsafe，而它属于 jdk.unsupported，不显式带上就会在
            // 启动读 DataStore 时抛 NoClassDefFoundError: sun/misc/Unsafe 并整窗崩掉。
            // 注意：`:desktopApp:run` 跑在完整 JDK 上，看不出这个问题——只有打包产物才会暴露。
            modules("jdk.unsupported")
        }
    }
}

// Gate4：桌面调试构建标记。开发运行（`run`）带上，jpackage 发行包不带，
// IsDebugBuild.desktop 只认它（默认 false，宁可藏起调试入口）。
// 注意本块注释说的：run 与打包产物本来就是两条路，正好借来区分构建形态。
// afterEvaluate + findByName：compose 插件的 run 任务非配置期存在，named 会直接炸求值。
afterEvaluate {
    tasks.findByName("run")?.let { task ->
        (task as org.gradle.api.tasks.JavaExec).jvmArgs("-Dlovehan1me.debug=true")
    }
}

// Build both native helpers for the desktop distribution's host.
val desktopIsWindows = providers.systemProperty("os.name").get().startsWith("Windows", ignoreCase = true)
val verificationCrate = rootProject.layout.projectDirectory.dir("native/site-verification")
val verificationTarget = layout.buildDirectory.dir("native/site-verification")
val verificationExecutableName = if (desktopIsWindows) "site-verification.exe" else "site-verification"
val verificationExecutable = verificationTarget.map { it.file("release/$verificationExecutableName") }
val desktopCargo = providers.gradleProperty("desktopCargo")
    .orElse(providers.gradleProperty("siteVerificationCargo"))
    .orElse(providers.environmentVariable("CARGO"))
    .orElse("cargo")

val buildSiteVerification = tasks.register<Exec>("buildSiteVerification") {
    inputs.files(
        verificationCrate.file("Cargo.toml"),
        verificationCrate.file("Cargo.lock"),
        verificationCrate.dir("src"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("cargo", desktopCargo)
    outputs.file(verificationExecutable)

    commandLine(
        desktopCargo.get(),
        "build", "--locked", "--release",
        "--manifest-path", verificationCrate.file("Cargo.toml").asFile.absolutePath,
        "--target-dir", verificationTarget.get().asFile.absolutePath,
    )
}

val gatewayCrate = rootProject.layout.projectDirectory.dir("native/echgate")
val gatewayTarget = layout.buildDirectory.dir("native/echgate")
val gatewayExecutableName = if (desktopIsWindows) "echgate.exe" else "echgate"
val gatewayExecutable = gatewayTarget.map { it.file("release/$gatewayExecutableName") }

val buildEchGate = tasks.register<Exec>("buildEchGate") {
    inputs.files(
        gatewayCrate.file("Cargo.toml"),
        gatewayCrate.file("Cargo.lock"),
        gatewayCrate.dir("src"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.property("cargo", desktopCargo)
    outputs.file(gatewayExecutable)

    commandLine(
        desktopCargo.get(),
        "build", "--locked", "--release",
        "--manifest-path", gatewayCrate.file("Cargo.toml").asFile.absolutePath,
        "--target-dir", gatewayTarget.get().asFile.absolutePath,
    )
}

tasks.processResources {
    dependsOn(buildSiteVerification, buildEchGate)
    from(gatewayExecutable) {
        into("native/echgate")
    }
    from(verificationExecutable) {
        into("native/site-verification")
    }
}
