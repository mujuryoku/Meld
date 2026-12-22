@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.meld.desktop.plugins

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.desktop.spotifyimport.ProviderLoginWindow
import com.metrolist.desktop.ui.components.WebViewAvailabilityLoading
import com.metrolist.desktop.ui.components.WebViewUnavailableContent
import com.metrolist.desktop.ui.components.rememberLinuxWebKitAvailable
import com.metrolist.desktop.utils.prepareAppOwnedDirectory
import com.metrolist.desktop.utils.prepareDesktopWebViewDataDirectory
import com.metrolist.desktop.web.rememberDesktopBrowser
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.utils.OsUtil
import io.ktor.http.Url
import org.jetbrains.compose.resources.stringResource
import java.io.File

@Composable
internal fun DesktopPluginWindow(
    url: String,
    onDismiss: () -> Unit,
) {
    val site = remember(url) { Url(url).host.lowercase() }
    ProviderLoginWindow(site, onDismiss) {
        val webKitAvailable = rememberLinuxWebKitAvailable(waylandHostSupported = true)
        when {
            OsUtil.isWindows || OsUtil.isMac || webKitAvailable == true -> PluginBrowser(url, site, onDismiss)
            webKitAvailable == null -> WebViewAvailabilityLoading()
            else -> WebViewUnavailableContent(title = site, onDismissRequest = onDismiss)
        }
    }
}

@Composable
private fun PluginBrowser(
    url: String,
    site: String,
    onDismiss: () -> Unit,
) {
    val profile = remember(site) { runCatching { siteProfile(site) } }
    Column(Modifier.fillMaxSize()) {
        val directory = profile.getOrNull()
        if (directory == null) {
            Text(
                profile.exceptionOrNull()?.message.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f).padding(24.dp),
            )
        } else {
            val browser =
                rememberDesktopBrowser(
                    initialUrl = url,
                    dataDirectory = directory,
                    allowNavigation = { it.startsWith("https://") || it.startsWith("about:") },
                )
            if (browser.isLoading) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            browser.Content(Modifier.fillMaxWidth().weight(1f))
            // The page can lead to another site: whoever types a password sees which one it is.
            Text(
                browser.currentUrl?.let { runCatching { Url(it).host }.getOrNull() } ?: site,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        TextButton(
            onClick = onDismiss,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.align(Alignment.End).padding(horizontal = 20.dp, vertical = 8.dp),
        ) { Text(stringResource(Res.string.close)) }
    }
}

/** A browser profile for each site, so none shares one with another plugin or the sign-ins to YouTube Music and Spotify. */
private fun siteProfile(site: String): File {
    val shared = prepareDesktopWebViewDataDirectory()
    return File(shared.parentFile, "${shared.name}-Plugin-${site.removePrefix("www.")}").also { prepareAppOwnedDirectory(it, shared.parentFile) }
}
