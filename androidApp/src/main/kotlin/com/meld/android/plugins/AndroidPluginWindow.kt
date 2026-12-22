@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.meld.android.plugins

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.metrolist.android.playlistimport.ProviderLoginWindow
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

/** The site in a browser of the app's own. Its session stays in the WebView's store until the user signs out on the site. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AndroidPluginWindow(
    url: String,
    onDismiss: () -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var address by remember { mutableStateOf(url) }
    ProviderLoginWindow(onDismissRequest = onDismiss) {
        Scaffold(
            topBar = {
                TopAppBar(
                    // The page can lead to another site: whoever types a password sees which one it is.
                    title = { Text(Uri.parse(address).host.orEmpty()) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes()) {
                            Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.close))
                        }
                    },
                )
            },
        ) { padding ->
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
                factory = { context ->
                    WebView(context).apply {
                        webView = this
                        CookieManager.getInstance().setAcceptCookie(true)
                        // Cloudflare's captcha, which sites put before a sign-in, runs in a frame of its own site.
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient =
                            object : WebViewClient() {
                                // A sign-in can pass through another site's page, but never leaves https. Frames are left alone:
                                // the captcha needs its about:blank and about:srcdoc ones.
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): Boolean = request.isForMainFrame && request.url.scheme != "https"

                                override fun doUpdateVisitedHistory(
                                    view: WebView,
                                    url: String?,
                                    isReload: Boolean,
                                ) {
                                    if (url != null) address = url
                                }
                            }
                        webChromeClient = WebChromeClient()
                        loadUrl(url)
                    }
                },
                onRelease = {
                    CookieManager.getInstance().flush()
                    it.stopLoading()
                    it.destroy()
                },
            )
        }
        BackHandler {
            val view = webView
            if (view?.canGoBack() == true) view.goBack() else onDismiss()
        }
    }
}
