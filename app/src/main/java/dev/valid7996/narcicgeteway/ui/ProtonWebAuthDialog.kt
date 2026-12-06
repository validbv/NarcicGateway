package dev.valid7996.narcicgeteway.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var progress by remember { mutableIntStateOf(0) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var errorBanner by remember { mutableStateOf<String?>(null) }
    var busySync by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var autoAttempted by remember { mutableStateOf(false) }
    val bridgeToken = remember { UUID.randomUUID().toString() }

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

    AlertDialog(
        onDismissRequest = { ProtonRuntime.closeBrowserAuth() },
        shape = RoundedCornerShape(14.dp),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ورود / ساخت حساب Proton VPN", fontWeight = FontWeight.Bold)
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
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = { webViewRef?.loadUrl(ProtonBuiltInServers.SIGN_IN_URL) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ورود / دانلودها", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { webViewRef?.loadUrl(ProtonBuiltInServers.SIGN_UP_URL) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("ساخت حساب رایگان", fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { platform.openUri(ProtonBuiltInServers.SIGN_IN_URL) },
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
                Box(Modifier.fillMaxWidth().height(420.dp)) {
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
                                settings.allowContentAccess = false
                                settings.setSupportMultipleWindows(false)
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
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: android.graphics.Bitmap?,
                                    ) {
                                        progress = 10
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        progress = 100
                                        val host = runCatching { Uri.parse(url.orEmpty()).host }.getOrNull()
                                        if (ProtonBuiltInServers.isProtonHost(host)) {
                                            view?.evaluateJavascript(jsHook, null)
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
                                    ): Boolean = false
                                }
                                webViewRef = this
                                loadUrl(ProtonBuiltInServers.SIGN_IN_URL)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {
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
        },
        dismissButton = {
            TextButton(onClick = { ProtonRuntime.closeBrowserAuth() }) {
                Text("بستن")
            }
        },
        modifier = Modifier.padding(6.dp),
    )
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
