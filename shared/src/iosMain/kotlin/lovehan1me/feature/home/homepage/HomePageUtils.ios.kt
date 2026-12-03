package lovehan1me.feature.home.homepage

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import lovehan1me.core.platform.saveImageToPhotoLibrary
import lovehan1me.data.network.IosProxyClient
import lovehan1me.data.network.createIosTransport

// iOS 真实现（Gate4-平台能力补齐）：Darwin 拉字节 → 相册。
//
// 与图片管线同栈：公告图是 hanime1 CDN 直链，同样会被 SNI 阻断，
// 故装网关插件（ECH 改写 + 失败回退，判定收敛到 EgressPlanner）。
// 相簿写入复用 core.platform 里截图导出同一 helper（授权 → 主线程 UIImageWriteToSavedPhotosAlbum）。
// 失败语义与 android/desktop 一致：任何异常/无授权/解码失败 → false（调用方据此报 toast）。
//
private val albumClient = IosProxyClient { proxy ->
    createIosTransport(

        withCookies = false,
        requestTimeoutMillis = 30_000,
        retry = true,
        proxyDictionary = proxy,
    )
}

actual suspend fun saveImageToGallery(imageUrl: String): Boolean {
    return try {
        val bytes = albumClient.withClient { it.get(imageUrl).bodyAsBytes() }
        saveImageToPhotoLibrary(bytes)
    } catch (_: Exception) {
        false
    }
}
