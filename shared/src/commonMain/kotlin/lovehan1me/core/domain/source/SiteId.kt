package lovehan1me.core.domain.source

import kotlinx.serialization.Serializable
import kotlin.jvm.JvmInline

/** 稳定的数据源标识。镜像地址变化时标识保持不变。 */
@Serializable
@JvmInline
value class SiteId(val value: String) {
    companion object {
        val Hanime1 = SiteId("hanime1")
        val Javchu = SiteId("javchu")
        val Getchu = SiteId("getchu")
    }
}
