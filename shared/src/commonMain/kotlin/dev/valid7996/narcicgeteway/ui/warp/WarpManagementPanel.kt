package dev.valid7996.narcicgeteway.ui.warp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import kotlinx.coroutines.launch

val WARP_ACCENT = Color(0xFFF38020)

private data class WarpChoice(val id: String, val title: String, val hint: String)

private val FIREWALL_CHOICES = listOf(
    WarpChoice(WarpProfile.FIREWALL_AUTO, "خودکار", "فیلتر شبکه و اپراتور خودکار تشخیص داده می‌شود."),
    WarpChoice(WarpProfile.FIREWALL_IRANCELL, "ایرانسل", "مسیرها و ترتیب مناسب شبکه ایرانسل."),
    WarpChoice(WarpProfile.FIREWALL_MCI, "همراه اول", "تنظیم‌شده برای فایروال همراه اول (MASQUE HTTP/2)."),
)

private val RECIPE_CHOICES = listOf(
    WarpChoice(WarpProfile.RECIPE_MASQUE_H2, "MASQUE · HTTP/2", "پیش‌فرض پایدار؛ ترافیک داخل TLS/HTTP2 پنهان می‌شود."),
    WarpChoice(WarpProfile.RECIPE_MASQUE_H3, "MASQUE · HTTP/3", "اتصال سریع QUIC روی IPv4."),
    WarpChoice(WarpProfile.RECIPE_MASQUE_H3_OVER_H2, WarpProfile.H3_NEW_METHOD_LABEL, "روش جدید کپسوله‌سازی HTTP/3 روی حامل HTTP/2."),
    WarpChoice(WarpProfile.RECIPE_MASQUE_H3_EXPERIMENTAL, "MASQUE · HTTP/3 (آزمایشی)", "تأیید واقعی ترافیک تونل روی QUIC پیش از تحویل."),
    WarpChoice(WarpProfile.RECIPE_MASQUE_H2_SPLIT, "MASQUE · HTTP/2 (تکه‌کردن Hello)", "تکه‌تکه‌کردن ClientHello روی TCP/TLS ضد فیلتر."),
    WarpChoice(WarpProfile.RECIPE_MASQUE_H2_SAVED, "MASQUE · HTTP/2 (آی‌پی‌های ذخیره‌شده)", "استفاده از آی‌پی‌های تمیز قبلی بدون اسکن مجدد."),
    WarpChoice(WarpProfile.RECIPE_WOW_ANY, "WARP-in-WARP", "دو تونل تو در توی WARP روی IPv4 و IPv6 برای خطوط سخت."),
    WarpChoice(WarpProfile.RECIPE_WOW_V6, "WARP-in-WARP · IPv6", "WARP داخل WARP فقط روی IPv6."),
    WarpChoice(WarpProfile.RECIPE_WARP_ANY, "WireGuard (کلاسیک)", "WireGuard استاندارد روی IPv4 و IPv6."),
    WarpChoice(WarpProfile.RECIPE_WARP_V6, "WireGuard · IPv6", "WireGuard فقط روی IPv6."),
    WarpChoice(WarpProfile.RECIPE_AUTO, "خودکار (هوشمند)", "انتخاب بهترین روش متناسب با شبکه فعلی."),
)

private val SCAN_CHOICES = listOf(
    WarpChoice(WarpProfile.SCAN_TURBO, "سریع", "اسکن کوتاه و اتصال سریع‌تر."),
    WarpChoice(WarpProfile.SCAN_BALANCED, "متعادل", "تعادل بین سرعت اتصال و پوشش آی‌پی‌های تمیز."),
    WarpChoice(WarpProfile.SCAN_THOROUGH, "دقیق", "بررسی آی‌پی‌های بیشتر؛ زمان اتصال کمی بیشتر."),
    WarpChoice(WarpProfile.SCAN_IRONCLAD, "تضمین‌شده (Ironclad)", "تست کامل تونل و HTTP واقعی روی هر کاندیدا."),
)

