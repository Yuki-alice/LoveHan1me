import SwiftUI
import Network
import ComposeApp

@main
struct iOSApp: App {
    /// 网络变化监听（切网 / 断网恢复）。
    ///
    /// NWPathMonitor 必须在整个 App 生命周期内被强引用：挂在 static 上而不是
    /// init 的局部变量里，局部变量出栈即被释放、监听取不到任何回调。
    private static let pathMonitor: NWPathMonitor = {
        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { _ in
            // 通知共享网络层更新当前连接状态。
            NetworkChangeBridge.shared.onPathChanged()
        }
        return monitor
    }()

    init() {
        MainViewControllerKt.prepareIosApp()
        iOSApp.pathMonitor.start(queue: DispatchQueue(label: "lovehan1me.network-change"))
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
