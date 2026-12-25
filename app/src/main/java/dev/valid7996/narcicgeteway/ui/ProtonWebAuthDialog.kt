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
import androidx.compose.material3.OutlinedTextField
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
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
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

internal val PROTON_COOKIE_QUERY_URLS = listOf(
    "https://account.protonvpn.com/api",
    "https://account.protonvpn.com/api/vpn/v2",
    "https://account.protonvpn.com/api/auth/v4",
    "https://account.protonvpn.com/api/core/v4",
    "https://account.protonvpn.com/",
    "https://account.proton.me/api",
    "https://account.proton.me/api/vpn/v2",
    "https://account.proton.me/api/auth/v4",
    "https://account.proton.me/api/core/v4",
    "https://account.proton.me/",
    "https://vpn.proton.me/api",
    "https://vpn.proton.me/",
    "https://protonvpn.com/api",
    "https://protonvpn.com/",
    "https://proton.me/api",
    "https://proton.me/",
)

private const val PROTON_TOKEN_PLACEHOLDER = "__NRG_PROTON_TOKEN__"

private const val PROTON_CAPTURE_JS = """(function(){
if(window.__nrgProton)return;window.__nrgProton=1;
var last='';
function send(t,n){try{if(!t||!window.NrgProtonBridge)return;if(t.indexOf('[Interface]')>=0&&t.indexOf('[Peer]')>=0&&t.length<20000){window.NrgProtonBridge.onConf('__NRG_PROTON_TOKEN__',t,n||last||'');}else if(t.length<262144&&/(^|\n)\s*remote\s+\S+/.test(t)&&(t.indexOf('auth-user-pass')>=0||t.indexOf('<ca>')>=0||/(^|\n)\s*dev\s+tun/.test(t))){window.NrgProtonBridge.onOvpn('__NRG_PROTON_TOKEN__',t,n||last||'');}}catch(e){}}
var oc=URL.createObjectURL;
URL.createObjectURL=function(b){
try{if(b&&b.size<262144&&typeof FileReader!=='undefined'){var r=new FileReader();r.onload=function(){send(String(r.result),'');};r.readAsText(b);}}catch(e){}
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
    var visitedUrl by remember { mutableStateOf(ProtonBuiltInServers.SIGN_IN_URL) }
    var appliedSocksPort by remember { mutableStateOf<Int?>(null) }
    var proxyInitialized by remember { mutableStateOf(false) }
    var autoAttempted by remember { mutableStateOf(false) }
    var keepOpenForOpenVpn by remember { mutableStateOf(false) }
    var pendingOvpn by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var ovpnUserInput by remember { mutableStateOf("") }
    var ovpnPassInput by remember { mutableStateOf("") }
    val protonSettings by ProtonRuntime.settings.collectAsStateWithLifecycle()
    val bridgeToken = remember { UUID.randomUUID().toString() }

    fun importConfOnMain(confText: String, fileName: String?) {
        scope.launch(Dispatchers.Main) {
            val imp = ProtonRuntime.importConfAction ?: return@launch
            imp(confText, fileName?.ifBlank { null })
                .onSuccess { p ->
                    statusBanner = trRuntime(
                        en = "Profile ${p.logicalName} saved from browser download",
                        fa = "پروفایل ${p.logicalName} از دانلود مرورگر ذخیره شد",
                        ar = "تم حفظ ملف ${p.logicalName} من تنزيل المتصفح",
                        es = "Perfil ${p.logicalName} guardado desde la descarga",
                        ru = "Профиль ${p.logicalName} сохранён из загрузки браузера",
                        zh = "已从浏览器下载保存配置文件 ${p.logicalName}",
                    )
                    platform.toast(
                        trRuntime(
                            en = "Profile ${p.logicalName} added",
                            fa = "پروفایل ${p.logicalName} اضافه شد",
                            ar = "تمت إضافة ملف ${p.logicalName}",
                            es = "Perfil ${p.logicalName} añadido",
                            ru = "Профиль ${p.logicalName} добавлен",
                            zh = "已添加配置文件 ${p.logicalName}",
                        ),
                    )
                }
        }
    }

    fun importOvpnOnMain(ovpnText: String, fileName: String?) {
        scope.launch(Dispatchers.Main) {
            val imp = ProtonRuntime.importOpenVpnAction ?: return@launch
            imp(ovpnText, fileName?.ifBlank { null })
                .onSuccess { name ->
                    val liveSettings = ProtonRuntime.settings.value
                    val hasCreds = !liveSettings.openVpnUsername.isNullOrBlank() &&
                        !liveSettings.openVpnPassword.isNullOrBlank()
                    if (!hasCreds) pendingOvpn = ovpnText to fileName
                    statusBanner = trRuntime(
                        en = "OpenVPN profile $name saved" + if (hasCreds) "" else "; enter OpenVPN username/password below",
                        fa = "پروفایل OpenVPN ‏$name ذخیره شد" + if (hasCreds) "" else "؛ یوزر و پسورد OpenVPN را پایین وارد کنید",
                        ar = "تم حفظ ملف OpenVPN ‏$name",
                        es = "Perfil OpenVPN $name guardado",
                        ru = "Профиль OpenVPN $name сохранён",
                        zh = "已保存 OpenVPN 配置文件 $name",
                    )
                    platform.toast(statusBanner.orEmpty())
                }
                .onFailure { err ->
                    errorBanner = err.message ?: trRuntime(
                        en = "Failed to import OpenVPN profile",
                        fa = "خطا در واردکردن پروفایل OpenVPN",
                        ar = "فشل استيراد ملف OpenVPN",
                        es = "Error al importar el perfil OpenVPN",
                        ru = "Ошибка импорта профиля OpenVPN",
                        zh = "导入 OpenVPN 配置文件失败",
                    )
                }
        }
    }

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
        runCatching { cm.flush() }
        val activeUrl = view.url?.takeIf { it.startsWith("http") } ?: currentUrl
        val combined = collectProtonCookies(cm, activeUrl)
        val uid = readWebUid(view)
        if (!combined.contains("AUTH-")) {
            errorBanner = trRuntime(
                en = "Sign in to Proton first so session activates",
                fa = "ابتدا وارد حساب Proton شوید تا نشست فعال شود",
                ar = "سجّل الدخول إلى Proton أولاً لتفعيل الجلسة",
                es = "Inicia sesión en Proton primero para activar la sesión",
                ru = "Сначала войдите в Proton, чтобы активировать сессию",
                zh = "请先登录 Proton 账号以激活会话",
            )
            return
        }
        busySync = true
        errorBanner = null
        try {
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
                    errorBanner = err.message ?: trRuntime(
                        en = "Failed to fetch Proton servers",
                        fa = "خطا در دریافت سرورهای Proton",
                        ar = "فشل جلب خوادم Proton",
                        es = "Error al obtener los servidores de Proton",
                        ru = "Ошибка получения серверов Proton",
                        zh = "获取 Proton 服务器失败",
                    )
                }
        } finally {
            busySync = false
        }
    }

    LaunchedEffect(open, progress, visitedUrl) {
        if (!open || autoAttempted || busySync || progress < 100) return@LaunchedEffect
        val w = webViewRef ?: return@LaunchedEffect
        val activeUrl = w.url?.takeIf { it.startsWith("http") } ?: visitedUrl
        val path = runCatching { Uri.parse(activeUrl).path.orEmpty().lowercase() }.getOrDefault("")
        if (PROTON_SIGN_IN_STEPS.any { path.contains(it) }) return@LaunchedEffect
        val cm = CookieManager.getInstance()
        for (waitMs in longArrayOf(700L, 1400L)) {
            delay(waitMs)
            if (autoAttempted || busySync) return@LaunchedEffect
            runCatching { cm.flush() }
            val cookies = collectProtonCookies(cm, activeUrl)
            if (cookies.contains("AUTH-")) {
                autoAttempted = true
                runCookieTake(w, closeOnSuccess = !keepOpenForOpenVpn)
                return@LaunchedEffect
            }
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
                        text = tr(
                            en = "Sign in / Create Proton VPN account",
                            fa = "ورود / ساخت حساب Proton VPN",
                            ar = "تسجيل الدخول / إنشاء حساب Proton VPN",
                            es = "Iniciar sesión / Crear cuenta Proton VPN",
                            ru = "Вход / Создание аккаунта Proton VPN",
                            zh = "登录 / 创建 Proton VPN 账户",
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    if (activeSocksPort != null) {
                        Text(
                            text = tr("VPN route active", "مسیر VPN فعال", "مسار VPN نشط", "Ruta VPN activa", "VPN-маршрут активен", "VPN 路由已启用"),
                            fontSize = 11.sp,
                            color = Color(0xFF10B981),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Text(
                    text = statusBanner
                        ?: errorBanner
                        ?: tr(
                            en = "Sign in to Proton; the app syncs free WireGuard + Stealth servers and captures downloaded .conf / .ovpn files. For OpenVPN tap the OpenVPN button, then download a config.",
                            fa = "وارد حساب Proton شوید؛ اپ سرورهای رایگان WireGuard + Stealth را می‌گیرد و دانلودهای .conf و .ovpn را capture می‌کند. برای OpenVPN دکمه OpenVPN را بزنید و کانفیگ دانلود کنید.",
                            ar = "سجّل الدخول إلى Proton؛ سيجلب التطبيق خوادم WireGuard + Stealth المجانية تلقائياً أو من ملفات .conf المنزّلة.",
                            es = "Inicia sesión en Proton; la app sincronizará automáticamente servidores gratuitos o capturará los .conf descargados.",
                            ru = "Войдите в Proton; приложение автоматически получит бесплатные серверы WireGuard + Stealth или загрузит .conf.",
                            zh = "登录 Proton 后，应用将自动同步免费 WireGuard + Stealth 服务器或捕获下载的 .conf 文件。",
                        ),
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
                        Text(tr("Sign in", "ورود", "دخول", "Entrar", "Войти", "登录"), fontSize = 11.sp, maxLines = 1)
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
                        Text(tr("Sign up", "ثبت‌نام", "تسجيل", "Registro", "Регистрация", "注册"), fontSize = 11.sp, maxLines = 1)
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
                        Text(tr("Retry", "تلاش مجدد", "إعادة المحاولة", "Reintentar", "Повтор", "重试"), fontSize = 11.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            errorBanner = null
                            keepOpenForOpenVpn = true
                            currentUrl = ProtonBuiltInServers.OPENVPN_URL
                            webViewRef?.loadUrl(ProtonBuiltInServers.OPENVPN_URL)
                        },
                        contentPadding = btnPad,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("OpenVPN", fontSize = 11.sp, maxLines = 1)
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
                        Text(tr("Browser", "مرورگر", "المتصفح", "Navegador", "Браузер", "浏览器"), fontSize = 11.sp, maxLines = 1)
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
                                            importConfOnMain(confText, fileName)
                                        }

                                        @JavascriptInterface
                                        fun onOvpn(token: String, ovpnText: String, fileName: String) {
                                            if (token != bridgeToken) return
                                            importOvpnOnMain(ovpnText, fileName)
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
                                                importConfOnMain(decoded, guessedName)
                                            } else if (!decoded.isNullOrBlank() &&
                                                dev.valid7996.narcicgeteway.domain.config.OvpnConfig.looksLikeOvpn(decoded)
                                            ) {
                                                importOvpnOnMain(decoded, guessedName)
                                            }
                                        }
                                    } else if (rawUrl.startsWith("blob:", ignoreCase = true)) {
                                        val quotedUrl = org.json.JSONObject.quote(rawUrl)
                                        val quotedName = org.json.JSONObject.quote(guessedName.orEmpty())
                                        evaluateJavascript(
                                            "(function(u,n){fetch(u).then(function(r){return r.text();}).then(function(t){if(!t||!window.NrgProtonBridge)return;if(t.indexOf('[Interface]')>=0&&t.indexOf('[Peer]')>=0){window.NrgProtonBridge.onConf(${org.json.JSONObject.quote(bridgeToken)},t,n);}else if(/(^|\\n)\\s*remote\\s+\\S+/.test(t)&&(t.indexOf('auth-user-pass')>=0||t.indexOf('<ca>')>=0)){window.NrgProtonBridge.onOvpn(${org.json.JSONObject.quote(bridgeToken)},t,n);}}).catch(function(){});})($quotedUrl,$quotedName);",
                                            null,
                                        )
                                    } else if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
                                        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull()
                                        val isConf = rawUrl.contains(".conf", ignoreCase = true) ||
                                            contentDisposition.orEmpty().contains(".conf", ignoreCase = true) ||
                                            guessedName.orEmpty().endsWith(".conf", ignoreCase = true)
                                        val isOvpn = rawUrl.contains(".ovpn", ignoreCase = true) ||
                                            contentDisposition.orEmpty().contains(".ovpn", ignoreCase = true) ||
                                            guessedName.orEmpty().endsWith(".ovpn", ignoreCase = true)
                                        if (ProtonBuiltInServers.isProtonHost(uri?.host) && (isConf || isOvpn)) {
                                            val quotedUrl = org.json.JSONObject.quote(rawUrl)
                                            val quotedName = org.json.JSONObject.quote(guessedName.orEmpty())
                                            evaluateJavascript(
                                                "(function(u,n){fetch(u,{credentials:'include'}).then(function(r){return r.text();}).then(function(t){if(!t||!window.NrgProtonBridge)return;if(t.indexOf('[Interface]')>=0&&t.indexOf('[Peer]')>=0){window.NrgProtonBridge.onConf(${org.json.JSONObject.quote(bridgeToken)},t,n);}else if(/(^|\\n)\\s*remote\\s+\\S+/.test(t)&&(t.indexOf('auth-user-pass')>=0||t.indexOf('<ca>')>=0)){window.NrgProtonBridge.onOvpn(${org.json.JSONObject.quote(bridgeToken)},t,n);}}).catch(function(){});})($quotedUrl,$quotedName);",
                                                null,
                                            )
                                        } else {
                                            platform.openUri(rawUrl)
                                        }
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
                                            visitedUrl = url
                                            errorBanner = null
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        progress = 100
                                        runCatching { CookieManager.getInstance().flush() }
                                        if (!url.isNullOrBlank() && url != "about:blank") {
                                            visitedUrl = url
                                        }
                                        val host = runCatching { Uri.parse(url.orEmpty()).host }.getOrNull()
                                        if (ProtonBuiltInServers.isProtonHost(host)) {
                                            view?.evaluateJavascript(jsHook, null)
                                        }
                                    }

                                    override fun doUpdateVisitedHistory(
                                        view: WebView?,
                                        url: String?,
                                        isReload: Boolean,
                                    ) {
                                        super.doUpdateVisitedHistory(view, url, isReload)
                                        runCatching { CookieManager.getInstance().flush() }
                                        if (!url.isNullOrBlank() && url != "about:blank") {
                                            currentUrl = url
                                            visitedUrl = url
                                        }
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
                                        val desc = rawDesc.ifBlank {
                                            trRuntime("Network error", "خطای شبکه", "خطأ في الشبكة", "Error de red", "Ошибка сети", "网络错误")
                                        }
                                        val liveConnected = VpnManager.status.value.state == ConnectionState.Connected
                                        val liveSocks = VpnManager.activeSocksPort?.takeIf { it in 1024..65535 }
                                        errorBanner = when {
                                            liveConnected && liveSocks == null ->
                                                trRuntime(
                                                    en = "Page failed to load ($desc). Current VPN engine has no browser tunnel; use the Browser button.",
                                                    fa = "صفحه لود نشد ($desc). موتور VPN فعلی مسیر تانل مرورگر ندارد؛ از دکمه «مرورگر» استفاده کنید.",
                                                    ar = "تعذّر تحميل الصفحة ($desc). محرك VPN الحالي لا يدعم نفق المتصفح؛ استخدم زر «المتصفح».",
                                                    es = "Error al cargar la página ($desc). El motor VPN actual no tiene túnel para el navegador; usa «Navegador».",
                                                    ru = "Страница не загрузилась ($desc). Текущий VPN не туннелирует браузер; нажмите «Браузер».",
                                                    zh = "页面加载失败 ($desc)。当前 VPN 引擎无浏览器隧道，请使用「浏览器」按钮。",
                                                )
                                            liveSocks != null ->
                                                trRuntime(
                                                    en = "Failed loading page through VPN tunnel ($desc). Tap Retry or Browser.",
                                                    fa = "بارگذاری صفحه از مسیر تانل ناموفق بود ($desc). «تلاش مجدد» یا «مرورگر» را بزنید.",
                                                    ar = "فشل تحميل الصفحة عبر النفق ($desc). اضغط «إعادة المحاولة» أو «المتصفح».",
                                                    es = "Error al cargar a través del túnel VPN ($desc). Pulsa Reintentar o Navegador.",
                                                    ru = "Ошибка загрузки через туннель ($desc). Нажмите Повтор или Браузер.",
                                                    zh = "通过隧道加载页面失败 ($desc)。请点击重试或浏览器。",
                                                )
                                            else ->
                                                trRuntime(
                                                    en = "Failed loading Proton page ($desc). If blocked, connect a VPN first and tap Retry.",
                                                    fa = "بارگذاری صفحه Proton ناموفق بود ($desc). در صورت فیلتر بودن، VPN را وصل کرده و «تلاش مجدد» را بزنید.",
                                                    ar = "فشل تحميل صفحة Proton ($desc). إذا كانت محجوبة، اتصل بـ VPN ثم أعد المحاولة.",
                                                    es = "Error al cargar la página de Proton ($desc). Si está bloqueado, conecta un VPN y pulsa Reintentar.",
                                                    ru = "Ошибка загрузки Proton ($desc). Если заблокировано, включите VPN и нажмите Повтор.",
                                                    zh = "加载 Proton 页面失败 ($desc)。如遇屏蔽，请先连接 VPN 后重试。",
                                                )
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
                                            errorBanner = trRuntime(
                                                en = "Proton server error (HTTP $code). Try Retry or Browser.",
                                                fa = "خطای سرور Proton (کد $code). «تلاش مجدد» یا «مرورگر» را امتحان کنید.",
                                                ar = "خطأ في خادم Proton (رمز $code). جرّب إعادة المحاولة أو المتصفح.",
                                                es = "Error del servidor Proton (código $code). Prueba Reintentar o Navegador.",
                                                ru = "Ошибка сервера Proton (код $code). Нажмите Повтор или Браузер.",
                                                zh = "Proton 服务器错误（状态码 $code）。请尝试重试或浏览器。",
                                            )
                                        }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?,
                                    ) {
                                        handler?.cancel()
                                        errorBanner = trRuntime(
                                            en = "SSL certificate error loading Proton page",
                                            fa = "خطای گواهی SSL در بارگذاری صفحه Proton",
                                            ar = "خطأ شهادة SSL أثناء تحميل صفحة Proton",
                                            es = "Error de certificado SSL al cargar Proton",
                                            ru = "Ошибка SSL-сертификата при загрузке Proton",
                                            zh = "加载 Proton 页面时发生 SSL 证书错误",
                                        )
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
                if (pendingOvpn != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = tr(
                                en = "OpenVPN username/password (from Proton Account page, saved once)",
                                fa = "یوزر و پسورد OpenVPN (از صفحه Account پروتون، یک بار ذخیره می‌شود)",
                                ar = "اسم مستخدم وكلمة مرور OpenVPN",
                                es = "Usuario/contraseña OpenVPN",
                                ru = "Логин/пароль OpenVPN",
                                zh = "OpenVPN 用户名/密码",
                            ),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = ovpnUserInput,
                                onValueChange = { ovpnUserInput = it },
                                label = { Text(tr("Username", "یوزرنیم", "اسم المستخدم", "Usuario", "Логин", "用户名"), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedTextField(
                                value = ovpnPassInput,
                                onValueChange = { ovpnPassInput = it },
                                label = { Text(tr("Password", "پسورد", "كلمة المرور", "Contraseña", "Пароль", "密码"), fontSize = 11.sp) },
                                singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                enabled = ovpnUserInput.isNotBlank() && ovpnPassInput.isNotBlank(),
                                onClick = {
                                    val user = ovpnUserInput.trim()
                                    val pass = ovpnPassInput
                                    ProtonRuntime.updateSettings {
                                        it.copy(openVpnUsername = user, openVpnPassword = pass)
                                    }
                                    val pending = pendingOvpn
                                    pendingOvpn = null
                                    ovpnPassInput = ""
                                    if (pending != null) importOvpnOnMain(pending.first, pending.second)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                            ) {
                                Text(tr("Save", "ذخیره", "حفظ", "Guardar", "Сохранить", "保存"), fontSize = 12.sp)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { ProtonRuntime.closeBrowserAuth() }) {
                        Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭"))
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
                        Text(
                            if (busySync) tr("Syncing…", "در حال همگام‌سازی…", "جارٍ المزامنة…", "Sincronizando…", "Синхронизация…", "正在同步…")
                            else tr("Get servers", "دریافت سرورها", "جلب الخوادم", "Obtener servidores", "Получить серверы", "获取服务器"),
                            fontSize = 12.sp,
                        )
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

private fun collectProtonCookies(cm: CookieManager, activeUrl: String?): String {
    val urls = LinkedHashSet<String>(PROTON_COOKIE_QUERY_URLS.size + 4)
    val cleanUrl = activeUrl?.trim().orEmpty()
    if (cleanUrl.startsWith("http")) {
        urls += cleanUrl
        runCatching { Uri.parse(cleanUrl) }.getOrNull()?.let { uri ->
            val scheme = uri.scheme
            val host = uri.host
            if (!scheme.isNullOrBlank() && !host.isNullOrBlank() && ProtonBuiltInServers.isProtonHost(host)) {
                urls += "$scheme://$host/api"
                urls += "$scheme://$host/api/vpn/v2"
                urls += "$scheme://$host/"
            }
        }
    }
    urls += PROTON_COOKIE_QUERY_URLS
    val byName = LinkedHashMap<String, String>()
    for (u in urls) {
        val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
        if (raw.isBlank()) continue
        raw.split(';').forEach { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                val name = trimmed.substring(0, eq).trim()
                if (name.isNotEmpty() && !byName.containsKey(name)) {
                    byName[name] = trimmed
                }
            }
        }
    }
    return byName.values.joinToString("; ")
}

private suspend fun readWebSentryVersion(w: WebView): String = withTimeoutOrNull(3_000) {
    suspendCancellableCoroutine<String> { cont ->
        w.evaluateJavascript("(window.SENTRY_RELEASE&&SENTRY_RELEASE.id)||''") { raw ->
            val v = raw?.trim()?.trim('"').orEmpty()
            cont.resume(if (PROTON_VERSION_REGEX.matches(v)) v else "")
        }
    }
}.orEmpty()
