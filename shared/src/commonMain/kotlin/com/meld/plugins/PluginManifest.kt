package com.meld.plugins

import io.ktor.http.Url
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The version of the format this app reads; a plugin written for a newer one is refused. */
private const val FORMAT = 1
private const val MAX_FEEDS = 5
private const val MAX_NAME = 60
private const val MAX_DESCRIPTION = 200

internal val pluginJson = Json { ignoreUnknownKeys = true }

/**
 * What a plugin's `meld-plugin.json` says. It is data and nothing in it is run: a plugin names one website, feeds of
 * that site to show on Home, and the pages to open. Every address has to be on that one site.
 */
@Serializable
internal data class PluginManifest(
    @SerialName("meldPlugin") val format: Int,
    val name: String,
    val site: String,
    val description: String = "",
    /** The page the site is signed in to on. Without it no "Sign in" is shown. */
    val signIn: String? = null,
    val feeds: List<PluginFeed> = emptyList(),
) {
    /** The site as the user is told it, and what every address is held to. */
    val host: String get() = httpsHost(site).orEmpty().removePrefix("www.")

    fun owns(url: String): Boolean = httpsHost(url)?.let { it == host || it.endsWith(".$host") } == true
}

/**
 * An RSS feed shown as a row of Home. [page] is what the row's title opens. With [play] set to `youtube` its items
 * are songs, by the artist in their category, that Meld can look for on YouTube. [album] is which part of an item's
 * description names the album, counted from 0 between the " · ".
 */
@Serializable
internal data class PluginFeed(
    val title: String,
    val url: String,
    val page: String? = null,
    val play: String? = null,
    val album: Int? = null,
) {
    val playsFromYouTube: Boolean get() = play == "youtube"
}

/** A plugin the user added. [source] is its repository, `owner/name`, and [ref] the branch or tag it is read from. */
@Serializable
internal data class InstalledPlugin(
    val source: String,
    val manifest: PluginManifest,
    val enabled: Boolean = true,
    val ref: String = "HEAD",
) {
    /**
     * This plugin with the manifest its repository has now. The user agreed to one site: a manifest for another is not
     * taken, and the plugin stays as it is until it is added again.
     */
    fun updatedTo(latest: PluginManifest): InstalledPlugin = if (latest.host == manifest.host) copy(manifest = latest) else this
}

/** The host of an https address on a public name, or null: no other port, no sign-in in the address, no IP or local name. */
internal fun httpsHost(url: String): String? {
    if (!url.startsWith("https://")) return null
    val parsed = runCatching { Url(url) }.getOrNull() ?: return null
    if (parsed.port != 443 || parsed.user != null || parsed.password != null) return null
    val host = parsed.host.lowercase()
    val labels = host.split('.')
    val valid = labels.size >= 2 && labels.all { label -> label.isNotEmpty() && label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } }
    return host.takeIf { valid && labels.last().any { it in 'a'..'z' } && labels.last() !in setOf("local", "localhost", "internal", "lan") }
}

/** Reads a manifest, or null when it is not one this app can use safely. */
internal fun parsePluginManifest(text: String): PluginManifest? {
    val manifest = runCatching { pluginJson.decodeFromString<PluginManifest>(text) }.getOrNull() ?: return null
    val addresses = listOfNotNull(manifest.site, manifest.signIn) + manifest.feeds.flatMap { listOfNotNull(it.url, it.page) }
    return manifest.takeIf {
        it.format == FORMAT && it.name.isNotBlank() && it.name.length <= MAX_NAME && it.description.length <= MAX_DESCRIPTION &&
            it.feeds.size <= MAX_FEEDS && it.feeds.all { feed -> feed.title.isNotBlank() && feed.title.length <= MAX_NAME } &&
            it.host.isNotEmpty() && addresses.all(it::owns)
    }
}

/** A repository on GitHub, at [ref]: a branch or tag the link named, else the default branch. */
internal data class PluginLink(
    val source: String,
    val ref: String,
) {
    val manifestUrl: String get() = "https://raw.githubusercontent.com/$source/$ref/meld-plugin.json"
}

private val githubLink =
    Regex("""(?:https?://)?(?:www\.)?github\.com/([A-Za-z0-9-]{1,39})/([A-Za-z0-9._-]{1,100})(?:/tree/([A-Za-z0-9._/-]{1,200}))?/?(?:[?#].*)?""")

/** The repository a pasted link points to, or null when it is not a link to a GitHub repository. */
internal fun parsePluginLink(link: String): PluginLink? {
    val (owner, name, ref) = githubLink.matchEntire(link.trim())?.destructured ?: return null
    val repository = name.removeSuffix(".git")
    val branch = ref.trim('/')
    if (repository.isEmpty() || repository.all { it == '.' } || branch.split('/').any { it == "." || it == ".." }) return null
    return PluginLink("$owner/$repository", branch.ifEmpty { "HEAD" })
}
