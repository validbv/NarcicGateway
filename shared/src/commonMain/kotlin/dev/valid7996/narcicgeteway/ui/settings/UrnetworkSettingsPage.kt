package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.launch

/**
 * Dedicated Settings page for managing the URnetwork account (free, 30 GB a day),
 * its daily data, exit location and the profile that connects through it.
 */
@Composable
fun UrnetworkSettingsPage(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val actions = LocalUrnetworkActions.current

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
                    text = "بخش مدیریت URnetwork در این حالت در دسترس نیست.",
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
        var locations by remember { mutableStateOf<List<UrnetworkLocationUi>>(emptyList()) }
        var selected by remember { mutableStateOf(actions.selectedLocation()) }
        var blocker by remember { mutableStateOf(actions.blockerEnabled()) }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<String?>(null) }
        var phrase by remember { mutableStateOf("") }
        var showRestore by remember { mutableStateOf(false) }
        var showSeed by remember { mutableStateOf(false) }
        var loading by remember { mutableStateOf(true) }

        fun refresh() {
            scope.launch {
                loading = true
                usage = actions.usage()
                locations = actions.locations()
                hasAccount = actions.hasAccount()
                accountName = actions.accountName()
                seed = actions.seedPhrase()
                selected = actions.selectedLocation()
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
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text(text = it, style = MaterialTheme.typography.bodyMedium)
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
                        text = "حساب ساخته شده است" + (accountName?.let { " — $it" }.orEmpty()),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (showSeed) {
                        Text(
                            text = seed ?: "عبارت بازیابی در این گوشی ذخیره نشده است.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "این عبارت را جایی امن نگه دارید؛ با آن می‌توانید حسابتان را روی گوشی دیگری برگردانید.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    } else {
                        OutlinedButton(onClick = { showSeed = true }) { Text("نمایش عبارت بازیابی") }
                    }
                    if (showRestore) {
                        TextField(
                            value = phrase,
                            onValueChange = { phrase = it },
                            label = { Text("عبارت بازیابی") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                if (busy) return@Button
                                busy = true
                                scope.launch {
                                    message = actions.restoreAccount(phrase)
                                        ?: "با عبارت بازیابی وارد شدید."
                                    busy = false
                                    showRestore = false
                                    refresh()
                                }
                            },
                            enabled = !busy && phrase.isNotBlank(),
                        ) { Text("ورود با عبارت بازیابی") }
                    } else {
                        OutlinedButton(onClick = { showRestore = true }) { Text("ورود با عبارت بازیابی") }
                    }
                } else {
                    Text(
                        text = "حساب URnetwork رایگان است و ۳۰ گیگ در روز می‌دهد. با ساخت حساب، قوانین URnetwork را می‌پذیرید (ur.io/terms).",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = {
                            if (busy) return@Button
                            busy = true
                            scope.launch {
                                message = actions.createAccount() ?: "حساب ساخته شد."
                                busy = false
                                refresh()
                            }
                        },
                        enabled = !busy,
                    ) { Text("ساخت حساب کاربری") }
                }
                if (busy) CircularProgressIndicator()
            }
        }

        SettingsGroup("مصرف روزانه") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading && usage == null) {
                    CircularProgressIndicator()
                } else if (usage != null) {
                    val u = usage!!
                    LinearProgressIndicator(progress = { u.fraction }, modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "مصرف شده: ${formatBytes(u.used)} از ${formatBytes(u.total)} — باقی‌مانده: ${formatBytes(u.remaining)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (u.pro) Text(text = "طرح Pro فعال است.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { refresh() }) { Text("به‌روزرسانی مصرف") }
                } else {
                    Text(text = "مصرف خوانده نشد.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { refresh() }) { Text("تلاش دوباره") }
                }
            }
        }

        SettingsGroup("مکان خروج") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LocationRow(
                    name = "بهترین مکان",
                    detail = "خودکار",
                    selected = selected == null,
                    onClick = {
                        actions.setLocation(null)
                        selected = null
                    },
                )
                if (loading && locations.isEmpty()) {
                    CircularProgressIndicator()
                } else {
                    locations.forEach { loc ->
                        LocationRow(
                            name = loc.name,
                            detail = "${loc.providers} ارائه‌دهنده",
                            selected = selected?.id == loc.id,
                            onClick = {
                                actions.setLocation(loc)
                                selected = loc
                            },
                        )
                    }
                }
                Text(
                    text = "همهٔ کشورها در صفحهٔ سرورها هم هستند — با انتخاب هر کشور، سرور همان کشور فعال می‌شود.",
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
                        scope.launch {
                            val count = actions.syncServers()
                            message = if (count > 0) "$count کشور در لیست سرورها آماده است."
                            else "لیست کشورها گرفته نشد؛ دوباره تلاش کنید."
                            busy = false
                            refresh()
                        }
                    },
                    enabled = !busy && hasAccount,
                ) { Text("افزودن همهٔ کشورها به لیست سرورها") }
            }
        }
    }
}

@Composable
private fun LocationRow(
    name: String,
    detail: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
        Text(text = detail, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return "%.1f گیگ".format(gb)
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    if (mb >= 1.0) return "%.0f مگ".format(mb)
    return "$bytes بایت"
}
