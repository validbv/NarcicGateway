package dev.valid7996.narcicgeteway.ui.urnetwork

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.launch

/**
 * Shared URnetwork account, daily quota, recovery seed, ad-blocker, and catalog sync panel,
 * rendered inside the URnetwork tab of EnginesScreen and UrnetworkSettingsPage.
 */
@Composable
fun UrnetworkManagementPanel(
    cardColor: Color,
    showExpandedConfig: Boolean = false,
) {
    val actions = LocalUrnetworkActions.current
    val platform = LocalPlatform.current
    val live by UrnetworkRuntime.live.collectAsStateWithLifecycle()

    if (actions == null) {
        Surface(
            color = URNETWORK_ACCENT.copy(alpha = 0.12f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "کنترلر URnetwork فعلاً فقط در نسخه اندروید فعال است.",
                style = MaterialTheme.typography.bodySmall,
                color = URNETWORK_ACCENT,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    if (!actions.isCoreAvailable()) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "هستهٔ URnetwork (liburnetwork.so) در این نسخهٔ برنامه موجود نیست.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }
        return
    }

    val scope = rememberCoroutineScope()
    var hasAccount by remember { mutableStateOf(actions.hasAccount()) }
    var accountName by remember { mutableStateOf(actions.accountName()) }
    var seed by remember { mutableStateOf(actions.seedPhrase()) }
    var usage by remember { mutableStateOf<UrnetworkUsageUi?>(null) }
    var blocker by remember { mutableStateOf(actions.blockerEnabled()) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var phrase by remember { mutableStateOf("") }
    var showRestore by remember { mutableStateOf(false) }
    var showSeed by remember { mutableStateOf(false) }
    var showOptions by remember { mutableStateOf(showExpandedConfig) }

    fun refresh() {
        scope.launch {
            loading = true
            hasAccount = actions.hasAccount()
            accountName = actions.accountName()
            seed = actions.seedPhrase()
            UrnetworkRuntime.setHasAccount(hasAccount)
            usage = if (hasAccount) actions.usage() else null
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    message?.let { msg ->
        Surface(
            color = Color(0x1A10B981),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF10B981),
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    errorMessage?.let { err ->
        Surface(
            color = Color(0x1AEF4444),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFEF4444),
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    if (live.phase != UrnetworkRuntime.Phase.IDLE) {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val statusText = when (live.phase) {
                    UrnetworkRuntime.Phase.STARTING -> "در حال راه‌اندازی هسته…"
                    UrnetworkRuntime.Phase.REGISTERING -> "در حال ثبت دستگاه در حساب…"
                    UrnetworkRuntime.Phase.FINDING ->
                        "یافتن ارائه‌دهنده‌ها: ${live.evaluating} بررسی · ${live.added}/${live.target.coerceAtLeast(1)} وصل"
                    UrnetworkRuntime.Phase.TESTING ->
                        "آزمایش عبور داده از ${live.added.coerceAtLeast(live.providers)} ارائه‌دهنده…"
                    UrnetworkRuntime.Phase.CONNECTED ->
                        "متصل از طریق ${maxOf(live.providers, live.added)} ارائه‌دهنده" +
                            (if (live.countries.isNotEmpty()) " (${live.countries.joinToString("، ")})" else "")
                    UrnetworkRuntime.Phase.RECOVERING -> "در حال بازیابی ارائه‌دهنده‌ها…"
                    UrnetworkRuntime.Phase.FAILED -> live.error ?: "اتصال برقرار نشد"
                    UrnetworkRuntime.Phase.IDLE -> ""
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = when (live.phase) {
                        UrnetworkRuntime.Phase.CONNECTED -> Color(0xFF10B981)
                        UrnetworkRuntime.Phase.FAILED -> Color(0xFFEF4444)
                        else -> URNETWORK_ACCENT
                    },
                )
                live.log.takeLast(3).forEach { ln ->
                    Text("· $ln", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    // Account & Daily Quota Card
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (hasAccount) {
                        "حساب فعال URnetwork" + (accountName?.let { " · $it" }.orEmpty())
                    } else {
                        "ساخت حساب رایگان (۳۰ گیگ روزانه)"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (hasAccount) {
                    TextButton(enabled = !loading, onClick = { refresh() }) {
                        Text(if (loading) "..." else "به‌روزرسانی")
                    }
                }
            }

            if (hasAccount) {
                usage?.let { u ->
                    Text(
                        text = "مصرف امروز: ${formatUrnetworkBytes(u.used)} از ${formatUrnetworkBytes(u.total)} — باقی‌مانده: ${formatUrnetworkBytes(u.remaining)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { u.fraction },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color = URNETWORK_ACCENT,
                        trackColor = Color.Gray.copy(alpha = 0.2f),
                    )
                    if (u.pro) {
                        Text("طرح Pro فعال است.", style = MaterialTheme.typography.labelSmall, color = Color(0xFF10B981))
                    }
                }

                if (showSeed) {
                    Text(
                        text = seed ?: "عبارت بازیابی در این دستگاه ذخیره نشده است.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        seed?.let { s ->
                            OutlinedButton(
                                onClick = {
                                    platform.copyToClipboard(s)
                                    platform.toast("عبارت بازیابی کپی شد")
                                },
                            ) { Text("کپی عبارت") }
                        }
                        OutlinedButton(onClick = { showSeed = false }) { Text("مخفی کردن") }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showSeed = true }) { Text("عبارت بازیابی") }
                        OutlinedButton(onClick = { showRestore = !showRestore }) {
                            Text(if (showRestore) "بستن بازیابی" else "تغییر حساب")
                        }
                    }
                }
            } else {
                Text(
                    text = "ساخت حساب نیازی به ایمیل و رمز ندارد و بلافاصله ۳۰ گیگابایت سهمیه روزانه رایگان فعال می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "قوانین (ur.io/terms)",
                        color = URNETWORK_ACCENT,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clickable { platform.openUri("https://ur.io/terms") },
                    )
                    Text(
                        text = "حریم خصوصی (ur.io/privacy)",
                        color = URNETWORK_ACCENT,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clickable { platform.openUri("https://ur.io/privacy") },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = !busy) { acceptedTerms = !acceptedTerms }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = acceptedTerms,
                        onCheckedChange = { if (!busy) acceptedTerms = it },
                    )
                    Text("قوانین و حریم خصوصی را می‌پذیرم", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = acceptedTerms && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = URNETWORK_ACCENT),
                        onClick = {
                            busy = true
                            errorMessage = null
                            message = null
                            scope.launch {
                                val err = actions.createAccount()
                                if (err == null) {
                                    message = "حساب URnetwork ساخته و فعال شد."
                                    refresh()
                                } else {
                                    errorMessage = err
                                }
                                busy = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("ساخت حساب رایگان") }
                    OutlinedButton(onClick = { showRestore = !showRestore }) { Text("بازیابی") }
                }
            }

            if (showRestore) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text("عبارت بازیابی (Seed Phrase)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    enabled = !busy && phrase.isNotBlank(),
                    onClick = {
                        busy = true
                        errorMessage = null
                        message = null
                        scope.launch {
                            val err = actions.restoreAccount(phrase)
                            if (err == null) {
                                message = "حساب URnetwork با موفقیت بازیابی شد."
                                showRestore = false
                                phrase = ""
                                refresh()
                            } else {
                                errorMessage = err
                            }
                            busy = false
                        }
                    },
                ) { Text("ورود با عبارت بازیابی") }
            }
            if (busy) CircularProgressIndicator(modifier = Modifier.size(22.dp))
        }
    }

    // Engine Options Card
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showOptions = !showOptions },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("تنظیمات هسته URnetwork", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = if (showOptions) "بستن" else "تنظیم",
                    color = URNETWORK_ACCENT,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            AnimatedVisibility(visible = showOptions) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("مسدودکننده تبلیغات و ردیاب", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = blocker,
                            onCheckedChange = {
                                blocker = it
                                actions.setBlocker(it)
                            },
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            message = null
                            errorMessage = null
                            scope.launch {
                                val count = actions.syncServers()
                                if (count > 0) {
                                    message = "$count کشور URnetwork به‌روزرسانی شد."
                                } else {
                                    errorMessage = "لیست کشورها دریافت نشد؛ فهرست پایه فعال است."
                                }
                                busy = false
                                refresh()
                            }
                        },
                    ) { Text("همگام‌سازی زنده کشورها") }
                }
            }
        }
    }
}
