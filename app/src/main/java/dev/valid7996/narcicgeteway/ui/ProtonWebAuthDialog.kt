package dev.valid7996.narcicgeteway.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.util.Base64
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.proton.PROTON_ACCENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.coroutines.resume

private val PROTON_VERSION_REGEX = Regex("""^\d+(\.\d+){1,3}$""")
private val PROTON_SIGN_IN_STEPS = listOf("login", "signup", "reset", "forgot", "authorize", "verify", "recovery")

private const val PROTON_TOKEN_PLACEHOLDER = "__NRG_PROTON_TOKEN__"

private const val PROTON_CAPTURE_JS = """(function(){
if(window.__nrgProton)return;window.__nrgProton=1;
var last='';
function send(t,n){try{if(t&&t.indexOf('[Interface]')>=0&&t.indexOf('[Peer]')>=0&&t.length<20000&&window.NrgProtonBridge){window.NrgProtonBridge.onConf('__NRG_PROTON_TOKEN__',t,n||last||'');}}catch(e){}}
var oc=URL.createObjectURL;
URL.createObjectURL=function(b){
try{if(b&&b.size<20000&&typeof FileReader!=='undefined'){var r=new FileReader();r.onload=function(){send(String(r.result),'');};r.readAsText(b);}}catch(e){}
return oc.apply(this,arguments);};
function note(a){try{if(a&&a.download)last=a.download;}catch(e){}}
var ac=HTMLAnchorElement.prototype.click;
HTMLAnchorElement.prototype.click=function(){note(this);return ac.apply(this,arguments);};
var ad=EventTarget.prototype.dispatchEvent;
EventTarget.prototype.dispatchEvent=function(e){note(this);return ad.call(this,e);};
})();"""