private val KEY_FETCH_CHOICES = listOf(
    WarpChoice(WarpProfile.KEY_AUTO, "خودکار", "تلاش OOB و در صورت نیاز رله، ECH و تکه‌کردن ClientHello."),
    WarpChoice(WarpProfile.KEY_OOB, "فقط OOB", "ارسال بایت اضطراری TCP برای ثبت بدون دخالت فیلتر."),
    WarpChoice(WarpProfile.KEY_ECH, "ECH", "ثبت کلید از طریق Encrypted Client Hello روی لبه کلودفلر."),
    WarpChoice(WarpProfile.KEY_FRAGMENT, "تکه‌کردن ClientHello", "تکه‌تکه‌کردن TLS هنگام ثبت کلید WARP."),
    WarpChoice(WarpProfile.KEY_EXTERNAL, "شبکه فعلی", "اتصال مستقیم به API بدون دستکاری TLS."),
)

private val H2_OBFS_CHOICES = listOf(
    WarpChoice(WarpProfile.H2_OBFS_UNCHANGED, "بدون تغییر", "استفاده از پروفایل مبهم‌سازی اصلی."),
    WarpChoice("light", "سبک", "سربار کمتر روی HTTP/2."),
    WarpChoice("off", "خاموش", "حداکثر سرعت و کمترین مصرف CPU."),
)

private val H2_FRAG_CHOICES = listOf(
    WarpChoice(WarpProfile.H2_FRAG_AUTO, "خودکار", "بر اساس روش اتصال انتخاب‌شده."),
    WarpChoice(WarpProfile.H2_FRAG_ON, "روشن", "همیشه ClientHello روی HTTP/2 تکه می‌شود."),
    WarpChoice(WarpProfile.H2_FRAG_OFF, "خاموش", "بدون تکه‌کردن ClientHello (سریع‌ترین حالت)."),
)

private val H2_FP_CHOICES = listOf(
    WarpChoice(WarpProfile.H2_FP_DEFAULT, "پیش‌فرض", "اثر انگشت استاندارد هسته."),
    WarpChoice("chrome", "Chrome", "مشابه مرورگر کروم."),
    WarpChoice("firefox", "Firefox", "مشابه مرورگر فایرفاکس."),
    WarpChoice("safari", "Safari / iPhone", "مشابه سافاری و آیفون."),
    WarpChoice("android", "Android", "مشابه اپلیکیشن اندروید."),
    WarpChoice("random", "تصادفی", "تغییر تصادفی در هر اتصال."),
)

private val IP_CHOICES = listOf(
    WarpChoice(WarpProfile.MASQUE_IP_AUTO, "خودکار", "انتخاب خودکار IPv4/IPv6 طبق روش اتصال."),
    WarpChoice("v4", "فقط IPv4", "محدود به آدرس‌های IPv4."),
    WarpChoice("v6", "فقط IPv6", "در شبکه‌های دارای IPv6."),
    WarpChoice("both", "هر دو (Dual)", "تلاش روی IPv4 و IPv6."),
)

