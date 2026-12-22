package com.meld.plugins

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PluginsTest {
    private fun manifest(
        site: String = "https://www.example.com/",
        feed: String = "https://www.example.com/feed.xml",
        format: Int = 1,
    ) = """{"meldPlugin":$format,"name":"Example","site":"$site","feeds":[{"title":"New","url":"$feed"}],"later":true}"""

    @Test
    fun readsGitHubLinksOnly() {
        assertEquals("https://raw.githubusercontent.com/some-one/a.plugin/HEAD/meld-plugin.json", parsePluginLink(" https://github.com/some-one/a.plugin.git ")?.manifestUrl)
        assertEquals("https://raw.githubusercontent.com/o/r/feat/x/meld-plugin.json", parsePluginLink("github.com/o/r/tree/feat/x/")?.manifestUrl)
        assertEquals("o/r", parsePluginLink("https://github.com/o/r?tab=readme")?.source)
        listOf("", "https://github.com/o", "https://github.com.evil.com/o/r", "https://evil.com/github.com/o/r", "https://github.com/o/..", "https://github.com/o/r/tree/../../x/y").forEach {
            assertNull(parsePluginLink(it), it)
        }
    }

    @Test
    fun holdsAPluginToItsOneSite() {
        assertEquals("example.com", assertNotNull(parsePluginManifest(manifest())).host)
        assertNotNull(parsePluginManifest(manifest(feed = "https://api.example.com/feed.xml")))
        assertNull(parsePluginManifest(manifest(feed = "https://example.com.evil.com/feed.xml")))
        assertNull(parsePluginManifest(manifest(feed = "https://notexample.com/feed.xml")))
        assertNull(parsePluginManifest(manifest(feed = "http://www.example.com/feed.xml")))
        assertNull(parsePluginManifest(manifest(format = 2)))
        assertNull(parsePluginManifest("not json"))
        listOf("https://192.168.1.1/", "https://localhost/", "https://router.lan/", "https://user@example.com/", "https://example.com:8443/", "javascript:alert(1)").forEach {
            assertNull(parsePluginManifest(manifest(site = it, feed = it)), it)
        }
    }

    @Test
    fun readsAFeedAndDropsItemsOfOtherSites() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:atom="http://www.w3.org/2005/Atom">
            <channel>
            <title>New</title>
            <atom:link href="https://www.example.com/feed.xml" rel="self"/>
            <item>
            <title>Artist — U &amp; I [V1]</title>
            <link>https://www.example.com/a</link>
            <guid isPermaLink="false">1</guid>
            <category>Artist</category>
            <description>CD Quality</description>
            </item>
            <item>
            <title>Artist — Elsewhere</title>
            <link>https://evil.com/</link>
            <guid isPermaLink="false">2</guid>
            </item>
            </channel>
            </rss>
            """.trimIndent()

        assertEquals(
            listOf(PluginFeedItem(id = "1", title = "U & I [V1]", category = "Artist", detail = "CD Quality", url = "https://www.example.com/a")),
            parsePluginFeed(xml, assertNotNull(parsePluginManifest(manifest()))::owns),
        )
    }
}
