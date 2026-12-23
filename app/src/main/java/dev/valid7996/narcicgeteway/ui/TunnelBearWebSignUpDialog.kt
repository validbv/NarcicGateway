package dev.valid7996.narcicgeteway.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform

private const val TB_CREDENTIAL_CAPTURE_JS = """
(function() {
  if (window.__nrgTbHooked) return;
  window.__nrgTbHooked = true;
  function readAndSend() {
    try {
      var emailEl = document.querySelector('input[type="email"], input[name*="email" i], input[autocomplete="email"]');
      var passEl = document.querySelector('input[type="password"]');
      var email = emailEl && emailEl.value ? emailEl.value.trim() : '';
      var pass = passEl && passEl.value ? passEl.value : '';
      if ((email || pass) && window.NrgTbBridge) {
        window.NrgTbBridge.onCredentialsEntered(email, pass);
      }
    } catch (e) {}
  }
  document.addEventListener('submit', readAndSend, true);
  document.addEventListener('click', function(ev) {
    var btn = ev.target && ev.target.closest ? ev.target.closest('button, input[type="submit"]') : null;
    if (btn) readAndSend();
  }, true);
})();
"""

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun TunnelBearWebSignUpDialog() {
    val open by TunnelBearRuntime.browserSignUpOpen.collectAsStateWithLifecycle()
    if (!open) return

    val platform = LocalPlatform.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var loading by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    AlertDialog(
        onDismissRequest = { TunnelBearRuntime.closeBrowserSignUp() },
        shape = RoundedCornerShape(14.dp),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    tr(
                        en = "Create Free TunnelBear Account",
                        fa = "ساخت حساب رایگان TunnelBear",
                        ar = "إنشاء حساب TunnelBear مجاني",
                        es = "Crear cuenta gratuita de TunnelBear",
                        ru = "Создать бесплатный аккаунт TunnelBear",
                        zh = "创建免费 TunnelBear 账号",
                    ),
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = statusBanner
                        ?: tr(
                            en = "After signing up, open TunnelBear's verification email to activate config authentication.",
                            fa = "پس از ثبت‌نام، ایمیل تأیید TunnelBear را باز کنید تا احراز هویت کانفیگ‌ها فعال شود.",
                            ar = "بعد التسجيل، افتح رسالة تأكيد TunnelBear لتفعيل مصادقة الإعدادات.",
                            es = "Después de registrarte, abre el correo de verificación de TunnelBear para activar la autenticación.",
                            ru = "После регистрации откройте письмо подтверждения TunnelBear для активации авторизации.",
                            zh = "注册完成后，请打开 TunnelBear 验证邮件以启用配置认证。",
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusBanner != null) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurfaceVariant,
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
                        onClick = { webViewRef?.loadUrl(TunnelBearBuiltInServers.SIGNUP_URL) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            tr(en = "Sign up", fa = "صفحه ثبت‌نام", ar = "التسجيل", es = "Registro", ru = "Регистрация", zh = "注册页面"),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = { webViewRef?.loadUrl(TunnelBearBuiltInServers.ACCOUNT_URL) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            tr(en = "My account", fa = "حساب من", ar = "حسابي", es = "Mi cuenta", ru = "Аккаунт", zh = "我的账号"),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = { platform.openUri(TunnelBearBuiltInServers.SIGNUP_URL) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            tr(en = "Device browser", fa = "مرورگر گوشی", ar = "متصفح الجهاز", es = "Navegador", ru = "Браузер", zh = "系统浏览器"),
                            fontSize = 11.sp,
                            maxLines = 1,
                        )
                    }
                }
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Box(Modifier.fillMaxWidth().height(430.dp)) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onCredentialsEntered(email: String, password: String) {
                                            TunnelBearRuntime.emitCapturedSignUp(email, password)
                                            if (email.isNotBlank() && password.isNotEmpty()) {
                                                statusBanner = trRuntime(
                                                    en = "Email & password filled in TunnelBear form. After verifying your email, tap \"Close\" then \"Verify & Save\".",
                                                    fa = "ایمیل و رمز در فرم TunnelBear پر شد؛ پس از تأیید ایمیل، «بستن» و سپس «ذخیره» را بزنید.",
                                                    ar = "تم ملء البريد وكلمة المرور في نموذج TunnelBear؛ بعد تأكيد البريد اضغط «إغلاق» ثم «حفظ».",
                                                    es = "Correo y contraseña rellenados en TunnelBear. Tras verificar tu correo, pulsa «Cerrar» y luego «Guardar».",
                                                    ru = "Email и пароль заполнены в форме TunnelBear. После подтверждения почты нажмите «Закрыть» и «Сохранить».",
                                                    zh = "已将邮箱和密码填入 TunnelBear 表单；验证邮箱后请点击“关闭”并“保存”。",
                                                )
                                            }
                                        }
                                    },
                                    "NrgTbBridge",
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                        loading = true
                                        view?.evaluateJavascript(TB_CREDENTIAL_CAPTURE_JS, null)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        loading = false
                                        view?.evaluateJavascript(TB_CREDENTIAL_CAPTURE_JS, null)
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                    ): Boolean = false
                                }
                                webViewRef = this
                                loadUrl(TunnelBearBuiltInServers.SIGNUP_URL)
                            }
                        },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { TunnelBearRuntime.closeBrowserSignUp() }) {
                Text(tr(en = "Close", fa = "بستن", ar = "إغلاق", es = "Cerrar", ru = "Закрыть", zh = "关闭"))
            }
        },
        modifier = Modifier.padding(6.dp),
    )
}
