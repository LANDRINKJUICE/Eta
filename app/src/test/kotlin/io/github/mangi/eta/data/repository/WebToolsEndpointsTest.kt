package io.github.mangi.eta.data.repository

import io.github.mangi.eta.agent.site.SiteCapabilities
import io.github.mangi.eta.data.model.CustomEndpoint
import io.github.mangi.eta.data.model.WebToolBackend
import io.github.mangi.eta.data.model.WebToolsCredentials
import io.github.mangi.eta.data.model.WebToolsSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 多份自定义接口的纯逻辑回归。
 *
 * 这些规则坏掉时现象都很隐蔽：接口被覆盖、切回来配置没了、密钥继承别人家的、
 * 删了还能复活。所以每条都单独钉一个断言。
 */
class WebToolsEndpointsTest {
    private val repo = WebToolsSettingsRepository

    @Test
    fun `legacy single config becomes one endpoint and is active`() {
        val settings = WebToolsSettings(
            customSearch = io.github.mangi.eta.data.model.CustomWebSearchConfig(url = "https://a.example.com/s"),
        ).let { repo.normalized(it) }

        val endpoints = repo.endpointsFor(settings, SiteCapabilities.WEB_SEARCH)
        assertEquals(1, endpoints.size)
        assertEquals("legacy-search", endpoints.single().id)
        assertEquals("legacy-search", repo.activeEndpoint(settings, SiteCapabilities.WEB_SEARCH)?.id)
    }

    @Test
    fun `adding a second endpoint keeps the first one`() {
        val settings = WebToolsSettings().withEndpoint("search-1", "第一份", "https://a.example.com/s")
        val next = repo.upsertEndpoint(
            settings,
            CustomEndpoint(capability = SiteCapabilities.WEB_SEARCH, name = "第二份", url = "https://b.example.com/s"),
        )

        val endpoints = repo.endpointsFor(next, SiteCapabilities.WEB_SEARCH)
        assertEquals(2, endpoints.size)
        assertEquals("第一份", endpoints.first { it.id == "search-1" }.name)
        // 加第二份不该偷偷改掉生效项。
        assertEquals("search-1", repo.activeEndpoint(next, SiteCapabilities.WEB_SEARCH)?.id)
        assertEquals("https://a.example.com/s", endpoints.first { it.id == "search-1" }.url)
    }

    @Test
    fun `selecting an endpoint only moves the pointer`() {
        val settings = WebToolsSettings()
            .withEndpoint("search-1", "第一份", "https://a.example.com/s")
            .withEndpoint("search-2", "第二份", "https://b.example.com/s")
            .withSelected(SiteCapabilities.WEB_SEARCH, "search-1")

        val next = repo.selectEndpoint(settings, SiteCapabilities.WEB_SEARCH, "search-2")
        assertEquals("search-2", repo.activeEndpoint(next, SiteCapabilities.WEB_SEARCH)?.id)
        assertEquals(2, next.endpoints.size)
    }

    @Test
    fun `deleting the active endpoint falls back to the first remaining`() {
        val settings = WebToolsSettings()
            .withEndpoint("search-1", "第一份", "https://a.example.com/s")
            .withEndpoint("search-2", "第二份", "https://b.example.com/s")
            .withSelected(SiteCapabilities.WEB_SEARCH, "search-2")

        val next = repo.deleteEndpoint(settings, SiteCapabilities.WEB_SEARCH, "search-2")
        assertEquals("search-1", repo.activeEndpoint(next, SiteCapabilities.WEB_SEARCH)?.id)
    }

    @Test
    fun `deleting the last endpoint goes back to builtin`() {
        val settings = WebToolsSettings(searchBackend = WebToolBackend.CUSTOM)
            .withEndpoint("search-1", "唯一一份", "https://a.example.com/s")
            .withSelected(SiteCapabilities.WEB_SEARCH, "search-1")

        val next = repo.deleteEndpoint(settings, SiteCapabilities.WEB_SEARCH, "search-1")
        assertNull(repo.activeEndpoint(next, SiteCapabilities.WEB_SEARCH))
        assertEquals(WebToolBackend.BUILTIN, next.searchBackend)
    }

    @Test
    fun `endpoint key is its own and never inherited from another vendor`() {
        val credentials = WebToolsCredentials(customSearchApiKey = "old-vendor-key")
        val fresh = CustomEndpoint(id = "search-9", capability = SiteCapabilities.WEB_SEARCH)

        // 新建接口没自己的 key 就是没有，不能拿老配置那把去打别家接口。
        assertEquals("", repo.endpointApiKey(credentials, fresh))
        assertEquals("old-vendor-key", repo.endpointApiKey(credentials, legacySearch()))
    }

    @Test
    fun `clearing the legacy key also clears the old field`() {
        val cleared = repo.withEndpointApiKey(
            WebToolsCredentials(customSearchApiKey = "old-vendor-key"),
            endpointId = "legacy-search",
            capability = SiteCapabilities.WEB_SEARCH,
            key = "",
        )
        assertEquals("", cleared.customSearchApiKey)
        assertTrue(cleared.endpointApiKeys.isEmpty())
    }

    /**
     * 新建一种能力的接口时，不能把别家能力的 legacy-* 认成自己的。
     *
     * 真实的「认领新接口」靠"id 不在本能力旧集合里"判断；如果扫描的是全部端点，
     * 就会认走 legacy-search，再拿它去 selectEndpoint(fetch_url) 直接抛
     * 「能力 fetch_url 没有端点 legacy-search」。这条把该场景钉死。
     */
    @Test
    fun `adding a fetch endpoint never borrows the search legacy id`() {
        val settings = WebToolsSettings(
            customSearch = io.github.mangi.eta.data.model.CustomWebSearchConfig(url = "https://s.example.com/"),
        ).let { repo.normalized(it) }
        val fetchBefore = repo.endpointsFor(settings, SiteCapabilities.FETCH_URL).map { it.id }.toSet()

        val next = repo.upsertEndpoint(
            settings,
            CustomEndpoint(capability = SiteCapabilities.FETCH_URL, name = "读取", url = "https://f.example.com/"),
        )

        val added = next.endpoints.firstOrNull {
            it.capability == SiteCapabilities.FETCH_URL && it.id !in fetchBefore
        }
        assertTrue("新建的读取接口没有被写进列表", added != null)
        assertTrue("新建的 id 不能是别家能力的 legacy id", added!!.id != "legacy-search")
        // 认回来之后必须能在本能力里选中，否则工具侧那句 selectEndpoint 就会炸。
        val selected = repo.selectEndpoint(next, SiteCapabilities.FETCH_URL, added.id)
        assertEquals(added.id, repo.activeEndpoint(selected, SiteCapabilities.FETCH_URL)?.id)
        // 搜索那份还在，且指针没被改。
        assertEquals("legacy-search", repo.activeEndpoint(selected, SiteCapabilities.WEB_SEARCH)?.id)
    }

    private fun legacySearch() = CustomEndpoint(id = "legacy-search", capability = SiteCapabilities.WEB_SEARCH)

    private fun WebToolsSettings.withEndpoint(id: String, name: String, url: String): WebToolsSettings =
        copy(
            endpoints = endpoints + CustomEndpoint(
                id = id,
                name = name,
                capability = SiteCapabilities.WEB_SEARCH,
                url = url,
            ),
        )

    private fun WebToolsSettings.withSelected(capability: String, id: String): WebToolsSettings =
        repo.selectEndpoint(this, capability, id)
}
