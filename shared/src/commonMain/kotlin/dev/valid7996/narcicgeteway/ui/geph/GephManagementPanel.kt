package dev.valid7996.narcicgeteway.ui.geph

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.geph.GephBuiltInServers
import dev.valid7996.narcicgeteway.domain.geph.GephLevel
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.geph.LocalGephActions
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

val GEPH_ACCENT = Color(0xFF6366F1)

@Composable
fun GephManagementPanel(
    cardColor: Color,
    repository: ConfigRepository,
    showAdvancedExpanded: Boolean = false,
) {
    val actions = LocalGephActions.current
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()

    val hasAccount by GephRuntime.hasAccount.collectAsStateWithLifecycle()
    val info by GephRuntime.accountInfo.collectAsStateWithLifecycle()
    val exits by GephRuntime.exits.collectAsStateWithLifecycle()
    val allowDirect by GephRuntime.allowDirect.collectAsStateWithLifecycle()
    val busy by GephRuntime.busy.collectAsStateWithLifecycle()
    val regProgress by GephRuntime.registrationProgress.collectAsStateWithLifecycle()
    val statusDetail by GephRuntime.statusDetail.collectAsStateWithLifecycle()

    val binaryAvailable = remember(actions) { actions?.isBinaryAvailable() == true }
    var secretInput by rememberSaveable { mutableStateOf("") }
    var legacyUser by rememberSaveable { mutableStateOf("") }
    var legacyPass by rememberSaveable { mutableStateOf("") }
    var showLegacy by rememberSaveable { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }
    var optionsExpanded by rememberSaveable { mutableStateOf(showAdvancedExpanded) }
    var message by remember { mutableStateOf<String?>(null) }

    val secretPreview = remember(hasAccount, actions) {
        if (hasAccount) actions?.currentSecret() else null
    }
    val level = info?.level() ?: GephLevel.FREE

    LaunchedEffect(binaryAvailable, actions) {
        if (!binaryAvailable || actions == null) return@LaunchedEffect
        scope.launch(Dispatchers.IO) {
            if (exits.isEmpty()) actions.syncExits()
            if (hasAccount) actions.refreshAccountInfo()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!binaryAvailable) {
            Surface(
                color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "موتور Geph در این بیلد محلی موجود نیست؛ در بیلد کامل گیتهاب (اندروید و دسکتاپ) به‌صورت خودکار فعال است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Account & quota card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (hasAccount) "حساب فعال Geph" else "حساب رایگان بدون ایمیل",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    if (hasAccount) {
                        Surface(
                            color = if (level == GephLevel.PLUS) Color(0xFFF59E0B).copy(alpha = 0.18f) else GEPH_ACCENT.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = if (level == GephLevel.PLUS) "Geph Plus" else "رایگان",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (level == GephLevel.PLUS) Color(0xFFD97706) else GEPH_ACCENT,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                if (!hasAccount) {
                    Text(
                        text = "بدون نیاز به ایمیل یا رمز؛ با زدن «ساخت حساب رایگان» (یا هنگام اولین اتصال) یک کد حساب اختصاصی روی دستگاه ساخته می‌شود.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            if (actions == null || busy) return@Button
                            message = "در حال ساخت حساب رایگان Geph... (فقط بار اول، حدود یک دقیقه)"
                            scope.launch {
                                val res = actions.registerFreeAccount()
                                message = res.fold(
                                    onSuccess = { "حساب رایگان Geph با موفقیت ساخته شد." },
                                    onFailure = { "ساخت حساب ناموفق بود: ${it.message.orEmpty().take(120)}" },
                                )
                            }
                        },
                        enabled = binaryAvailable && !busy && actions != null,
                        colors = ButtonDefaults.buttonColors(containerColor = GEPH_ACCENT, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy && regProgress != null) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("در حال ساخت... ${regProgress}%", fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("ساخت حساب رایگان", fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (regProgress != null) {
                        LinearProgressIndicator(
                            progress = { (regProgress ?: 0) / 100f },
                            color = GEPH_ACCENT,
                            trackColor = GEPH_ACCENT.copy(alpha = 0.16f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    HorizontalDivider()

                    Text(
                        text = "یا ورود با کد حساب Geph (۱۶ تا ۴۰ رقم):",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = secretInput,
                            onValueChange = { secretInput = it.take(64) },
                            placeholder = { Text("1234 5678 9012 3456 ...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                if (actions == null || busy) return@Button
                                message = null
                                scope.launch {
                                    actions.signInWithSecret(secretInput)
                                        .onSuccess {
                                            secretInput = ""
                                            message = "وارد حساب Geph شدید."
                                        }
                                        .onFailure { err ->
                                            message = err.message ?: "ورود ناموفق بود"
                                        }
                                }
                            },
                            enabled = binaryAvailable && !busy && GephBuiltInServers.normalizeSecret(secretInput) != null,
                            colors = ButtonDefaults.buttonColors(containerColor = GEPH_ACCENT, contentColor = Color.White),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ورود با کد")
                        }
                        TextButton(onClick = { showLegacy = !showLegacy }) {
                            Text(if (showLegacy) "بستن Geph 4" else "حساب Geph 4")
                        }
                    }

                    if (showLegacy) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = legacyUser,
                                    onValueChange = { legacyUser = it },
                                    label = { Text("Username") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = legacyPass,
                                    onValueChange = { legacyPass = it },
                                    label = { Text("Password") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                if (actions == null || busy) return@OutlinedButton
                                message = null
                                scope.launch {
                                    actions.signInLegacy(legacyUser, legacyPass)
                                        .onSuccess {
                                            legacyPass = ""
                                            message = "وارد حساب Geph شدید."
                                        }
                                        .onFailure { err ->
                                            message = err.message ?: "ورود ناموفق بود"
                                        }
                                }
                            },
                            enabled = binaryAvailable && !busy && legacyUser.isNotBlank() && legacyPass.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("ورود با نام کاربری Geph 4")
                        }
                    }
                } else {
                    val uid = info?.userId?.takeIf { it > 0L }
                    val quota = info?.usageSummaryText()
                    val subtitle = buildList {
                        if (uid != null) add("شناسه $uid")
                        if (quota != null) add("مصرف: $quota")
                        else if (level == GephLevel.FREE) add("حساب رایگان · کشورهای پایه")
                    }.joinToString(" · ")
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    info?.let { i ->
                        val limit = i.bwLimitMb
                        val used = i.bwUsedMb
                        if (limit != null && limit > 0 && used != null) {
                            val ratio = (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { ratio },
                                color = if (ratio > 0.9f) Color(0xFFEF4444) else GEPH_ACCENT,
                                trackColor = GEPH_ACCENT.copy(alpha = 0.16f),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    if (!secretPreview.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "کد حساب",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GEPH_ACCENT,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        Text(
                                            text = if (showSecret) GephBuiltInServers.formatSecret(secretPreview) else "•••• •••• •••• ••••",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(onClick = { showSecret = !showSecret }) {
                                        Text(if (showSecret) "پنهان" else "نمایش", fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = {
                                            platform.copyToClipboard(secretPreview)
                                            platform.toast("کد حساب Geph کپی شد")
                                        },
                                    ) {
                                        Text("کپی", fontSize = 12.sp, color = GEPH_ACCENT)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (actions == null || busy) return@OutlinedButton
                                scope.launch {
                                    actions.refreshAccountInfo()
                                        .onSuccess { message = "وضعیت حساب به‌روزرسانی شد" }
                                        .onFailure { err -> message = err.message ?: "خطا در بررسی حساب" }
                                }
                            },
                            enabled = binaryAvailable && !busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("بررسی حساب")
                        }
                        OutlinedButton(
                            onClick = {
                                if (actions == null || busy) return@OutlinedButton
                                scope.launch {
                                    actions.logoutAccount()
                                    message = "حساب Geph از این دستگاه حذف شد"
                                }
                            },
                            enabled = !busy,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFEF4444)),
                        ) {
                            Text("حذف حساب")
                        }
                    }
                }
            }
        }

        // Connection tuning card (`allowDirect`)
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
                        .clickable { optionsExpanded = !optionsExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "تنظیمات اتصال Geph5",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (optionsExpanded) "بستن" else if (allowDirect) "اتصال مستقیم روشن" else "فقط پل‌ها",
                        color = GEPH_ACCENT,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (optionsExpanded) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("اتصال مستقیم به سرور (سریع‌تر)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(
                                "هم‌زمان با پل‌ها امتحان می‌شود و سریع‌ترین مسیر انتخاب می‌گردد. در صورت مسدودیت، پل‌ها به‌صورت خودکار جایگزین می‌شوند.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = allowDirect,
                            onCheckedChange = { checked -> GephRuntime.setAllowDirect(checked) },
                        )
                    }
                }
            }
        }

        val bannerText = statusDetail ?: message
        if (!bannerText.isNullOrBlank()) {
            Surface(
                color = GEPH_ACCENT.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, GEPH_ACCENT.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = bannerText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }
    }
}
