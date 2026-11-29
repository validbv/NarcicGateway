package dev.valid7996.narcicgeteway.ui.urnetwork

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val URNETWORK_ACCENT = Color(0xFF0EA5E9)

@Composable
fun UrnetworkAuthDialogHost(
    onAuthCompleteAndConnect: () -> Unit,
) {
    val actions = LocalUrnetworkActions.current ?: return
    var activePrompt by remember { mutableStateOf<UrnetworkRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        UrnetworkRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    UrnetworkAuthDialog(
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
private fun UrnetworkAuthDialog(
    prompt: UrnetworkRuntime.AuthPromptRequest,
    actions: UrnetworkActions,
    onDismiss: () -> Unit,
    onAuthenticatedReady: () -> Unit,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)

    var hasAccount by remember { mutableStateOf(actions.hasAccount()) }
    var accountName by remember { mutableStateOf(actions.accountName()) }
    var seed by remember { mutableStateOf(actions.seedPhrase()) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    var showSeed by remember { mutableStateOf(false) }
    var phrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var blocker by remember { mutableStateOf(actions.blockerEnabled()) }
    var usage by remember { mutableStateOf<UrnetworkUsageUi?>(null) }
    var errorMsg by remember { mutableStateOf(prompt.reason) }
    var infoMsg by remember { mutableStateOf<String?>(null) }
    var pendingAutoConnect by remember { mutableStateOf(false) }

    LaunchedEffect(hasAccount) {
        if (hasAccount) {
            usage = actions.usage()
        }
    }

    LaunchedEffect(pendingAutoConnect) {
        if (pendingAutoConnect) {
            delay(350)
            onAuthenticatedReady()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (hasAccount) "مدیریت حساب URnetwork" else "راه‌اندازی و ساخت حساب URnetwork",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.serverName,
                    style = MaterialTheme.typography.labelMedium,
                    color = URNETWORK_ACCENT,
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
                if (!actions.isCoreAvailable()) {
                    Text(
                        text = "هسته URnetwork (liburnetwork.so) در این نسخه موجود نیست.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFEF4444),
                    )
                    return@Column
                }

                errorMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFEF4444),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x1AEF4444))
                            .padding(10.dp),
                    )
                }
                infoMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF10B981),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x1A10B981))
                            .padding(10.dp),
                    )
                }

                if (!hasAccount) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(cardColor)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "• حساب URnetwork رایگان است (۳۰ گیگ سهمیه روزانه) و بدون ایمیل و رمز ساخته می‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "• ترافیک از دستگاه ارائه‌دهندگان شبکه عبور می‌کند؛ برای کارهای حساس از HTTPS استفاده کنید.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = "• پس از ساخت، یک عبارت بازیابی دریافت می‌کنید که تنها راه بازیابی حساب است.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = "قوانین (ur.io/terms)",
                                color = URNETWORK_ACCENT,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { platform.openUri("https://ur.io/terms") },
                            )
                            Text(
                                text = "حریم خصوصی (ur.io/privacy)",
                                color = URNETWORK_ACCENT,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { platform.openUri("https://ur.io/privacy") },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy) { acceptedTerms = !acceptedTerms; errorMsg = null }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = acceptedTerms,
                            onCheckedChange = { if (!busy) { acceptedTerms = it; errorMsg = null } },
                        )
                        Text(
                            text = "قوانین استفاده و حریم خصوصی URnetwork را می‌پذیرم",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Button(
                        onClick = {
                            if (busy || !acceptedTerms) return@Button
                            busy = true
                            errorMsg = null
                            scope.launch {
                                val err = actions.createAccount()
                                if (err == null) {
                                    hasAccount = true
                                    accountName = actions.accountName()
                                    seed = actions.seedPhrase()
                                    UrnetworkRuntime.setHasAccount(true)
                                    infoMsg = "حساب ساخته شد" + if (prompt.autoConnectAfterAuth) " — در حال اتصال…" else ""
                                    // Refresh live countries asynchronously after onboarding.
                                    launch { runCatching { actions.syncServers() } }
                                    if (prompt.autoConnectAfterAuth) pendingAutoConnect = true
                                } else {
                                    errorMsg = err
                                }
                                busy = false
                            }
                        },
                        enabled = acceptedTerms && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = URNETWORK_ACCENT),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy && !showRestore) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text("ساخت حساب کاربری و اتصال", fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(cardColor)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "حساب فعال" + (accountName?.let { " — $it" }.orEmpty()),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        usage?.let { u ->
                            LinearProgressIndicator(progress = { u.fraction }, modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "مصرف امروز: ${formatUrnetworkBytes(u.used)} از ${formatUrnetworkBytes(u.total)} (باقی‌مانده: ${formatUrnetworkBytes(u.remaining)})",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("مسدودکنندهٔ تبلیغات و ردیاب", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = blocker,
                                onCheckedChange = {
                                    blocker = it
                                    actions.setBlocker(it)
                                },
                            )
                        }
                        if (showSeed) {
                            Text(
                                text = seed ?: "عبارت بازیابی ذخیره نشده است.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            seed?.let { s ->
                                OutlinedButton(
                                    onClick = {
                                        platform.copyToClipboard(s)
                                        platform.toast("عبارت بازیابی کپی شد")
                                    },
                                ) { Text("کپی عبارت بازیابی") }
                            }
                        } else {
                            OutlinedButton(onClick = { showSeed = true }) { Text("نمایش عبارت بازیابی") }
                        }
                        OutlinedButton(
                            onClick = {
                                if (busy) return@OutlinedButton
                                busy = true
                                scope.launch {
                                    val count = actions.syncServers()
                                    infoMsg = if (count > 0) "$count کشور در لیست سرورها به‌روزرسانی شد." else "به‌روزرسانی لیست کشورها انجام نشد."
                                    busy = false
                                }
                            },
                            enabled = !busy,
                        ) { Text("به‌روزرسانی لیست کشورها") }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardColor)
                        .clickable(enabled = !busy) { showRestore = !showRestore }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showRestore) "بستن ورود با عبارت بازیابی" else "ورود با عبارت بازیابی حساب قبلی",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(if (showRestore) "▲" else "▼", fontSize = 12.sp)
                }

                if (showRestore) {
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it },
                        label = { Text("عبارت بازیابی") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (busy || phrase.isBlank()) return@Button
                            busy = true
                            errorMsg = null
                            scope.launch {
                                val err = actions.restoreAccount(phrase)
                                if (err == null) {
                                    hasAccount = true
                                    accountName = actions.accountName()
                                    seed = actions.seedPhrase()
                                    UrnetworkRuntime.setHasAccount(true)
                                    showRestore = false
                                    infoMsg = "ورود با عبارت بازیابی انجام شد."
                                    launch { runCatching { actions.syncServers() } }
                                    if (prompt.autoConnectAfterAuth) pendingAutoConnect = true
                                } else {
                                    errorMsg = err
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && phrase.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("تأیید و ورود") }
                }

                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { if (!busy) onDismiss() }) {
                Text("بستن")
            }
        },
    )
}

internal fun formatUrnetworkBytes(bytes: Long): String {
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) {
        val tenths = (gb * 10.0).roundToInt()
        return "${tenths / 10}.${tenths % 10} گیگ"
    }
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    if (mb >= 1.0) return "${mb.roundToInt()} مگ"
    return "$bytes بایت"
}