private const val PROTON_PAGE_UID_JS = """(function(){try{var best=null,at=-1;
for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(!/^ps-\d+$/.test(k))continue;
var o=JSON.parse(localStorage.getItem(k)||'{}');var t=o.persistedAt||0;if(o.UID&&t>=at){best=o.UID;at=t;}}
return best||'';}catch(e){return '';}})()"""

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun ProtonWebAuthDialog() {
    val open by ProtonRuntime.browserAuthOpen.collectAsStateWithLifecycle()
    if (!open) return

    val platform = LocalPlatform.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vpnStatus by VpnManager.status.collectAsStateWithLifecycle()
    val activeSocksPort = VpnManager.activeSocksPort?.takeIf { it in 1024..65535 }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var progress by remember { mutableIntStateOf(0) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var busySync by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(ProtonBuiltInServers.SIGN_IN_URL) }
    var appliedSocksPort by remember { mutableStateOf<Int?>(null) }
    var proxyInitialized by remember { mutableStateOf(false) }
    var autoAttempted by remember { mutableStateOf(false) }
    val bridgeToken = remember { UUID.randomUUID().toString() }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                runCatching {
                    ProxyController.getInstance().clearProxyOverride(
                        ContextCompat.getMainExecutor(context),
                    ) {}
                }
            }
            webViewRef?.let { w ->
                runCatching {
                    w.stopLoading()
                    w.destroy()
                }
            }
            webViewRef = null
        }
    }

    LaunchedEffect(open, vpnStatus.state, vpnStatus.sessionId, activeSocksPort, proxyInitialized) {
        if (!open || !proxyInitialized) return@LaunchedEffect
        val w = webViewRef ?: return@LaunchedEffect
        if (activeSocksPort != appliedSocksPort) {
            applyProtonWebViewProxy(context, activeSocksPort) {
                appliedSocksPort = activeSocksPort
                if (errorBanner != null || activeSocksPort != null) {
                    errorBanner = null
                    val target = w.url?.takeIf { it.startsWith("http") } ?: currentUrl
                    w.loadUrl(target)
                }
            }
        }
    }

    suspend fun runCookieTake(view: WebView, closeOnSuccess: Boolean) {
        if (busySync) return
        val take = ProtonRuntime.takeFromCookiesAction ?: return
        val cm = CookieManager.getInstance()
        val combined = listOfNotNull(
            cm.getCookie("https://account.protonvpn.com"),
            cm.getCookie("https://account.proton.me"),
            cm.getCookie("https://protonvpn.com"),
        ).flatMap { it.split(';') }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("; ")
        if (!combined.contains("AUTH-")) {
            errorBanner = "ابتدا وارد حساب Proton شوید تا نشست فعال شود"
            return
        }
        busySync = true
        errorBanner = null
        try {
            val uid = readWebUid(view)
            val appVer = readWebSentryVersion(view).ifBlank { "5.0.421.0" }
            val ua = view.settings.userAgentString.orEmpty().ifBlank { "Mozilla/5.0" }
            take(uid, combined, appVer, ua)
                .onSuccess { out ->
                    statusBanner = out.messageFa
                    platform.toast(out.messageFa)
                    if (closeOnSuccess) {
                        delay(500)
                        ProtonRuntime.closeBrowserAuth()
                    }
                }
                .onFailure { err ->
                    errorBanner = err.message ?: "خطا در دریافت سرورهای Proton"
                }
        } finally {
            busySync = false
        }
    }

    LaunchedEffect(open, progress) {
        if (!open || autoAttempted || busySync || progress < 100) return@LaunchedEffect
        delay(1800)
        val w = webViewRef ?: return@LaunchedEffect
        val currentUrl = w.url.orEmpty()
        val path = runCatching { Uri.parse(currentUrl).path.orEmpty().lowercase() }.getOrDefault("")
        val cm = CookieManager.getInstance()
        val hasAuth = (cm.getCookie("https://account.protonvpn.com").orEmpty() +
            cm.getCookie("https://account.proton.me").orEmpty()).contains("AUTH-")
        if (hasAuth && PROTON_SIGN_IN_STEPS.none { path.contains(it) }) {
            autoAttempted = true
            runCookieTake(w, closeOnSuccess = true)
        }
    }

    Dialog(
        onDismissRequest = { ProtonRuntime.closeBrowserAuth() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.90f)
                .imePadding(),
            shape = RoundedCornerShape(16.dp),
            color = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "ورود / ساخت حساب Proton VPN",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (activeSocksPort != null) {
                        Text(
                            text = "مسیر VPN فعال",
                            fontSize = 11.sp,
                            color = Color(0xFF10B981),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Text(
                    text = statusBanner
                        ?: errorBanner
                        ?: "وارد حساب Proton شوید؛ اپ سرورهای رایگان WireGuard + Stealth را خودکار یا از روی دانلود .conf دریافت می‌کند.",
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        statusBanner != null -> Color(0xFF10B981)
                        errorBanner != null -> Color(0xFFEF4444)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val btnPad = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                    OutlinedButton(
                        onClick = {
                            errorBanner = null
                            currentUrl = ProtonBuiltInServers.SIGN_IN_URL
                            webViewRef?.loadUrl(ProtonBuiltInServers.SIGN_IN_URL)
                        },
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ورود", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            errorBanner = null
                            currentUrl = ProtonBuiltInServers.SIGN_UP_URL
                            webViewRef?.loadUrl(ProtonBuiltInServers.SIGN_UP_URL)
                        },
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ثبت‌نام", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            errorBanner = null
                            val w = webViewRef ?: return@OutlinedButton
                            applyProtonWebViewProxy(context, activeSocksPort) {
                                appliedSocksPort = activeSocksPort
                                if (w.url.isNullOrBlank() || w.url == "about:blank") {
                                    w.loadUrl(currentUrl)
                                } else {
                                    w.reload()
                                }
                            }
                        },
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("تلاش مجدد", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val openTarget = currentUrl.takeIf { it.startsWith("http") }
                                ?: ProtonBuiltInServers.SIGN_IN_URL
                            platform.openUri(openTarget)
                        },
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("مرورگر", fontSize = 11.sp, maxLines = 1)
                    }
                }
                if (progress in 1..99 || busySync) {
                    LinearProgressIndicator(
                        color = PROTON_ACCENT,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                setBackgroundColor(android.graphics.Color.WHITE)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = true
                                settings.loadsImagesAutomatically = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.javaScriptCanOpenWindowsAutomatically = true
                                settings.setSupportMultipleWindows(true)
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.userAgentString = WebSettings.getDefaultUserAgent(ctx)
                                    .replace("; wv", "")
                                    .replace(" Version/4.0", "")
                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                val jsHook = PROTON_CAPTURE_JS.replace(PROTON_TOKEN_PLACEHOLDER, bridgeToken)
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onConf(token: String, confText: String, fileName: String) {
                                            if (token != bridgeToken) return
                                            val imp = ProtonRuntime.importConfAction ?: return
                                            imp(confText, fileName.ifBlank { null })
                                                .onSuccess { p ->
                                                    statusBanner = "پروفایل ${p.logicalName} از دانلود مرورگر ذخیره شد"
                                                    platform.toast("پروفایل ${p.logicalName} اضافه شد")
                                                }
                                        }
                                    },
                                    "NrgProtonBridge",
                                )
                                setDownloadListener { url, _, contentDisposition, mimeType, _ ->
                                    val rawUrl = url.orEmpty()
                                    val guessedName = runCatching {
                                        URLUtil.guessFileName(rawUrl, contentDisposition, mimeType)
                                    }.getOrNull()
                                    if (rawUrl.startsWith("data:", ignoreCase = true)) {
                                        val comma = rawUrl.indexOf(',')
                                        if (comma > 0) {
                                            val meta = rawUrl.substring(5, comma)
                                            val payload = rawUrl.substring(comma + 1)
                                            val decoded = if (meta.contains(";base64", ignoreCase = true)) {
                                                runCatching {
                                                    String(Base64.decode(payload, Base64.DEFAULT), Charsets.UTF_8)
                                                }.getOrNull()
                                            } else {
                                                Uri.decode(payload)
                                            }
                                            if (!decoded.isNullOrBlank() &&
                                                decoded.contains("[Interface]") &&
                                                decoded.contains("[Peer]")
                                            ) {
                                                ProtonRuntime.importConfAction?.invoke(decoded, guessedName)
                                                    ?.onSuccess { p ->
                                                        statusBanner = "پروفایل ${p.logicalName} ذخیره شد"
                                                        platform.toast("پروفایل ${p.logicalName} اضافه شد")
                                                    }
                                            }
                                        }
                                    } else if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                                        platform.openUri(rawUrl)
                                    }
                                }
                                val parentWebView = this
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: Message?,
                                    ): Boolean {
                                        val transport = (resultMsg?.obj as? WebView.WebViewTransport) ?: return false
                                        val popup = WebView(ctx).apply {
                                            settings.javaScriptEnabled = true
                                            webViewClient = object : WebViewClient() {
                                                private var handled = false
                                                private fun routePopup(target: Uri?) {
                                                    if (handled) return
                                                    val s = target?.toString().orEmpty()
                                                    if (!s.startsWith("http://") && !s.startsWith("https://")) return
                                                    handled = true
                                                    if (ProtonBuiltInServers.isProtonHost(target?.host)) {
                                                        parentWebView.loadUrl(s)
                                                    } else {
                                                        platform.openUri(s)
                                                    }
                                                    post { destroy() }
                                                }

                                                override fun shouldOverrideUrlLoading(
                                                    pView: WebView?,
                                                    request: WebResourceRequest?,
                                                ): Boolean {
                                                    routePopup(request?.url)
                                                    return true
                                                }

                                                override fun onPageStarted(
                                                    pView: WebView?,
                                                    url: String?,
                                                    favicon: android.graphics.Bitmap?,
                                                ) {
                                                    routePopup(runCatching { Uri.parse(url) }.getOrNull())
                                                }
                                            }
                                        }
                                        transport.webView = popup
                                        resultMsg.sendToTarget()
                                        return true
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?,
                                    ) {
                                        progress = 10
                                        if (!url.isNullOrBlank() && url != "about:blank") {
                                            currentUrl = url
                                            errorBanner = null
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        progress = 100
                                        runCatching { CookieManager.getInstance().flush() }
                                        val host = runCatching { Uri.parse(url.orEmpty()).host }.getOrNull()
                                        if (ProtonBuiltInServers.isProtonHost(host)) {
                                            view?.evaluateJavascript(jsHook, null)
                                        }
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?,
                                    ) {
                                        if (request?.isForMainFrame != true) return
                                        val rawDesc = error?.description?.toString().orEmpty()
                                        if (rawDesc.contains("ERR_ABORTED", ignoreCase = true)) return
                                        progress = 0
                                        val desc = rawDesc.ifBlank { "خطای شبکه" }
                                        val liveConnected = VpnManager.status.value.state == ConnectionState.Connected
                                        val liveSocks = VpnManager.activeSocksPort?.takeIf { it in 1024..65535 }
                                        errorBanner = when {
                                            liveConnected && liveSocks == null ->
                                                "صفحه لود نشد ($desc). موتور VPN فعلی مسیر تانل مرورگر ندارد؛ از دکمه «مرورگر» استفاده کنید."
                                            liveSocks != null ->
                                                "بارگذاری صفحه از مسیر تانل ناموفق بود ($desc). «تلاش مجدد» یا «مرورگر» را بزنید."
                                            else ->
                                                "بارگذاری صفحه Proton ناموفق بود ($desc). در صورت فیلتر بودن، VPN را وصل کرده و «تلاش مجدد» را بزنید."
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        errorResponse: WebResourceResponse?,
                                    ) {
                                        if (request?.isForMainFrame != true) return
                                        val code = errorResponse?.statusCode ?: return
                                        if (code >= 400) {
                                            errorBanner = "خطای سرور Proton (کد $code). «تلاش مجدد» یا «مرورگر» را امتحان کنید."
                                        }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?,
                                    ) {
                                        handler?.cancel()
                                        errorBanner = "خطای گواهی SSL در بارگذاری صفحه Proton"
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean {
                                        val uri = request?.url ?: return false
                                        val scheme = uri.scheme?.lowercase().orEmpty()
                                        return if (scheme == "http" || scheme == "https") {
                                            false
                                        } else {
                                            platform.openUri(uri.toString())
                                            true
                                        }
                                    }
                                }
                                webViewRef = this
                                val initialSocks = VpnManager.activeSocksPort?.takeIf { it in 1024..65535 }
                                applyProtonWebViewProxy(ctx, initialSocks) {
                                    appliedSocksPort = initialSocks
                                    proxyInitialized = true
                                    loadUrl(ProtonBuiltInServers.SIGN_IN_URL)
                                }
                            }
                        },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { ProtonRuntime.closeBrowserAuth() }) {
                        Text("بستن")
                    }
                    Button(
                        enabled = !busySync && webViewRef != null,
                        onClick = {
                            val w = webViewRef ?: return@Button
                            scope.launch(Dispatchers.Main) {
                                runCookieTake(w, closeOnSuccess = true)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                    ) {
                        Text(if (busySync) "در حال همگام‌سازی…" else "دریافت سرورها", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun applyProtonWebViewProxy(
    context: android.content.Context,
    socksPort: Int?,
    onApplied: () -> Unit,
) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
        onApplied()
        return
    }
    val executor = ContextCompat.getMainExecutor(context)
    val validPort = socksPort?.takeIf { it in 1024..65535 }
    val applied = runCatching {
        if (validPort != null) {
            val cfg = ProxyConfig.Builder()
                .addProxyRule("socks5://127.0.0.1:$validPort")
                .build()
            ProxyController.getInstance().setProxyOverride(cfg, executor, Runnable { onApplied() })
        } else {
            ProxyController.getInstance().clearProxyOverride(executor, Runnable { onApplied() })
        }
        true
    }.getOrDefault(false)
    if (!applied) {
        onApplied()
    }
}

private suspend fun readWebUid(w: WebView): String? = withTimeoutOrNull(3_000) {
    suspendCancellableCoroutine<String?> { cont ->
        w.evaluateJavascript(PROTON_PAGE_UID_JS) { raw ->
            val v = raw?.trim()?.trim('"').orEmpty()
            cont.resume(v.takeIf { it.isNotEmpty() && it != "null" && it.all { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' } })
        }
    }
}

private suspend fun readWebSentryVersion(w: WebView): String = withTimeoutOrNull(3_000) {
    suspendCancellableCoroutine<String> { cont ->
        w.evaluateJavascript("(window.SENTRY_RELEASE&&SENTRY_RELEASE.id)||''") { raw ->
            val v = raw?.trim()?.trim('"').orEmpty()
            cont.resume(if (PROTON_VERSION_REGEX.matches(v)) v else "")
        }
    }
}.orEmpty()
