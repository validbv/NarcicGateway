package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import dev.valid7996.narcicgeteway.domain.config.UrnetworkBuiltInServers
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import dev.valid7996.narcicgeteway.ui.urnetwork.URNETWORK_ACCENT
import dev.valid7996.narcicgeteway.ui.urnetwork.formatUrnetworkBytes
import kotlinx.coroutines.launch

/**
 * Dedicated Settings page for managing the URnetwork account (free, 30 GB a day),
 * live provider window status, daily data balance, exit country list, and blocker toggle.
 */
@Composable
fun UrnetworkSettingsPage(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val actions = LocalUrnetworkActions.current
    val platform = LocalPlatform.current
    val live by UrnetworkRuntime.live.collectAsStateWithLifecycle()

    SettingsPageScaffold(
        title = "URnetwork",
        subtitle = "حساب URnetwork، سهمیه روزانه و مکان خروج",
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        if (actions == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "بخش مدیریت URnetwork فعلاً فقط در نسخه اندروید فعال است.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return@SettingsPageScaffold
        }

        val scope = rememberCoroutineScope()
        var hasAccount by remember { mutableStateOf(actions.hasAccount()) }
        var accountName by remember { mutableStateOf(actions.accountName()) }
        var seed by remember { mutableStateOf(actions.seedPhrase()) }
        var usage by remember { mutableStateOf<UrnetworkUsageUi?>(null) }
        var locations by remember {
            mutableStateOf(
                UrnetworkBuiltInServers.CURATED.map {
                    UrnetworkLocationUi(id = it.id, code = it.code, name = it.name, providers = it.providers)
                },
            )
        }
        var selected by remember { mutableStateOf(actions.selectedLocation()) }
        var blocker by remember { mutableStateOf(actions.blockerEnabled()) }
        var acceptedTerms by remember { mutableStateOf(false) }
        var query by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        var errorMessage by remember { mutableStateOf<String?>(null) }
        var phrase by remember { mutableStateOf("") }
        var showRestore by remember { mutableStateOf(false) }
        var showSeed by remember { mutableStateOf(false) }
        var loading by remember { mutableStateOf(false) }

        fun refresh() {
            scope.launch {
                loading = true
                hasAccount = actions.hasAccount()
                accountName = actions.accountName()
                seed = actions.seedPhrase()
                selected = actions.selectedLocation()
                UrnetworkRuntime.setHasAccount(hasAccount)
                val fetchedLocs = actions.locations()
                if (fetchedLocs.isNotEmpty()) {
                    locations = fetchedLocs
                }
                if (hasAccount) {
                    usage = actions.usage()
                } else {
                    usage = null
                }
                loading = false
            }
        }

        LaunchedEffect(Unit) { refresh() }

        if (!actions.isCoreAvailable()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "هستهٔ URnetwork در این نسخهٔ برنامه نیست.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            return@SettingsPageScaffold
        }

        message?.let {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x1A10B981))
                    .padding(12.dp),
            ) {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = Color(0xFF10B981))
            }
        }
        errorMessage?.let {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x1AEF4444))
                    .padding(12.dp),
            ) {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFEF4444))
            }
        }

        if (live.phase != UrnetworkRuntime.Phase.IDLE) {
            SettingsGroup("وضعیت اتصال زنده") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val statusText = when (live.phase) {
                        UrnetworkRuntime.Phase.STARTING -> "در حال راه‌اندازی هسته…"
                        UrnetworkRuntime.Phase.REGISTERING -> "در حال ثبت دستگاه در حساب…"
                        UrnetworkRuntime.Phase.FINDING ->
                            "یافتن ارائه‌دهنده‌ها: ${live.evaluating} در حال بررسی · ${live.added} از ${live.target.coerceAtLeast(1)} وصل"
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
                    if (live.log.isNotEmpty()) {
                        live.log.takeLast(4).forEach { ln ->
                            Text("· $ln", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        SettingsGroup("حساب URnetwork") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (hasAccount) {
                    Text(
                        text = "حساب فعال است" + (accountName?.let { " — $it" }.orEmpty()),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (showSeed) {
                        Text(
                            text = seed ?: "عبارت بازیابی در این گوشی ذخیره نشده است.",
                            style = MaterialTheme.typography.bodyMedium,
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
                        Text(
                            text = "این عبارت را جایی امن نگه دارید؛ با آن می‌توانید حسابتان را روی گوشی دیگری برگردانید.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        OutlinedButton(onClick = { showSeed = true }) { Text("نمایش عبارت بازیابی") }
                    }
                    if (showRestore) {
                        OutlinedTextField(
                            value = phrase,
                            onValueChange = { phrase = it },
                            label = { Text("عبارت بازیابی") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (busy) return@Button
                                    busy = true
                                    errorMessage = null
                                    message = null
                                    scope.launch {
                                        val err = actions.restoreAccount(phrase)
                                        if (err == null) {
                                            message = "با عبارت بازیابی وارد شدید."
                                            showRestore = false
                                            refresh()
                                        } else {
                                            errorMessage = err
                                        }
                                        busy = false
                                    }
                                },
                                enabled = !busy && phrase.isNotBlank(),
                            ) { Text("ورود با عبارت بازیابی") }
                            OutlinedButton(onClick = { showRestore = false }) { Text("انصراف") }
                        }
                    } else {
                        OutlinedButton(onClick = { showRestore = true }) { Text("تغییر یا بازیابی حساب") }
                    }
                } else {
                    Text(
                        text = "حساب URnetwork رایگان است و ۳۰ گیگ سهمیه روزانه می‌دهد (بدون نیاز به ایمیل و رمز عبور).",
                        style = MaterialTheme.typography.bodyMedium,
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
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = acceptedTerms,
                            onCheckedChange = { if (!busy) acceptedTerms = it },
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
                            errorMessage = null
                            message = null
                            scope.launch {
                                val err = actions.createAccount()
                                if (err == null) {
                                    message = "حساب URnetwork ساخته شد."
                                    refresh()
                                } else {
                                    errorMessage = err
                                }
                                busy = false
                            }
                        },
                        enabled = acceptedTerms && !busy,
                    ) { Text("ساخت حساب کاربری") }

                    if (showRestore) {
                        OutlinedTextField(
                            value = phrase,
                            onValueChange = { phrase = it },
                            label = { Text("عبارت بازیابی") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                if (busy || phrase.isBlank()) return@Button
                                busy = true
                                errorMessage = null
                                scope.launch {
                                    val err = actions.restoreAccount(phrase)
                                    if (err == null) {
                                        message = "با عبارت بازیابی وارد شدید."
                                        showRestore = false
                                        refresh()
                                    } else {
                                        errorMessage = err
                                    }
                                    busy = false
                                }
                            },
                            enabled = !busy && phrase.isNotBlank(),
                        ) { Text("ورود با عبارت بازیابی") }
                    } else {
                        OutlinedButton(onClick = { showRestore = true }) { Text("ورود با عبارت بازیابی") }
                    }
                }
                if (busy) CircularProgressIndicator(modifier = Modifier.size(24.dp))
            }
        }

        if (hasAccount) {
            SettingsGroup("مصرف روزانه") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (loading && usage == null) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    } else if (usage != null) {
                        val u = usage!!
                        LinearProgressIndicator(progress = { u.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "مصرف شده: ${formatUrnetworkBytes(u.used)} از ${formatUrnetworkBytes(u.total)} — باقی‌مانده: ${formatUrnetworkBytes(u.remaining)}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (u.pro) Text(text = "طرح Pro فعال است.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { refresh() }) { Text("به‌روزرسانی مصرف") }
                    } else {
                        Text(text = "اطلاعات مصرف فعلاً در دسترس نیست.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(onClick = { refresh() }) { Text("تلاش دوباره") }
                    }
                }
            }
        }

        SettingsGroup("مکان خروج") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("جستجوی کشور") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LocationRow(
                    countryCode = null,
                    name = "بهترین مکان (خودکار)",
                    detail = "سریع‌ترین ارائه‌دهنده",
                    selected = selected == null,
                    onClick = {
                        actions.setLocation(null)
                        selected = null
                    },
                )
                val q = query.trim().lowercase()
                val shown = locations.filter { l ->
                    q.isEmpty() || l.name.lowercase().contains(q) || l.code.lowercase().contains(q)
                }
                shown.forEach { loc ->
                    LocationRow(
                        countryCode = loc.code,
                        name = loc.name,
                        detail = if (loc.providers > 0) "${loc.providers} ارائه‌دهنده" else loc.code.uppercase(),
                        selected = selected?.id == loc.id || selected?.code.equals(loc.code, ignoreCase = true),
                        onClick = {
                            actions.setLocation(loc)
                            selected = loc
                        },
                    )
                }
                if (loading) CircularProgressIndicator(modifier = Modifier.size(22.dp))
                Text(
                    text = "همهٔ کشورها در صفحهٔ سرورها (گروه URnetwork) هم قرار دارند و با انتخاب هر کدام، سرور همان کشور فعال می‌شود.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        SettingsGroup("تنظیمات") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(text = "مسدودکنندهٔ تبلیغات و ردیاب", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = blocker,
                        onCheckedChange = {
                            blocker = it
                            actions.setBlocker(it)
                        },
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        message = null
                        errorMessage = null
                        scope.launch {
                            val count = actions.syncServers()
                            if (count > 0) {
                                message = "$count کشور در لیست سرورها به‌روزرسانی شد."
                            } else {
                                errorMessage = "لیست کشورها گرفته نشد؛ از فهرست پایه استفاده می‌شود."
                            }
                            busy = false
                            refresh()
                        }
                    },
                    enabled = !busy,
                ) { Text("به‌روزرسانی همهٔ کشورها در لیست سرورها") }
            }
        }
    }
}

@Composable
private fun LocationRow(
    countryCode: String?,
    name: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) URNETWORK_ACCENT.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f),
        ) {
            if (countryCode != null) {
                FlagBadge(countryCode = countryCode, size = 26.dp)
            } else {
                Box(modifier = Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                    Text(text = "🌐", style = MaterialTheme.typography.titleMedium)
                }
            }
            Column {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
                Text(text = detail, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (selected) {
            Text(
                text = "✓",
                color = URNETWORK_ACCENT,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
