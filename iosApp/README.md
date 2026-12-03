# iosApp — iOS 壳工程

本目录只承载 iOS 原生壳，全部 UI 与业务来自 `:shared`（Compose Multiplatform）。

## 快速开始

```bash
# 1. 安装工程生成器（首次）
brew install xcodegen

# 2. 生成 Xcode 工程
cd iosApp && xcodegen generate

# 3. 打开并运行
open iosApp.xcodeproj
```

在 macOS 上构建 `iosApp` scheme 时，Xcode 会通过 Gradle 任务
`:shared:embedAndSignAppleFrameworkForXcode` 编译出 `ComposeApp.framework`。

## 结构

| 文件 | 作用 |
|---|---|
| `iosApp/iOSApp.swift` | SwiftUI App 入口 |
| `iosApp/ContentView.swift` | `UIViewControllerRepresentable` 包装共享的 `MainViewController()` |
| `project.yml` | xcodegen 声明式工程配置 |

## 共享入口链路

```
iOSApp.swift → ContentView.swift → MainViewControllerKt.MainViewController()
                                        ↓ (ComposeApp.framework)
                            shared/src/iosMain/.../MainViewController.kt → App()
```

## 说明

- 共享框架名固定为 **ComposeApp**（见 `shared/build.gradle.kts` 中 `baseName = "ComposeApp"`）。
- 真机（iosArm64）与模拟器（iosSimulatorArm64）各自产出一份框架，Gradle 会按目标落盘。
- 若改了共享模块名或 baseName，需要同步更新 `project.yml` 中的 `OTHER_LDFLAGS` 与脚本任务名。
- iOS 使用系统 HTTPS 和 DNS。应用内代理由 Darwin HTTP 客户端使用，视频播放走系统播放器。