@Composable
fun WarpManagementPanel(
    cardColor: Color,
    showAdvancedExpanded: Boolean = false,
) {
    val actions = LocalWarpActions.current
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()

    val coreAvailable by WarpRuntime.coreAvailable.collectAsStateWithLifecycle()
    val settings by WarpRuntime.settings.collectAsStateWithLifecycle()
    val identity by WarpRuntime.identity.collectAsStateWithLifecycle()
    val lastConnect by WarpRuntime.lastConnect.collectAsStateWithLifecycle()
    val learnedPath by WarpRuntime.learnedPath.collectAsStateWithLifecycle()
    val statusDetail by WarpRuntime.statusDetail.collectAsStateWithLifecycle()
    val busy by WarpRuntime.busy.collectAsStateWithLifecycle()

    var advancedExpanded by rememberSaveable { mutableStateOf(showAdvancedExpanded) }
    var activePickerTitle by remember { mutableStateOf<String?>(null) }
    var activePickerChoices by remember { mutableStateOf<List<WarpChoice>>(emptyList()) }
    var activePickerSelected by remember { mutableStateOf("") }
    var activePickerOnSelect by remember { mutableStateOf<(String) -> Unit>({}) }

    LaunchedEffect(Unit) {
        actions?.refreshState()
    }

    fun update(block: (WarpProfile) -> WarpProfile) {
        if (actions != null) actions.updateSettings(block)
        else WarpRuntime.updateSettings(block)
    }

    fun openPicker(
        title: String,
        choices: List<WarpChoice>,
        selectedId: String,
        onSelect: (String) -> Unit,
    ) {
        activePickerTitle = title
        activePickerChoices = choices
        activePickerSelected = selectedId
        activePickerOnSelect = onSelect
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!coreAvailable) {
            Surface(
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "هسته به‌روز Cloudflare WARP هنوز در این بیلد جای‌گذاری نشده است. پس از اجرای Workflow بیلد بومی یا قراردادن هسته، مستقیم متصل می‌شود.",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Status & Last Connect Card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, WARP_ACCENT.copy(alpha = 0.30f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(if (identity.enrolled) Color(0xFF10B981) else WARP_ACCENT),
                        )
                        Text(
                            text = "Cloudflare WARP (هسته به‌روز)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = WARP_ACCENT.copy(alpha = 0.16f),
                    ) {
                        Text(
                            text = settings.recipeShortLabel(),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WARP_ACCENT,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                val lastDesc = lastConnect.describe()
                Text(
                    text = when {
                        !statusDetail.isNullOrBlank() -> statusDetail.orEmpty()
                        lastDesc.isNotBlank() -> "آخرین اتصال موفق: $lastDesc"
                        identity.enrolled -> "هویت WARP آماده است؛ برای اتصال یک سرور یا حالت مستقیم را انتخاب کنید."
                        else -> "پشتیبانی از MASQUE HTTP/2، HTTP/3 جدید، WARP-in-WARP و Psiphon روی WARP"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (settings.usesCleanH2 && learnedPath.cleanH2Peers.isNotEmpty()) {
                    Text(
                        text = "آی‌پی‌های تمیز HTTP/2: ${learnedPath.cleanH2Peers.take(3).joinToString(", ")}",
                        fontSize = 11.sp,
                        color = Color(0xFF10B981),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // Main Connection Options Card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WarpPickerRow(
                    title = "فایروال اپراتور",
                    value = FIREWALL_CHOICES.firstOrNull { it.id == settings.firewallProfile }?.title ?: "خودکار",
                    onClick = {
                        openPicker("فایروال اپراتور", FIREWALL_CHOICES, settings.firewallProfile) { id ->
                            update { it.copy(firewallProfile = id) }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                WarpPickerRow(
                    title = "روش اتصال",
                    value = RECIPE_CHOICES.firstOrNull { it.id == settings.linkRecipe }?.title ?: settings.recipeShortLabel(),
                    onClick = {
                        openPicker("روش اتصال Cloudflare WARP", RECIPE_CHOICES, settings.linkRecipe) { id ->
                            update { it.copy(linkRecipe = id) }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                WarpPickerRow(
                    title = "حالت جستجوی آی‌پی",
                    value = SCAN_CHOICES.firstOrNull { it.id == settings.scanMode }?.title ?: "متعادل",
                    onClick = {
                        openPicker("حالت جستجوی آی‌پی", SCAN_CHOICES, settings.scanMode) { id ->
                            update { it.copy(scanMode = id) }
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                WarpSwitchRow(
                    title = "حالت بهینه",
                    subtitle = "بررسی‌های سبک‌تر و مصرف باتری کمتر",
                    checked = settings.optimizedMode,
                    onCheckedChange = { checked -> update { it.copy(optimizedMode = checked) } },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                WarpSwitchRow(
                    title = "بهینه‌سازی HTTP/3",
                    subtitle = "زمان‌بندی منظم‌تر بسته‌ها (مناسب ایرانسل)",
                    checked = settings.quicTuned,
                    onCheckedChange = { checked -> update { it.copy(quicTuned = checked) } },
                )
            }
        }

        // Collapsible Advanced Settings Card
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
                        .clickable { advancedExpanded = !advancedExpanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "تنظیمات پیشرفته HTTP/2 و فینگرپرینت",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "مبهم‌سازی، Fragment، اثر انگشت TLS، نسخه IP",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = if (advancedExpanded) "بستن" else "تنظیم",
                        color = WARP_ACCENT,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (advancedExpanded) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    WarpPickerRow(
                        title = "مبهم‌سازی HTTP/2",
                        value = H2_OBFS_CHOICES.firstOrNull { it.id == settings.h2Obfuscation }?.title ?: "بدون تغییر",
                        onClick = {
                            openPicker("مبهم‌سازی روی MASQUE HTTP/2", H2_OBFS_CHOICES, settings.h2Obfuscation) { id ->
                                update { it.copy(h2Obfuscation = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    WarpPickerRow(
                        title = "H2 Fragment",
                        value = H2_FRAG_CHOICES.firstOrNull { it.id == settings.h2FragmentMode }?.title ?: "خودکار",
                        onClick = {
                            openPicker("تکه‌کردن ClientHello (H2)", H2_FRAG_CHOICES, settings.h2FragmentMode) { id ->
                                update { it.copy(h2FragmentMode = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    WarpPickerRow(
                        title = "فینگرپرینت اتصال TLS",
                        value = H2_FP_CHOICES.firstOrNull { it.id == settings.h2Fingerprint }?.title ?: "پیش‌فرض",
                        onClick = {
                            openPicker("فینگرپرینت اتصال TLS", H2_FP_CHOICES, settings.h2Fingerprint) { id ->
                                update { it.copy(h2Fingerprint = id) }
                            }
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    WarpPickerRow(
                        title = "نسخه آدرس IP",
                        value = IP_CHOICES.firstOrNull { it.id == settings.masqueIpVersion }?.title ?: "خودکار",
                        onClick = {
                            openPicker("نسخه آدرس IP در MASQUE", IP_CHOICES, settings.masqueIpVersion) { id ->
                                update { it.copy(masqueIpVersion = id) }
                            }
                        },
                    )
                }
            }
        }

        // Identity & Key Provisioning + Path Memory Card
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "کلید WARP و حافظه مسیر",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                WarpPickerRow(
                    title = "روش دریافت کلید",
                    value = KEY_FETCH_CHOICES.firstOrNull { it.id == settings.keyFetch }?.title ?: "خودکار",
                    onClick = {
                        openPicker("روش دریافت کلید WARP", KEY_FETCH_CHOICES, settings.keyFetch) { id ->
                            update { it.copy(keyFetch = id) }
                        }
                    },
                )
                Text(
                    text = if (identity.enrolled) {
                        buildString {
                            append("شناسه دستگاه: ${identity.deviceId.take(10)}…")
                            if (identity.ipv4.isNotBlank()) append(" · ${identity.ipv4}")
                            if (identity.masqueCertificate) append(" · گواهی MASQUE فعال")
                        }
                    } else {
                        "هنوز کلید WARP ثبت نشده است (در اولین اتصال یا با دکمه زیر ساخته می‌شود)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val act = actions ?: return@Button
                            scope.launch {
                                act.prepareIdentity(renewCert = identity.enrolled)
                                    .onSuccess { platform.toast("کلید و گواهی WARP آماده شد") }
                                    .onFailure { err -> platform.toast(err.message ?: "خطا در دریافت کلید") }
                            }
                        },
                        enabled = !busy && actions != null && coreAvailable,
                        colors = ButtonDefaults.buttonColors(containerColor = WARP_ACCENT),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                        } else {
                            Text(
                                text = if (identity.enrolled) "تمدید گواهی WARP" else "دریافت کلید WARP",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val act = actions ?: return@OutlinedButton
                            scope.launch {
                                act.forgetPathMemory().onSuccess { count ->
                                    platform.toast(
                                        if (count > 0) "مسیرهای ذخیره‌شده پاک شدند" else "مسیر ذخیره‌شده‌ای وجود نداشت",
                                    )
                                }
                            }
                        },
                        enabled = !busy && actions != null && !learnedPath.isEmpty,
                    ) {
                        Text("پاک‌سازی مسیرها", maxLines = 1)
                    }
                }
                if (identity.present && actions != null) {
                    TextButton(
                        onClick = {
                            scope.launch {
                                actions.forgetIdentity().onSuccess {
                                    platform.toast("کلید WARP فعلی حذف شد")
                                }
                            }
                        },
                        enabled = !busy,
                    ) {
                        Text("حذف کلید فعلی و ساخت مجدد", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    activePickerTitle?.let { dialogTitle ->
        AlertDialog(
            onDismissRequest = { activePickerTitle = null },
            title = { Text(dialogTitle, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    activePickerChoices.forEach { choice ->
                        val selected = choice.id == activePickerSelected
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) WARP_ACCENT.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) WARP_ACCENT else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    activePickerOnSelect(choice.id)
                                    activePickerTitle = null
                                },
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = choice.title,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (selected) WARP_ACCENT else MaterialTheme.colorScheme.onSurface,
                                    fontSize = 13.5.sp,
                                )
                                if (choice.hint.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = choice.hint,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { activePickerTitle = null }) {
                    Text("بستن")
                }
            },
        )
    }
}

@Composable
private fun WarpPickerRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = CircleShape,
            color = WARP_ACCENT.copy(alpha = 0.14f),
        ) {
            Text(
                text = value,
                color = WARP_ACCENT,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun WarpSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
