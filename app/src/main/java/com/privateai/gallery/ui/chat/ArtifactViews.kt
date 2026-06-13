package com.privateai.gallery.ui.chat

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.privateai.gallery.ui.theme.KnitTheme

@Composable
fun ArtifactCard(
    type: String,
    title: String,
    content: String,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val html = remember(type, content) { ArtifactParser.wrapForWebView(type, content) }
    val icon = artifactIcon(type)
    val previewHeight = (LocalConfiguration.current.screenHeightDp * 0.40f).dp

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = KnitTheme.colors.surfaceWhite,
        border = BorderStroke(1.dp, KnitTheme.colors.borderDefault),
    ) {
        Column {
            // Title bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(KnitTheme.colors.linen)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(icon, style = KnitTheme.typography.body)
                Spacer(Modifier.size(6.dp))
                Text(
                    title,
                    style = KnitTheme.typography.caption,
                    color = KnitTheme.colors.ink,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "⤢",
                    style = KnitTheme.typography.body,
                    color = KnitTheme.colors.brandPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = onExpand)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }

            // WebView preview — 40% of screen height so it scales across devices
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(previewHeight),
            ) {
                var loading by remember { mutableStateOf(true) }
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setSupportZoom(false)
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            isClickable = false
                            isFocusable = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    loading = false
                                }
                            }
                        }
                    },
                    update = { webView ->
                        webView.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center).size(24.dp),
                        color = KnitTheme.colors.brandPrimary,
                        strokeWidth = 2.dp,
                    )
                }
                // Tap overlay to expand (prevents WebView from consuming click)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onExpand),
                )
            }
        }
    }
}

@Composable
fun ArtifactFullScreenDialog(
    artifact: ArtifactContent,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val html = remember(artifact.type, artifact.content) {
        ArtifactParser.wrapForWebView(artifact.type, artifact.content)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = KnitTheme.colors.backgroundApp,
        ) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                // Top bar
                Surface(
                    color = KnitTheme.colors.surfaceWhite,
                    border = BorderStroke(0.5.dp, KnitTheme.colors.borderDefault),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            artifactIcon(artifact.type),
                            style = KnitTheme.typography.body,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            artifact.title,
                            style = KnitTheme.typography.h3,
                            color = KnitTheme.colors.ink,
                            modifier = Modifier.weight(1f),
                        )
                        // Open in browser
                        Text(
                            "🌐",
                            style = KnitTheme.typography.body,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    val data = "data:text/html;charset=UTF-8,${Uri.encode(html)}"
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(data))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                }
                                .padding(8.dp),
                        )
                        Spacer(Modifier.size(4.dp))
                        Text(
                            "✕",
                            style = KnitTheme.typography.body,
                            color = KnitTheme.colors.smoke,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onDismiss)
                                .padding(8.dp),
                        )
                    }
                }

                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                            }
                        }
                    },
                    update = { webView ->
                        webView.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun artifactIcon(type: String) = when (type) {
    "html" -> "🌐"
    "svg" -> "🎨"
    "javascript", "js" -> "⚡"
    "css" -> "🎨"
    else -> "📄"
}
