package com.meld.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.sign_in
import com.metrolist.shared.ui.components.ChipShelf
import com.metrolist.shared.ui.components.DesktopHorizontalScrollControls
import com.metrolist.shared.ui.components.SectionTitle
import com.metrolist.shared.ui.icons.MetrolistIcons
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.mp.KoinPlatform

/**
 * The platform's window on a plugin's site. It is a browser that keeps the site's own session: the user signs in
 * on the site's pages, and Meld reads neither the password nor the session.
 */
fun interface PluginWindow {
    @Composable
    fun Show(
        url: String,
        onDismiss: () -> Unit,
    )
}

/** The feeds of the plugins that are on, as rows of the home list. */
fun LazyListScope.pluginHomeRows(isWide: Boolean) {
    Plugins.installed.filter { it.enabled }.forEach { plugin ->
        plugin.manifest.feeds.distinctBy { it.url }.forEach { feed ->
            item(key = "plugin_${plugin.source}_${feed.url}", contentType = "plugin_home") { PluginRow(plugin.manifest, feed, isWide) }
        }
    }
}

@Composable
private fun PluginRow(
    plugin: PluginManifest,
    feed: PluginFeed,
    isWide: Boolean,
) {
    val state by remember(feed.url) { PluginFeeds.state(feed.url) }.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(feed.url) { PluginFeeds.load(plugin, feed.url) }
    LaunchedEffect(Unit) { Plugins.update() }

    // A platform that gave no window opens the site in the browser.
    val window = remember { KoinPlatform.getKoinOrNull()?.getOrNull<PluginWindow>() }
    val uriHandler = LocalUriHandler.current
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    val open: (String) -> Unit = { url -> if (window != null) page = url else uriHandler.openUri(url) }
    page?.let { url -> window?.Show(url) { page = null } }

    val player = remember { KoinPlatform.getKoinOrNull()?.getOrNull<PluginPlayer>() }.takeIf { feed.playsFromYouTube }
    var searching by remember { mutableStateOf<String?>(null) }
    val play: (PluginFeedItem) -> Unit = { item ->
        searching = item.id
        scope.launch {
            try {
                val song = findOnYouTube(item, feed)
                // What YouTube does not have can still be heard on the site.
                if (song != null) player?.play(song) else open(item.url)
            } finally {
                searching = null
            }
        }
    }

    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val categories = remember(state.items) { state.items.map { it.category }.filter(String::isNotEmpty).distinct() }
    val chosen = category?.takeIf { it in categories }
    val shown = remember(state.items, chosen) { state.items.filter { chosen == null || it.category == chosen } }
    if (shown.isEmpty() && !state.failed) return

    val margin = if (isWide) 24.dp else 16.dp
    Box(Modifier.fillMaxWidth().padding(bottom = margin), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1400.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.padding(horizontal = margin), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(
                    title = feed.title,
                    label = plugin.name,
                    modifier = Modifier.weight(1f),
                    onClick = { open(feed.page ?: plugin.site) },
                    isWide = isWide,
                )
                plugin.signIn?.let { signIn -> TextButton(onClick = { open(signIn) }) { Text(stringResource(Res.string.sign_in)) } }
            }
            if (shown.isEmpty()) {
                TextButton(onClick = { scope.launch { PluginFeeds.load(plugin, feed.url) } }, modifier = Modifier.padding(horizontal = margin)) {
                    Text(stringResource(Res.string.retry))
                }
                return@Column
            }
            if (categories.size > 1) {
                ChipShelf(
                    options = categories,
                    selectedOption = chosen,
                    onSelectionChange = { category = it },
                    label = { it },
                    contentPadding = PaddingValues(horizontal = margin),
                )
            }
            val rowState = rememberLazyListState()
            LaunchedEffect(chosen) { rowState.scrollToItem(0) }
            DesktopHorizontalScrollControls(rowState) {
                LazyRow(
                    state = rowState,
                    contentPadding = PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(shown, key = { it.id }) { item ->
                        FeedCard(
                            item = item,
                            onPlay = if (player != null && item.category.isNotEmpty()) ({ play(item) }) else null,
                            playEnabled = searching == null,
                            onClick = { open(item.url) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedCard(
    item: PluginFeedItem,
    onPlay: (() -> Unit)?,
    playEnabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.width(240.dp).height(116.dp),
    ) {
        Row(Modifier.padding(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    item.category,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    item.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onPlay != null) {
                IconButton(onClick = onPlay, enabled = playEnabled) {
                    Icon(MetrolistIcons.Default.PlayArrow, contentDescription = stringResource(Res.string.play))
                }
            }
        }
    }
}
