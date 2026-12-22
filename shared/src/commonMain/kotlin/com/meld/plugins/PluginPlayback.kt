package com.meld.plugins

import com.meld.spotify.match.MatchQuery
import com.meld.spotify.match.SearchScope
import com.meld.spotify.match.TrackMatcher
import com.meld.spotify.match.buildSearchPlan
import com.meld.spotify.match.toMatchCandidate
import com.meld.spotify.playback.asOwnRequest
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException

/** The platform's player, for a song a plugin's feed names. */
fun interface PluginPlayer {
    fun play(song: SongItem)
}

/** The version a tracker puts behind a title, and the star of a song with no known name: YouTube has neither. */
private val trackerMarks = Regex("""\s*(\[V[^\]]*]|\*)""", RegexOption.IGNORE_CASE)

internal fun PluginFeedItem.toMatchQuery() =
    MatchQuery(title = title.replace(trackerMarks, "").trim().ifEmpty { title }, artists = listOf(category).filter(String::isNotEmpty))

/** [song] shown as the feed describes it: its title, its artist, and its album where the plugin says which part that is. */
internal fun PluginFeedItem.describe(
    song: SongItem,
    feed: PluginFeed,
): SongItem {
    val album = feed.album?.let { detail.split(" · ").getOrNull(it) }?.trim()?.takeIf(String::isNotEmpty)
    return song.copy(
        title = title,
        artists = if (category.isEmpty()) song.artists else listOf(ArtistTiny(id = null, name = category)),
        album = album?.let { AlbumTiny(id = null, name = it) } ?: song.album,
    )
}

/** The YouTube song for [item], described as the feed does, or null when YouTube has no match or cannot be asked. */
internal suspend fun findOnYouTube(
    item: PluginFeedItem,
    feed: PluginFeed,
): SongItem? {
    val query = item.toMatchQuery()
    // A title alone would match any song of that name.
    if (query.artists.isEmpty()) return null
    return try {
        buildSearchPlan(query, includeIsrc = false).firstNotNullOfOrNull { step ->
            val filter = if (step.scope == SearchScope.SONGS) SearchFilter.SONG else SearchFilter.VIDEO
            val songs =
                asOwnRequest { GlobalYouTubeRepository.instance.searchFiltered(step.text, filter, allowOfflineFallback = false) }
                    .items
                    .filterIsInstance<SongItem>()
                    .filterNot { it.isUnavailable }
            val best = TrackMatcher.best(query, songs.map { it.toMatchCandidate() })
            best?.let { found -> item.describe(songs.first { it.id == found.candidate.id }, feed) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        YtLogger.d("MeldPlugins", "A song could not be looked up: ${e::class.simpleName}")
        null
    }
}
