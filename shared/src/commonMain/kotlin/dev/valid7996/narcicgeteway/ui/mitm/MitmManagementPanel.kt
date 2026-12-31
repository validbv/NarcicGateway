package dev.valid7996.narcicgeteway.ui.mitm

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette

val MITM_ACCENT = Color(0xFFD4A017)

/**
 * MITM domain-fronting panel: local CA status and install/export/
 * regenerate/delete, plus the full engine settings. The CA private key
 * stays on this device; installing the CA is the user's own system-dialog
 * consent and can be removed from Android user credentials at any time.
 */
@Composable
fun MitmManagementPanel(
    @Suppress("UNUSED_PARAMETER") repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val settings by MitmRuntime.settings.collectAsState()
    val ca by MitmRuntime.caStatus.collectAsState()

    LaunchedEffect(Unit) { MitmRuntime.refreshCa() }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = tr(
                    en = "MITM · domain fronting · local CA",
                    fa = "MITM · فرانتینگ دامنه · CA محلی",
                    ar = "MITM · تجاوز النطاق · CA محلي",
                    es = "MITM · domain fronting · CA local",
                    ru = "MITM · domain fronting · локальный CA",
                    zh = "MITM · 域前置 · 本地 CA",
                ),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Text(
                text = tr(
                    en = "Terminates TLS on this device with a CA generated here, then dials out with a benign SNI and a fragmented ClientHello while keeping the real Host. The CA private key never leaves the phone. Apps that do not trust user CAs fall back to a plain tunnel.",
                    fa = "TLS روی همین گوشی با CA ساخته‌شده اینجا خاتمه پیدا می‌کند، بعد با SNI بی‌خطر و ClientHello تکه‌تکه و Host واقعی بیرون می‌رود. کلید خصوصی CA هیچ‌وقت از گوشی خارج نمی‌شود. برنامه‌هایی که به CA کاربر اعتماد ندارند با تونل ساده رد می‌شوند.",
                    ar = "ينهي TLS على هذا الجهاز بـ CA مولّد هنا، ثم يتصل بـ SNI حميد وClientHello مجزأ مع إبقاء Host الحقيقي. المفتاح الخاص لا يغادر الهاتف. التطبيقات التي لا تثق بـ CA المستخدم تمر بنفق عادي.",
                    es = "Termina TLS en este dispositivo con una CA generada aquí y sale con SNI benigno y ClientHello fragmentado manteniendo el Host real. La clave privada nunca sale del teléfono.",
                    ru = "Завершает TLS на устройстве локальным CA, затем выходит с безобидным SNI и фрагментированным ClientHello, сохраняя реальный Host. Приватный ключ не покидает телефон.",
                    zh = "在本机用本地生成的 CA 终止 TLS，再以无害 SNI 和分片 ClientHello 出站并保留真实 Host。CA 私钥永不离开手机。",
                ),
                fontSize = 12.5.sp,
                color = palette.textSecondary,
            )

            Text(
                text = when {
                    !ca.exists -> tr(
                        en = "CA: not created yet — it is generated on first connect",
                        fa = "CA: هنوز ساخته نشده — در اولین اتصال ساخته می‌شود",
                        ar = "CA: لم يُنشأ بعد — يُولّد عند أول اتصال",
                        es = "CA: aún no creada — se genera al conectar",
                        ru = "CA: ещё не создан — генерируется при подключении",
                        zh = "CA：尚未创建 — 首次连接时生成",
                    )
                    ca.installed -> tr(
                        en = "CA: created and installed in Android user credentials",
                        fa = "CA: ساخته شده و در اعتبارنامه‌های کاربر اندروید نصب است",
                        ar = "CA: مُنشأ ومثبّت في بيانات اعتماد المستخدم",
                        es = "CA: creada e instalada en credenciales de usuario",
                        ru = "CA: создан и установлен в пользовательских учётных данных",
                        zh = "CA：已创建并安装到 Android 用户凭据",
                    )
                    else -> tr(
                        en = "CA: created, not installed — install it for full MITM",
                        fa = "CA: ساخته شده ولی نصب نیست — برای MITM کامل نصبش کن",
                        ar = "CA: مُنشأ وغير مثبّت — ثبّته لـ MITM الكامل",
                        es = "CA: creada, no instalada — instálala para MITM completo",
                        ru = "CA: создан, не установлен — установите для полного MITM",
                        zh = "CA：已创建未安装 — 安装以获得完整 MITM",
                    )
                },
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (ca.installed) MITM_ACCENT else palette.textPrimary,
            )
            if (ca.fingerprint.isNotBlank()) {
                Text(
                    text = "SHA-256: ${ca.fingerprint}",
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                )
            }
            if (ca.subject.isNotBlank()) {
                Text(
                    text = ca.subject,
                    fontSize = 10.5.sp,
                    color = palette.textSecondary,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { MitmRuntime.installCa() },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        tr(
                            en = "Install CA", fa = "نصب CA", ar = "تثبيت CA",
                            es = "Instalar CA", ru = "Установить CA", zh = "安装 CA",
                        ),
                    )
                }
                OutlinedButton(
                    onClick = { MitmRuntime.exportCa() },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        tr(
                            en = "Export", fa = "خروجی", ar = "تصدير",
                            es = "Exportar", ru = "Экспорт", zh = "导出",
                        ),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { MitmRuntime.regenerateCa() },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        tr(
                            en = "Regenerate", fa = "ساخت دوباره", ar = "إعادة إنشاء",
                            es = "Regenerar", ru = "Пересоздать", zh = "重新生成",
                        ),
                    )
                }
                OutlinedButton(
                    onClick = { MitmRuntime.deleteCa() },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        tr(
                            en = "Delete", fa = "حذف", ar = "حذف",
                            es = "Eliminar", ru = "Удалить", zh = "删除",
                        ),
                    )
                }
            }
            Text(
                text = tr(
                    en = "Warning: an installed CA can decrypt TLS of apps that trust user CAs. Only install it if you understand this, and remove it from Android Settings > Security > User credentials when you stop using MITM. Regenerating invalidates the installed copy.",
                    fa = "هشدار: CA نصب‌شده می‌تواند TLS برنامه‌هایی را که به CA کاربر اعتماد دارند رمزگشایی کند. فقط اگر این را می‌فهمی نصبش کن و وقتی MITM را کنار گذاشتی از تنظیمات اندروید > امنیت > اعتبارنامه‌های کاربر حذفش کن. ساخت دوباره، نسخه نصب‌شده را بی‌اعتبار می‌کند.",
                    ar = "تحذير: يمكن لـ CA المثبّت فك TLS للتطبيقات التي تثق بـ CA المستخدم. ثبّته فقط إن فهمت ذلك واحذفه من إعدادات أندرويد عند التوقف.",
                    es = "Aviso: una CA instalada puede descifrar TLS de apps que confían en CA de usuario. Elimínala de Ajustes > Seguridad al dejar de usar MITM.",
                    ru = "Внимание: установленный CA может расшифровывать TLS приложений, доверяющих пользовательским CA. Удаляйте его в Настройках > Безопасность.",
                    zh = "警告：已安装的 CA 可解密信任用户 CA 的应用的 TLS。不再使用 MITM 时请在系统设置中删除。",
                ),
                fontSize = 11.5.sp,
                color = palette.textSecondary,
            )

            ToggleRow(
                title = tr(
                    en = "Terminate TLS (MITM)", fa = "خاتمه TLS (MITM)",
                    ar = "إنهاء TLS (MITM)", es = "Terminar TLS (MITM)",
                    ru = "Завершать TLS (MITM)", zh = "终止 TLS (MITM)",
                ),
                checked = settings.terminateTls,
                palette = palette,
            ) { value -> MitmRuntime.update { it.copy(terminateTls = value) } }

            ToggleRow(
                title = tr(
                    en = "Direct .ir / LAN", fa = "مستقیم .ir و شبکه محلی",
                    ar = "مباشر .ir / LAN", es = "Directo .ir / LAN",
                    ru = "Напрямую .ir / LAN", zh = "直连 .ir / 局域网",
                ),
                checked = settings.bypassIr,
                palette = palette,
            ) { value -> MitmRuntime.update { it.copy(bypassIr = value) } }

            Text(
                text = tr(
                    en = "ClientHello shape", fa = "شکل ClientHello",
                    ar = "شكل ClientHello", es = "Forma ClientHello",
                    ru = "Форма ClientHello", zh = "ClientHello 形状",
                ),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("race", "oob", "fragA", "fragB").forEach { shape ->
                    if (settings.shape == shape) {
                        Button(
                            onClick = { MitmRuntime.update { it.copy(shape = shape) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(shape, fontSize = 12.sp) }
                    } else {
                        OutlinedButton(
                            onClick = { MitmRuntime.update { it.copy(shape = shape) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(shape, fontSize = 12.sp) }
                    }
                }
            }

            Text(
                text = tr(
                    en = "DNS mode", fa = "حالت DNS", ar = "وضع DNS",
                    es = "Modo DNS", ru = "Режим DNS", zh = "DNS 模式",
                ),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf("doh", "system").forEach { mode ->
                    if (settings.dnsMode == mode) {
                        Button(
                            onClick = { MitmRuntime.update { it.copy(dnsMode = mode) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(mode.uppercase(), fontSize = 12.sp) }
                    } else {
                        OutlinedButton(
                            onClick = { MitmRuntime.update { it.copy(dnsMode = mode) } },
                            modifier = Modifier.weight(1f),
                        ) { Text(mode.uppercase(), fontSize = 12.sp) }
                    }
                }
            }

            OutlinedTextField(
                value = settings.defaultSni,
                onValueChange = { value ->
                    MitmRuntime.update { it.copy(defaultSni = value.trim()) }
                },
                label = {
                    Text(
                        tr(
                            en = "Default benign SNI", fa = "SNI بی‌خطر پیش‌فرض",
                            ar = "SNI الحميد الافتراضي", es = "SNI benigno por defecto",
                            ru = "Безобидный SNI по умолчанию", zh = "默认无害 SNI",
                        ),
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = settings.customFront,
                onValueChange = { value ->
                    MitmRuntime.update { it.copy(customFront = value) }
                },
                label = {
                    Text(
                        tr(
                            en = "Custom fronted domains (comma separated)",
                            fa = "دامنه‌های فرانت سفارشی (با کاما)",
                            ar = "نطاقات مخصصة (بفواصل)",
                            es = "Dominios personalizados (comas)",
                            ru = "Свои домены (через запятую)",
                            zh = "自定义前置域名（逗号分隔）",
                        ),
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = settings.customFrontSni,
                onValueChange = { value ->
                    MitmRuntime.update { it.copy(customFrontSni = value.trim()) }
                },
                label = {
                    Text(
                        tr(
                            en = "Custom front SNI", fa = "SNI فرانت سفارشی",
                            ar = "SNI مخصص", es = "SNI personalizado",
                            ru = "Свой SNI", zh = "自定义 SNI",
                        ),
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = settings.customDirect,
                onValueChange = { value ->
                    MitmRuntime.update { it.copy(customDirect = value) }
                },
                label = {
                    Text(
                        tr(
                            en = "Custom direct domains", fa = "دامنه‌های مستقیم سفارشی",
                            ar = "نطاقات مباشرة مخصصة", es = "Dominios directos",
                            ru = "Прямые домены", zh = "直连域名",
                        ),
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = settings.customBlock,
                onValueChange = { value ->
                    MitmRuntime.update { it.copy(customBlock = value) }
                },
                label = {
                    Text(
                        tr(
                            en = "Custom blocked domains", fa = "دامنه‌های مسدود سفارشی",
                            ar = "نطاقات محظورة مخصصة", es = "Dominios bloqueados",
                            ru = "Заблокированные домены", zh = "屏蔽域名",
                        ),
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    palette: NaturalPalette,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 13.sp,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
