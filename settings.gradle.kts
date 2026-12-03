pluginManagement {
    // convention plugin 所在的独立构建，须先于 repositories 声明
    includeBuild("build-logic")
    repositories {
        // ⚠️ 插件仓库里**刻意不放** maven.aliyun.com/repository/gradle-plugin。
        // 该镜像对插件 marker 请求在 GitHub runner 上返回 502，而 Gradle 在插件解析阶段
        // 遇到 5xx 会把整条解析判失败（不会翻到后面的仓库），表现为一句和镜像毫无关系的
        // "Plugin [id: 'com.google.devtools.ksp', version: '2.3.12'] was not found in any
        // of the following sources" —— 而该制品其实在 gradlePluginPortal()/mavenCentral() 上都有。
        // 2026-09-27 在 runner 上实测：同一份最小工程、两个各自全新的 GRADLE_USER_HOME
        // （排除缓存影响），不带这一行 BUILD SUCCESSFUL、带上它 BUILD FAILED。
        // 依赖仓库（下面 dependencyResolutionManagement）里的阿里云镜像不受影响，保留。
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // 阶段一②：mediamp 的平台运行时库（mediamp-mpv-runtime-{windows,linux,macos}-*）
        // 在阿里云镜像**长期 404**，而 Gradle 的仓库亲和性会让"从 aliyun 拿到元数据"的
        // 模块只去 aliyun 找 jar（不会回落到后面的源）→ :desktopApp:run 直接失败。
        // 整组 mediamp 强制走 Maven Central 官方源，绕开镜像缺口。
        // （其余依赖仍优先走国内镜像，见下方顺序。）
        exclusiveContent {
            forRepository { mavenCentral() }
            filter {
                includeGroup("org.openani.mediamp")
                includeGroup("org.conscrypt")
            }
        }
        // 同类问题：所有 com.github.* 组都来自 JitPack，镜像（aliyun/腾讯云）代理它们时
        // 元数据能拿到、jar 常缺 → `:app:assembleDebug` 的 transform 环节直接失败。
        // 整组强制回 JitPack 源，保证元数据与产物出自同一仓库。
        // ⚠️ 例外：ajalt/* 实际发布在 Maven Central（非 JitPack），materialkolor 5.0.1 的
        // iOS 产物依赖 com.github.ajalt:colormath（jitpack 坐标在 jitpack 上 404），故从
        // 本独占规则中排除，让其落到下方中央仓库解析（配合 build.gradle.kts 的 replacedBy）。
        exclusiveContent {
            forRepository { maven { url = uri("https://jitpack.io/") } }
            filter { includeGroupByRegex("com\\.github\\.(?!ajalt).+") }
        }
        // 同类问题（③）：coil3 的 KMP 产物在阿里云镜像下"元数据拿得到、klib 取不到"。
        // 阿里云先命中 coil3 的 .module → 亲和性把它钉死在 aliyun → 请求
        // coil-network-{core,ktor3}-iosArm64Main-3.6.1.klib 时 404
        // （仓库里只有全小写的 coil-network-*-iosarm64-3.6.1.klib）。
        //
        // ⚠️ 该坑只在 **iOS 目标**暴露，而 iOS 只能由 macOS 宿主构建 ——
        //    Windows 侧加了阿里云镜像后，桌面/Android 全绿，唯独 iOS 编译从未跑过，
        //    所以一路没被发现。把 coil3 整组钉回 Maven Central，保证元数据与产物同源。
        exclusiveContent {
            forRepository { mavenCentral() }
            filter { includeGroup("io.coil-kt.coil3") }
        }
        // 国内镜像优先：google()/mavenCentral() 直连在国内极慢，镜像命中可大幅缩短首次构建。
        // ⚠️ CI（GitHub runner）上整组跳过：aliyun 对部分请求回 502，而 Gradle 的仓库亲和性
        //    让"从镜像拿到元数据的模块"被钉死在该镜像、5xx 不回落 → 整个解析判死
        //    （2026-10-25 release-desktop 实测 compose.ui 1.12.0.pom 502 ×29）。
        //    插件仓库从没放过 aliyun（见 pluginManagement 注释），是同一教训的依赖仓库面。
        if (System.getenv("CI").toBoolean() || System.getenv("GITHUB_ACTIONS").toBoolean()) {
            logger.lifecycle("CI detected: skipping CN mirrors (aliyun/tencent/huawei), resolving from official repos only")
        } else {
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/public") }
            maven { url = uri("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/") }
            maven { url = uri("https://repo.huaweicloud.com/repository/maven/") }
        }
        // 官方源兜底（镜像缺包时回落；CI 上是唯一源）
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io/") }
    }
}
rootProject.name = "LoveHan1me"

// Android 应用壳（永久）：只放 manifest/权限/服务级宿主代码
// （MainActivity、崩溃处理、应用类、ECH 进程内起服器），页面与业务全在 :shared。
include(":app")

// KMP 共享模块与新增平台入口
include(":shared")
include(":desktopApp")

// 视频模块分层（契约 / 引擎 / UI / 渲染面）。契约层最底，其余都只依赖它。
// 引擎：三端 mediamp 实现 + 派生函数，禁 Compose（T9 守）。
// ui：Compose 控件与弹幕绘制层，禁 mediamp。
// surface：宿主渲染面（既是 @Composable 又必须引用 mediamp，故单独一层），它是唯一两者共存处。
include(":video:contract")
include(":video:engine")
include(":video:ui")
include(":video:surface")
