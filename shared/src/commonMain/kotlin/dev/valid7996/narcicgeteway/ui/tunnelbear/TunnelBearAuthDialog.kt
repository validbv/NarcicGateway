package dev.valid7996.narcicgeteway.ui.tunnelbear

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearAccount
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.launch

val TUNNELBEAR_ACCENT = Color(0xFFEA7E20)

@Composable
fun TunnelBearAuthDialogHost(
    repository: ConfigRepository? = null,
    onAuthCompleteAndConnect: () -> Unit,
) {
    var activePrompt by remember { mutableStateOf<TunnelBearRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        TunnelBearRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    TunnelBearAuthDialog(
        prompt = prompt,
        repository = repository,
        onDismiss = { activePrompt = null },
        onReady = {
            val shouldConnect = prompt.autoConnectAfterAuth
            activePrompt = null
            if (shouldConnect) onAuthCompleteAndConnect()
        },
    )
}

@Composable
private fun TunnelBearAuthDialog(
    prompt: TunnelBearRuntime.AuthPromptRequest,
    repository: ConfigRepository? = null,
    onDismiss: () -> Unit,
    onReady: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accounts by TunnelBearRuntime.accounts.collectAsStateWithLifecycle()
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "ساخت پروفایل و احراز هویت TunnelBear",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.serverName,
                    style = MaterialTheme.typography.labelMedium,
                    color = TUNNELBEAR_ACCENT,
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
                prompt.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = reason,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                TunnelBearManagementContent(
                    cardColor = cardColor,
                    repository = repository,
                    showConnectionOptionsExpanded = false,
                    onSaved = {
                        if (prompt.autoConnectAfterAuth) {
                            onReady()
                        }
                    },
                )
            }
        },
        confirmButton = {
            if (accounts.isNotEmpty()) {
                Button(
                    onClick = onReady,
                    colors = ButtonDefaults.buttonColors(containerColor = TUNNELBEAR_ACCENT, contentColor = Color.White),
                ) {
                    Text(if (prompt.autoConnectAfterAuth) "اتصال" else "بستن")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف")
            }
        },
    )
}

