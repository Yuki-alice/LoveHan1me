@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package lovehan1me.data.network

import kotlinx.cinterop.reinterpret
import platform.CFNetwork.CFNetworkCopyProxiesForURL
import platform.CFNetwork.kCFProxyTypeHTTP
import platform.CFNetwork.kCFProxyTypeHTTPS
import platform.CFNetwork.kCFProxyTypeKey
import platform.CFNetwork.kCFProxyTypeNone
import platform.CFNetwork.kCFProxyTypeSOCKS
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFStringCompare
import platform.CoreFoundation.CFPropertyListCreateWithData
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFURLCreateWithString
import platform.CoreFoundation.kCFCompareEqualTo
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.NSPropertyListSerialization
import platform.Foundation.NSPropertyListXMLFormat_v1_0
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * iOS 应用内代理字典（网络优化 1.2）：四模式 + 例外表恒含回环。
 * 纯函数离线断言（活计划 1.2 验收第 1 条）；真机上"Direct 空字典能否真正
 * 关闭系统代理 / SOCKS 兼容性"两项手工验收见活计划（未验）。
 */
class ProxyDictionaryTest {

    @Test
    fun cfNetworkSelectsHttpProxyAndBypassesGateway() {
        val settings = proxyDictionaryFor(HProxyTypes.TYPE_HTTP, "127.0.0.1", 8101)!!
        assertProxyType("http://test.example/", settings, kCFProxyTypeHTTP)
        assertProxyType("https://test.example/", settings, kCFProxyTypeHTTPS)
        assertProxyType("http://127.0.0.1:18080/", settings, kCFProxyTypeNone)
        val socks = proxyDictionaryFor(HProxyTypes.TYPE_SOCKS, "127.0.0.1", 8102)!!
        assertProxyType("https://test.example/", socks, kCFProxyTypeSOCKS)
    }

    private fun assertProxyType(url: String, settings: Map<Any?, Any?>, expected: CFStringRef?) {
        val plist = checkNotNull(NSPropertyListSerialization.dataWithPropertyList(
            settings, NSPropertyListXMLFormat_v1_0, 0u, null,
        ))
        val data = checkNotNull(CFDataCreate(null, plist.bytes?.reinterpret(), plist.length.toLong()))
        try {
            val dictionary = checkNotNull(CFPropertyListCreateWithData(null, data, 0u, null, null))
            try {
                val text = checkNotNull(CFStringCreateWithCString(null, url, kCFStringEncodingUTF8))
                try {
                    val target = checkNotNull(CFURLCreateWithString(null, text, null))
                    try {
                        val result = checkNotNull(CFNetworkCopyProxiesForURL(target, dictionary.reinterpret()))
                        try {
                            val proxy = checkNotNull(CFArrayGetValueAtIndex(result, 0))
                            val type = checkNotNull(CFDictionaryGetValue(proxy.reinterpret(), kCFProxyTypeKey))
                            assertEquals(
                                kCFCompareEqualTo,
                                CFStringCompare(type.reinterpret(), expected, 0u),
                                "Unexpected CFNetwork proxy type for $url",
                            )
                        } finally {
                            CFRelease(result)
                        }
                    } finally {
                        CFRelease(target)
                    }
                } finally {
                    CFRelease(text)
                }
            } finally {
                CFRelease(dictionary)
            }
        } finally {
            CFRelease(data)
        }
    }

    @Test
    fun 直连档给空字典() {
        assertEquals(emptyMap(), proxyDictionaryFor(HProxyTypes.TYPE_DIRECT, "", -1))
    }

    @Test
    fun 跟随系统档返回null_不设代理键() {
        assertNull(proxyDictionaryFor(HProxyTypes.TYPE_SYSTEM, "1.2.3.4", 8080))
    }

    @Test
    fun HTTP档含HTTP与HTTPS两组键() {
        val dict = proxyDictionaryFor(HProxyTypes.TYPE_HTTP, "192.168.1.10", 8888)!!
        assertEquals(1, dict["HTTPEnable"])
        assertEquals("192.168.1.10", dict["HTTPProxy"])
        assertEquals(8888, dict["HTTPPort"])
        assertEquals(1, dict["HTTPSEnable"])
        assertEquals("192.168.1.10", dict["HTTPSProxy"])
        assertEquals(8888, dict["HTTPSPort"])
    }

    @Test
    fun SOCKS档含SOCKS组键() {
        val dict = proxyDictionaryFor(HProxyTypes.TYPE_SOCKS, "192.168.1.10", 1080)!!
        assertEquals(1, dict["SOCKSEnable"])
        assertEquals("192.168.1.10", dict["SOCKSProxy"])
        assertEquals(1080, dict["SOCKSPort"])
    }

    @Test
    fun 例外表恒含网关回环() {
        for (type in intArrayOf(HProxyTypes.TYPE_HTTP, HProxyTypes.TYPE_SOCKS)) {
            val dict = proxyDictionaryFor(type, "1.2.3.4", 8080)!!
            val exceptions = dict["ExceptionsList"] as? List<*>
            assertTrue(
                exceptions != null && "127.0.0.1" in exceptions && "localhost" in exceptions,
                "type=$type 的例外表必须含回环地址，网关改写流量不得进用户代理",
            )
        }
    }

    @Test
    fun 配置不完整不产出代理键() {
        assertNull(proxyDictionaryFor(HProxyTypes.TYPE_HTTP, "", 8888), "空地址不得注入")
        assertNull(proxyDictionaryFor(HProxyTypes.TYPE_HTTP, "1.2.3.4", 0), "端口越界不得注入")
        assertNull(proxyDictionaryFor(HProxyTypes.TYPE_SOCKS, "1.2.3.4", 70000), "端口越界不得注入")
        assertNull(proxyDictionaryFor(-1, "1.2.3.4", 8080), "未知类型不得注入")
    }
}
