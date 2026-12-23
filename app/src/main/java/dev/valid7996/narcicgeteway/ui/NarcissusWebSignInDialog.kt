package dev.valid7996.narcicgeteway.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusSignInState
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val FXA_SIGNIN_URL =
    "https://accounts.firefox.com/?context=fx_desktop_v3&service=sync&action=email"
private const val FIREFOX_ANDROID_UA =
    "Mozilla/5.0 (Android 14; Mobile; rv:145.0) Gecko/145.0 Firefox/145.0"

private const val FXA_WEBCHANNEL_HOOK_JS = """
(function() {
  if (window.__nrgFxaHooked) return;
  window.__nrgFxaHooked = true;
  window.addEventListener('WebChannelMessageToChrome', function(ev) {
    try {
      var detail = typeof ev.detail === 'string' ? JSON.parse(ev.detail) : ev.detail;
      if (!detail || detail.id !== 'account_updates') return;
      var msg = detail.message || {};
      var cmd = msg.command || '';
      var msgId = msg.messageId;
      if (cmd === 'fxaccounts:fxa_status') {
        window.dispatchEvent(new CustomEvent('WebChannelMessageToContent', {
          detail: {
            id: 'account_updates',
            message: {
              command: cmd,
              messageId: msgId,
              data: {
                signedInUser: null,
                capabilities: { multiService: true, engines: [] }
              }
            }
          }
        }));
      } else if (cmd === 'fxaccounts:can_link_account') {
        window.dispatchEvent(new CustomEvent('WebChannelMessageToContent', {
          detail: {
            id: 'account_updates',
            message: {
              command: cmd,
              messageId: msgId,
              data: { ok: true }
            }
          }
        }));
      } else if (cmd === 'fxaccounts:login' || cmd === 'fxaccounts:oauth_login') {
        var d = msg.data || {};
        if (window.NrgFxaBridge && d.sessionToken) {
          window.NrgFxaBridge.onFxaLogin(d.email || '', d.sessionToken || '');
        }
      }
    } catch (e) {}
  }, true);
})();
"""

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun NarcissusWebSignInDialog() {
    val open by NarcissusRuntime.browserSignInOpen.collectAsStateWithLifecycle()
    val actions = LocalNarcissusActions.current
    if (!open || actions == null) return

    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var loading by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var submittedToken by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            submittedToken = null
        }
    }

    AlertDialog(
        onDismissRequest = { NarcissusRuntime.closeBrowserSignIn() },
        shape = RoundedCornerShape(14.dp),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
        title = {
            Column {
                Text(
                    tr("Sign in / Create Firefox Account", "ورود / ساخت حساب Firefox", "تسجيل الدخول / إنشاء حساب Firefox", "Entrar / Crear cuenta Firefox", "Войти / Создать аккаунт Firefox", "登录 / 创建 Firefox 账户"),
                    fontWeight = FontWeight.Bold,
                )
                statusBanner?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF10B981))
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Box(Modifier.fillMaxWidth().height(460.dp)) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.userAgentString = FIREFOX_ANDROID_UA
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onFxaLogin(email: String, sessionToken: String) {
                                            if (sessionToken.isBlank() || submittedToken == sessionToken) return
                                            submittedToken = sessionToken
                                            scope.launch {
                                                statusBanner = trRuntime(
                                                    "Verifying Firefox session...",
                                                    "در حال تایید سشن Firefox...",
                                                    "جارٍ تأكيد جلسة Firefox...",
                                                    "Verificando sesión de Firefox...",
                                                    "Проверка сессии Firefox...",
                                                    "正在验证 Firefox 会话...",
                                                )
                                                actions.startBrowserSignIn(email, sessionToken)
                                                    .onSuccess { started ->
                                                        NarcissusRuntime.emitBrowserSignInStarted(started)
                                                        while (isActive) {
                                                            val cur = actions.pollSignIn(started.id).getOrNull() ?: break
                                                            if (cur.step == NarcissusSignInState.STEP_DONE) {
                                                                actions.refreshAccounts()
                                                                NarcissusRuntime.closeBrowserSignIn()
                                                                break
                                                            }
                                                            if (cur.isTerminal) {
                                                                statusBanner = cur.error.ifBlank { cur.message }
                                                                break
                                                            }
                                                            delay(1500)
                                                        }
                                                    }
                                                    .onFailure { err ->
                                                        statusBanner = err.message ?: trRuntime(
                                                            "Browser sign-in failed",
                                                            "خطا در ثبت ورود مرورگر",
                                                            "فشل تسجيل الدخول عبر المتصفح",
                                                            "Error en el inicio desde navegador",
                                                            "Ошибка входа через браузер",
                                                            "浏览器登录保存失败",
                                                        )
                                                    }
                                            }
                                        }
                                    },
                                    "NrgFxaBridge",
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                        loading = true
                                        view?.evaluateJavascript(FXA_WEBCHANNEL_HOOK_JS, null)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        loading = false
                                        view?.evaluateJavascript(FXA_WEBCHANNEL_HOOK_JS, null)
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean = false
                                }
                                loadUrl(FXA_SIGNIN_URL)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { NarcissusRuntime.closeBrowserSignIn() }) {
                Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭"))
            }
        },
        modifier = Modifier.padding(6.dp),
    )
}