@Composable
fun TunnelBearManagementContent(
    cardColor: Color,
    repository: ConfigRepository? = null,
    showConnectionOptionsExpanded: Boolean = false,
    onSaved: (TunnelBearAccount) -> Unit = {},
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val accounts by TunnelBearRuntime.accounts.collectAsStateWithLifecycle()
    val activeId by TunnelBearRuntime.activeAccountId.collectAsStateWithLifecycle()
    val splitTcp by TunnelBearRuntime.useSplitTcp.collectAsStateWithLifecycle()

    var editingId by remember { mutableStateOf<String?>(null) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var infoBanner by remember { mutableStateOf<String?>(null) }
    var guideExpanded by remember { mutableStateOf(accounts.isEmpty()) }
    var connectionOptionsExpanded by remember { mutableStateOf(showConnectionOptionsExpanded) }
    var ovpnCredPrompt by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(Unit) {
        TunnelBearRuntime.capturedSignUp.collect { (capturedUser, capturedPass) ->
            if (capturedUser.isNotBlank()) username = capturedUser
            if (capturedPass.isNotEmpty()) password = capturedPass
            errorText = null
            infoBanner = "ایمیل و رمز از صفحه ثبت‌نام وارد فرم شد. اگر ایمیل را تأیید کرده‌اید، دکمه «احراز هویت و ذخیره پروفایل» را بزنید."
        }
    }

    Surface(
        color = TUNNELBEAR_ACCENT.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, TUNNELBEAR_ACCENT.copy(alpha = 0.35f)),
    ) {
        Text(
            text = "برای اینکه ۴۷ کانفیگ TunnelBear از طریق احراز هویت متصل شوند، باید حداقل یک پروفایل حساب فعال TunnelBear داشته باشید. حساب ذخیره‌شده به‌صورت مشترک روی تمام سرورهای TunnelBear در موبایل و دسکتاپ اعمال می‌شود.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(12.dp),
        )
    }

    infoBanner?.let { banner ->
        Surface(
            color = Color(0xFF10B981).copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
        ) {
            Text(
                text = banner,
                color = Color(0xFF10B981),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    if (accounts.isNotEmpty()) {
        TunnelBearAccountsCard(
            cardColor = cardColor,
            accounts = accounts,
            activeId = activeId,
            onSelect = { TunnelBearRuntime.selectAccount(it.id) },
            onEdit = { acc ->
                editingId = acc.id
                username = acc.username
                password = acc.password
                errorText = null
            },
            onRemove = { acc ->
                if (editingId == acc.id) {
                    editingId = null
                    username = ""
                    password = ""
                }
                TunnelBearRuntime.removeAccount(acc.id)
            },
        )
        HorizontalDivider(Modifier.padding(vertical = 2.dp))
    } else {
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "هنوز پروفایل حساب TunnelBear ثبت نشده است. از بخش زیر وارد شوید یا یک حساب رایگان بسازید تا کانفیگ‌های TunnelBear فعال شوند.",
                style = MaterialTheme.typography.bodySmall,
                color = TUNNELBEAR_ACCENT,
                modifier = Modifier.padding(12.dp),
            )
        }
    }

    TunnelBearAccountFormCard(
        cardColor = cardColor,
        editing = editingId != null,
        hasAccounts = accounts.isNotEmpty(),
        username = username,
        password = password,
        errorText = errorText,
        onUsernameChange = { username = it; errorText = null },
        onPasswordChange = { password = it; errorText = null },
        onCreateAccount = {
            if (!platform.isComputer) {
                TunnelBearRuntime.openBrowserSignUp()
            } else {
                platform.openUri(TunnelBearBuiltInServers.SIGNUP_URL)
                infoBanner = "صفحه ثبت‌نام TunnelBear در مرورگر باز شد. پس از ثبت‌نام و تأیید ایمیل، ایمیل و رمز را اینجا وارد و ذخیره کنید."
            }
        },
        onOpenAccount = { platform.openUri(TunnelBearBuiltInServers.ACCOUNT_URL) },
        onCancelEdit = {
            editingId = null
            username = ""
            password = ""
            errorText = null
        },
        onSave = {
            runCatching {
                val saved = TunnelBearRuntime.saveAccount(
                    username = username,
                    password = password,
                    editId = editingId,
                )
                editingId = null
                username = ""
                password = ""
                errorText = null
                infoBanner = "پروفایل حساب TunnelBear ذخیره و فعال شد!"
                platform.toast("پروفایل TunnelBear ذخیره و فعال شد")
                onSaved(saved)
            }.onFailure {
                errorText = "ایمیل یا نام کاربری و رمز عبور معتبر وارد کنید"
            }
        },
    )

    TunnelBearGuideCard(
        cardColor = cardColor,
        expanded = guideExpanded,
        onToggle = { guideExpanded = !guideExpanded },
    )

    TunnelBearConnectionOptionsSection(
        cardColor = cardColor,
        expanded = connectionOptionsExpanded,
        onToggleExpanded = { connectionOptionsExpanded = !connectionOptionsExpanded },
        splitTcp = splitTcp,
        repository = repository,
        onToggleSplitTcp = { enabled ->
            TunnelBearRuntime.setUseSplitTcp(enabled)
            repository?.syncBuiltInTunnelBearServers()
        },
        onSyncBuiltIn = {
            val count = repository?.syncBuiltInTunnelBearServers() ?: 0
            platform.toast("۴۷ کانفیگ TunnelBear همگام‌سازی شد ($count)")
        },
        onImportOvpn = {
            val repo = repository ?: return@TunnelBearConnectionOptionsSection
            scope.launch {
                val picked = platform.pickFileBytes() ?: return@launch
                val text = picked.bytes.decodeToString()
                if (text.isBlank()) {
                    platform.toast("فایل انتخاب‌شده خالی یا نامعتبر است")
                    return@launch
                }
                when (val outcome = tryImportOvpnOrTunnelBearFile(repo, picked.name, text)) {
                    is OvpnFileImportOutcome.Imported -> {
                        val suffix = if (outcome.needsTunnelBearAuth) " — اکنون پروفایل حساب را ذخیره کنید" else ""
                        platform.toast("کانفیگ ${outcome.profile.name} اضافه شد$suffix")
                    }
                    is OvpnFileImportOutcome.PromptCredentials -> {
                        ovpnCredPrompt = outcome.text to outcome.name
                    }
                    is OvpnFileImportOutcome.InspectFailed -> {
                        platform.toast(outcome.error.message ?: "ساختار فایل .ovpn پشتیبانی نمی‌شود")
                    }
                    is OvpnFileImportOutcome.AddFailed -> {
                        platform.toast(outcome.error.message ?: "افزودن کانفیگ ناموفق بود")
                    }
                    OvpnFileImportOutcome.NotOvpn -> {
                        repo.importText(text)
                            .onSuccess { count -> platform.toast("$count کانفیگ اضافه شد") }
                            .onFailure { platform.toast(it.message ?: "فرمت فایل معتبر نیست") }
                    }
                }
            }
        },
    )

    ovpnCredPrompt?.let { (text, name) ->
        OvpnInlineCredentialDialog(
            profileName = name,
            onDismiss = { ovpnCredPrompt = null },
            onConfirm = { user, pass ->
                val repo = repository
                ovpnCredPrompt = null
                if (repo != null) {
                    repo.addOvpn(text, name = name, username = user, password = pass)
                        .onSuccess { platform.toast("کانفیگ ${it.name} اضافه شد") }
                        .onFailure { platform.toast(it.message ?: "افزودن کانفیگ ناموفق بود") }
                }
            },
        )
    }
}

@Composable
private fun TunnelBearAccountsCard(
    cardColor: Color,
    accounts: List<TunnelBearAccount>,
    activeId: String?,
    onSelect: (TunnelBearAccount) -> Unit,
    onEdit: (TunnelBearAccount) -> Unit,
    onRemove: (TunnelBearAccount) -> Unit,
) {
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "پروفایل‌های حساب TunnelBear (${accounts.size})",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            accounts.forEach { acc ->
                val selected = acc.id == activeId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) TUNNELBEAR_ACCENT.copy(alpha = 0.18f)
                            else MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
                        )
                        .clickable { onSelect(acc) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = acc.username,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                        Text(
                            text = if (selected) "پروفایل فعال" else "برای فعال‌سازی لمس کنید",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) TUNNELBEAR_ACCENT else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onEdit(acc) }) {
                            Text("ویرایش", fontSize = 11.sp)
                        }
                        IconButton(onClick = { onRemove(acc) }) {
                            Text("✕", fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TunnelBearAccountFormCard(
    cardColor: Color,
    editing: Boolean,
    hasAccounts: Boolean,
    username: String,
    password: String,
    errorText: String?,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onCreateAccount: () -> Unit,
    onOpenAccount: () -> Unit,
    onCancelEdit: () -> Unit,
    onSave: () -> Unit,
) {
    var showPassword by remember { mutableStateOf(false) }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = when {
                    editing -> "ویرایش پروفایل حساب TunnelBear"
                    hasAccounts -> "افزودن پروفایل جدید TunnelBear"
                    else -> "ورود یا ساخت پروفایل جدید TunnelBear"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedTextField(
                value = username,
                onValueChange = onUsernameChange,
                label = { Text("ایمیل یا نام کاربری حساب TunnelBear") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = onPasswordChange,
                label = { Text("رمز عبور") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showPassword = !showPassword }) {
                        Text(if (showPassword) "مخفی" else "نمایش", fontSize = 11.sp)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            errorText?.let { err ->
                Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (editing) {
                    OutlinedButton(
                        onClick = onCancelEdit,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("لغو ویرایش")
                    }
                }
                Button(
                    onClick = onSave,
                    enabled = username.isNotBlank() && password.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = TUNNELBEAR_ACCENT, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (editing) "به‌روزرسانی پروفایل" else "احراز هویت و ذخیره پروفایل")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCreateAccount,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("ساخت حساب رایگان", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenAccount,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("حساب من در سایت", fontSize = 12.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun TunnelBearGuideCard(
    cardColor: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "راهنمای ساخت حساب و فعال‌سازی کانفیگ‌ها",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = TUNNELBEAR_ACCENT,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "۱. در صورت باز نشدن سایت TunnelBear، ابتدا یک کانفیگ فعال را متصل کنید.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "۲. روی «ساخت حساب رایگان» بزنید (در موبایل مستقیماً داخل برنامه باز می‌شود)، با ایمیل واقعی ثبت‌نام کنید و لینک تأیید ایمیل را باز کنید.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "۳. همان ایمیل و رمز را در بخش بالا ذخیره کنید تا احراز هویت روی همه ۴۷ کانفیگ TunnelBear انجام شود.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TunnelBearConnectionOptionsSection(
    cardColor: Color,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    splitTcp: Boolean,
    repository: ConfigRepository?,
    onToggleSplitTcp: (Boolean) -> Unit,
    onSyncBuiltIn: () -> Unit,
    onImportOvpn: () -> Unit,
) {
    val profiles = repository?.profiles?.collectAsStateWithLifecycle()?.value
    val tbCount = profiles?.count { it.isTunnelBear } ?: TunnelBearBuiltInServers.LOCATIONS.size

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (expanded) "بستن تنظیمات اتصال (TCP 7011 / سرورها)" else "تنظیمات اتصال TunnelBear (TCP 7011 / سرورها)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = if (expanded) "▲" else "▼",
                    style = MaterialTheme.typography.labelMedium,
                    color = TUNNELBEAR_ACCENT,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "حالت ضدفیلتر TCP 7011 (Split Relay)",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (splitTcp) {
                                    "تکه‌تکه‌سازی دست‌تکان TLS روی TCP 7011 + انتخاب IP سالم (مناسب ایران)"
                                } else {
                                    "اتصال مستقیم UDP 443 (مناسب خارج از کشور)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = splitTcp,
                            onCheckedChange = onToggleSplitTcp,
                        )
                    }

                    if (repository != null) {
                        Text(
                            text = "کانفیگ‌های TunnelBear موجود: $tbCount سرور",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onSyncBuiltIn,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("بازسازی ۴۷ سرور", fontSize = 11.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onImportOvpn,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("افزودن فایل .ovpn", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OvpnInlineCredentialDialog(
    profileName: String,
    onDismiss: () -> Unit,
    onConfirm: (username: String?, password: String?) -> Unit,
) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        title = { Text("نام کاربری و رمز OpenVPN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "کانفیگ $profileName نیاز به نام کاربری و رمز دارد:",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it },
                    label = { Text("نام کاربری") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    label = { Text("رمز عبور") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(user.trim().ifBlank { null }, pass.ifEmpty { null }) },
            ) {
                Text("افزودن")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        },
    )
}
