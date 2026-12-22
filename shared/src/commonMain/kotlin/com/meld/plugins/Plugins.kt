package com.meld.plugins

import com.metrolist.shared.api.lyrics.parseXml
import com.metrolist.shared.network.bodyAsTextLimited
import com.metrolist.shared.network.createHttpClient
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.logging.YtLogger
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeSource

private const val MAX_MANIFEST_BYTES = 64 * 1024
private const val MAX_FEED_BYTES = 1024 * 1024
private const val MAX_FEED_ITEMS = 100
private val feedAge = 1.hours
private val updateAge = 1.hours

private val http by lazy { createHttpClient() }

private suspend fun fetch(
    url: String,
    maxBytes: Int,
): String {
    val response = http.get(url)
    check(response.status.isSuccess()) { "HTTP ${response.status.value}" }
    return checkNotNull(response.bodyAsTextLimited(maxBytes)) { "The answer is too large" }
}

/** The plugins the user added, kept in the settings, so a backup carries them. */
internal object Plugins {
    /** Read from Compose, this follows every change. */
    val installed: List<InstalledPlugin>
        get() = runCatching { pluginJson.decodeFromString<List<InstalledPlugin>>(Settings.shared.meldPlugins) }.getOrDefault(emptyList())

    /** Reads the plugin a GitHub link points to, without adding it; null when there is none that can be used. */
    suspend fun find(link: String): InstalledPlugin? {
        val repository = parsePluginLink(link) ?: return null
        return try {
            parsePluginManifest(fetch(repository.manifestUrl, MAX_MANIFEST_BYTES))?.let { InstalledPlugin(repository.source, it, ref = repository.ref) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            YtLogger.d("MeldPlugins", "The plugin did not load: ${e.message}")
            null
        }
    }

    private val updating = Mutex()
    private var updatedAt: TimeSource.Monotonic.ValueTimeMark? = null

    /** Brings every plugin to what its repository has now: at most once an hour, unless [now] is asked for. */
    suspend fun update(now: Boolean = false) {
        updating.withLock {
            if (!now && updatedAt?.let { it.elapsedNow() < updateAge } == true) return
            updatedAt = TimeSource.Monotonic.markNow()
            installed.forEach { plugin ->
                try {
                    val text = fetch(PluginLink(plugin.source, plugin.ref).manifestUrl, MAX_MANIFEST_BYTES)
                    val latest = parsePluginManifest(text) ?: return@forEach
                    // Read again: the user may have changed the list while this was being fetched.
                    val current = installed
                    val updated = current.map { if (it.source == plugin.source) it.updatedTo(latest) else it }
                    if (updated != current) save(updated)
                } catch (e: CancellationException) {
                    updatedAt = null
                    throw e
                } catch (e: Exception) {
                    YtLogger.d("MeldPlugins", "A plugin could not be checked for an update: ${e.message}")
                }
            }
        }
    }

    /** Adds [plugin]; one from the same repository is replaced. */
    fun add(plugin: InstalledPlugin) = save(installed.filterNot { it.source.equals(plugin.source, ignoreCase = true) } + plugin)

    fun remove(source: String) = save(installed.filterNot { it.source == source })

    fun setEnabled(
        source: String,
        enabled: Boolean,
    ) = save(installed.map { if (it.source == source) it.copy(enabled = enabled) else it })

    private fun save(plugins: List<InstalledPlugin>) {
        Settings.shared.meldPlugins = pluginJson.encodeToString(plugins)
    }
}

internal data class PluginFeedItem(
    val id: String,
    val title: String,
    val category: String,
    val detail: String,
    val url: String,
)

/** The items of an RSS feed. One that is incomplete, or links to a page [owns] does not take, is left out. */
internal fun parsePluginFeed(
    xml: String,
    owns: (String) -> Boolean,
): List<PluginFeedItem> =
    parseXml(xml)
        .children
        .filter { it.tagName == "channel" }
        .flatMap { it.children }
        .filter { it.tagName == "item" }
        .mapNotNull { item ->
            fun text(tag: String) = item.children.firstOrNull { it.tagName == tag }?.textContent?.trim().orEmpty()
            val category = text("category")
            // A feed whose category is the artist repeats it before the title.
            val title = text("title").removePrefix("$category — ")
            val url = text("link")
            if (title.isEmpty() || !owns(url)) return@mapNotNull null
            PluginFeedItem(id = text("guid").ifEmpty { "$url#$title" }, title = title, category = category, detail = text("description"), url = url)
        }.distinctBy { it.id }
        .take(MAX_FEED_ITEMS)

internal data class PluginFeedState(
    val items: List<PluginFeedItem> = emptyList(),
    val failed: Boolean = false,
)

/** The feeds of the plugins, each read at most once an hour. */
internal object PluginFeeds {
    private class Entry {
        val state = MutableStateFlow(PluginFeedState())
        val loading = Mutex()
        var loadedAt: TimeSource.Monotonic.ValueTimeMark? = null
    }

    // Only asked for while composing, on the main thread.
    private val entries = mutableMapOf<String, Entry>()

    private fun entry(url: String) = entries.getOrPut(url) { Entry() }

    fun state(url: String): StateFlow<PluginFeedState> = entry(url).state.asStateFlow()

    suspend fun load(
        manifest: PluginManifest,
        url: String,
    ) {
        val entry = entry(url)
        entry.loading.withLock {
            if (entry.loadedAt?.let { it.elapsedNow() < feedAge } == true) return
            try {
                entry.state.value = PluginFeedState(parsePluginFeed(fetch(url, MAX_FEED_BYTES), manifest::owns))
                entry.loadedAt = TimeSource.Monotonic.markNow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                YtLogger.d("MeldPlugins", "A feed did not load: ${e.message}")
                entry.state.value = entry.state.value.copy(failed = true)
            }
        }
    }
}
