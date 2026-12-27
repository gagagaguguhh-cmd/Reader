package com.example.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.data.remote.CloudflareChallenge
import com.example.data.remote.CloudflareSessionManager
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CloudflareSolverSheet(
    challenge: CloudflareChallenge,
    sessionManager: CloudflareSessionManager
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var statusText by remember { mutableStateOf(challenge.reason) }
    var alreadyCaptured by remember { mutableStateOf(false) }

    fun captureAndComplete(url: String?, ua: String?) {
        if (alreadyCaptured) return
        val cm = CookieManager.getInstance()
        cm.flush()
        val hostUrl = "https://${challenge.host}/"
        val siteCookie = cm.getCookie(hostUrl).orEmpty()
        val pageCookie = if (!url.isNullOrBlank()) cm.getCookie(url).orEmpty() else ""
        val combined = listOf(siteCookie, pageCookie)
            .filter { it.isNotBlank() }
            .flatMap { it.split(";") }
            .map { it.trim() }
            .distinct()
            .joinToString("; ")
        alreadyCaptured = true
        scope.launch {
            sessionManager.completeChallenge(challenge.host, combined, ua.orEmpty())
        }
    }

    DisposableEffect(challenge.host) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { sessionManager.dismissChallenge(challenge.host) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cf_solver_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${challenge.host} • $statusText",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { webViewRef?.reload() },
                    modifier = Modifier.testTag("cf_reload_button")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Muat ulang")
                }
                IconButton(
                    onClick = { sessionManager.dismissChallenge(challenge.host) },
                    modifier = Modifier.testTag("cf_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Tutup")
                }
            }

            Text(
                text = stringResource(R.string.cf_solver_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .padding(horizontal = 12.dp)
                    .clip(RoundedCornerShape(14.dp)),
                color = MaterialTheme.colorScheme.surfaceContainerLowest
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.userAgentString = CloudflareSessionManager.cleanWebViewUserAgent(
                                settings.userAgentString
                            )

                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = false

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                    if (isUserGesture && view != null) {
                                        transport.webView = view
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                    return false
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val cm = CookieManager.getInstance()
                                    cm.flush()
                                    val title = view?.title.orEmpty().lowercase()
                                    val pageCookie = cm.getCookie(url ?: challenge.targetUrl).orEmpty()
                                    val rootCookie = cm.getCookie("https://${challenge.host}/").orEmpty()
                                    val hasClearance = pageCookie.contains("cf_clearance=") || rootCookie.contains("cf_clearance=")

                                    view?.evaluateJavascript(
                                        "(document.body && document.body.innerText ? document.body.innerText.slice(0, 600) : '')"
                                    ) { rawBody ->
                                        val bodySample = rawBody.orEmpty()
                                        val isHardBlocked = CloudflareSessionManager.looksLikeHardWafBlock(bodySample) ||
                                            CloudflareSessionManager.looksLikeHardWafBlock(title)
                                        val stillChallenge = !isHardBlocked && (
                                            title.contains("just a moment") ||
                                                title.contains("attention required") ||
                                                bodySample.lowercase().contains("verify you are human")
                                            )

                                        when {
                                            isHardBlocked -> {
                                                statusText = "Diblokir WAF (${challenge.host}) — coba ulang atau ganti jaringan."
                                            }
                                            hasClearance && !stillChallenge -> {
                                                statusText = "Cookie cf_clearance tertangkap! Melanjutkan…"
                                                captureAndComplete(url, view.settings?.userAgentString)
                                            }
                                            stillChallenge -> {
                                                statusText = "Menunggu verifikasi keamanan selesai…"
                                            }
                                            url?.startsWith("http") == true -> {
                                                statusText = "Halaman termuat — tekan Lanjutkan bila sudah lolos."
                                            }
                                        }
                                    }
                                }
                            }

                            webViewRef = this
                            if (CloudflareSessionManager.isVoratoonHost(challenge.host)) {
                                loadUrl(challenge.targetUrl, mapOf("Referer" to "https://voratoon.co/"))
                            } else {
                                loadUrl(challenge.targetUrl)
                            }
                        }
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        captureAndComplete(
                            url = webViewRef?.url ?: challenge.targetUrl,
                            ua = webViewRef?.settings?.userAgentString
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cf_done_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.cf_solver_done))
                }
            }
        }
    }
}
