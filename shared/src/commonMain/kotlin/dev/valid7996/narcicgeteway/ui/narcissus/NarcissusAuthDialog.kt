package dev.valid7996.narcicgeteway.ui.narcissus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusActions
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import kotlinx.coroutines.delay

@Composable
fun NarcissusAuthDialogHost(
    onAuthCompleteAndConnect: () -> Unit,
) {
    val actions = LocalNarcissusActions.current ?: return
    var activePrompt by remember { mutableStateOf<NarcissusRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        NarcissusRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    NarcissusAuthDialog(
        prompt = prompt,
        actions = actions,
        onDismiss = { activePrompt = null },
        onAuthenticatedReady = {
            val shouldConnect = prompt.autoConnectAfterAuth
            activePrompt = null
            if (shouldConnect) onAuthCompleteAndConnect()
        },
    )
}

@Composable
private fun NarcissusAuthDialog(
    prompt: NarcissusRuntime.AuthPromptRequest,
    actions: NarcissusActions,
    onDismiss: () -> Unit,
    onAuthenticatedReady: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accounts by NarcissusRuntime.accounts.collectAsStateWithLifecycle()
    var authenticatedSuccess by remember { mutableStateOf(false) }

    val state = rememberNarcissusManagementState(
        actions = actions,
        initialReason = prompt.reason,
        onAuthenticated = {
            if (prompt.autoConnectAfterAuth) {
                authenticatedSuccess = true
            }
        },
    )

    LaunchedEffect(authenticatedSuccess) {
        if (authenticatedSuccess) {
            delay(450)
            onAuthenticatedReady()
        }
    }

    var showRelaySection by remember { mutableStateOf(false) }
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = tr(
                        "Create & Sign In to Firefox VPN Profile",
                        "ساخت پروفایل و احراز هویت Firefox VPN",
                        "إنشاء ملف Firefox VPN وتسجيل الدخول",
                        "Crear e iniciar sesión en Firefox VPN",
                        "Создать профиль и войти в Firefox VPN",
                        "创建并登录 Firefox VPN 配置",
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.serverName,
                    style = MaterialTheme.typography.labelMedium,
                    color = NARCISSUS_ACCENT,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                NarcissusStatusBanners(state = state, showIntroBanner = true)
                NarcissusAccountsAndSignInSection(
                    state = state,
                    accounts = accounts,
                    cardColor = cardColor,
                    showRefreshHeader = false,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardColor)
                        .clickable { showRelaySection = !showRelaySection }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showRelaySection) {
                            tr("Hide Relay & Protocol Settings", "بستن تنظیمات Relay و پروتکل", "إخفاء إعدادات الترحيل والبروتوكول", "Ocultar ajustes de relé y protocolo", "Скрыть настройки реле и протокола", "收起中继与协议设置")
                        } else {
                            tr("Bypass Settings (Relay / HTTP3)", "تنظیمات عبور از محدودیت (Relay / HTTP3)", "إعدادات التجاوز (Relay / HTTP3)", "Ajustes de evasión (Relay / HTTP3)", "Настройки обхода (Relay / HTTP3)", "绕过限制设置 (Relay / HTTP3)")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(if (showRelaySection) "▲" else "▼", fontSize = 12.sp)
                }

                if (showRelaySection) {
                    NarcissusCoreSettingsSection(
                        state = state,
                        cardColor = cardColor,
                        includeAdvanced = false,
                    )
                }
            }
        },
        confirmButton = {
            val hasReady = accounts.any { it.isReady }
            if (hasReady) {
                Button(
                    onClick = onAuthenticatedReady,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                ) {
                    Text(
                        if (prompt.autoConnectAfterAuth) {
                            tr("Connect to server", "اتصال به سرور", "الاتصال بالخادم", "Conectar al servidor", "Подключиться к серверу", "连接服务器")
                        } else {
                            tr("OK", "تایید", "موافق", "Aceptar", "ОК", "确定")
                        },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭"))
            }
        },
    )
}
