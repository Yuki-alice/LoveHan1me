package lovehan1me.core.domain.source

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import lovehan1me.core.domain.model.GetchuPreview
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.site.getchu.GetchuContentSource
import lovehan1me.site.hanime1.Hanime1ContentSource
import lovehan1me.site.javchu.JavchuContentSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class ContentSourceRegistryTest {
    @Test
    fun routesRequestsBySourceAndCapability() = runTest {
        val additionalSource = object : ReleasePreviewSource {
            override val id = SiteId("local-catalog")
            override fun loadPreview(date: String) =
                flowOf(WebsiteState.Success(GetchuPreview(date, emptyList())))

            override fun loadPreviewDetail(id: String) = error("No detail expected")
        }
        val registry = ContentSourceRegistry(listOf(Hanime1ContentSource, JavchuContentSource, GetchuContentSource, additionalSource))

        assertSame(Hanime1ContentSource, registry.require<HomePageSource>(SiteId.Hanime1))
        assertSame(Hanime1ContentSource, registry.require<VideoSearchSource>(SiteId.Hanime1))
        assertSame(JavchuContentSource, registry.require<HomePageSource>(SiteId.Javchu))
        assertSame(JavchuContentSource, registry.require<VideoSearchSource>(SiteId.Javchu))
        assertSame(JavchuContentSource, registry.require<VideoDetailSource>(SiteId.Javchu))
        assertSame(GetchuContentSource, registry.require<ReleasePreviewSource>(SiteId.Getchu))
        assertNull(registry.find<VideoSearchSource>(SiteId.Getchu))
        val preview = registry.require<ReleasePreviewSource>(additionalSource.id).loadPreview("202612").first()
        assertEquals(WebsiteState.Success(GetchuPreview("202612", emptyList())), preview)
    }

    @Test
    fun refusesDuplicateSourceIds() {
        assertFailsWith<IllegalArgumentException> {
            ContentSourceRegistry(listOf(Hanime1ContentSource, Hanime1ContentSource))
        }
    }
}
