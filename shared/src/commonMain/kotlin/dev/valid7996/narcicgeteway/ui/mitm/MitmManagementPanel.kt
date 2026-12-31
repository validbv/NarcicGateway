package dev.valid7996.narcicgeteway.ui.mitm

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.mitm.MitmRuntime
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette

val MITM_ACCENT = Color(0xFFD4A017)
private val MITM_OK = Color(0xFF1F9D6D)
private val MITM_DANGER = Color(0xFFD9534F)

/**
 * MITM domain-fronting panel: local CA status and install/export/
 * regenerate/delete, live stats, shape/DNS controls, and route summary.
 */
@Composable
fun MitmManagementPanel(
    @Suppress("UNUSED_PARAMETER") repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val settings by MitmRuntime.settings.collectAsState()
    val ca by MitmRuntime.caStatus.collectAsState()
    val stats by MitmRuntime.liveStats.collectAsState()

    LaunchedEffect(Unit) { MitmRuntime.refreshCa() }

    val caBadgeColor = when {
        ca.installed -> MITM_OK
        ca.exists -> MITM_ACCENT
        else -> palette.textSecondary
    }
    val caBadgeText = when {
        ca.installed -> tr(
            en = "CA Installed", fa = "CA نصب است", ar = "CA مثبّت",
            es = "CA instalada", ru = "CA установлен", zh = "CA 已安装",
        )
        ca.exists -> tr(
            en = "CA Not Installed", fa = "CA نصب نیست", ar = "CA غير مثبّت",
            es = "CA sin instalar", ru = "CA не установлен", zh = "CA 未安装",
        )
        else -> tr(
            en = "No CA Yet", fa = "CA ساخته نشده", ar = "لا يوجد CA",
            es = "Sin CA", ru = "Нет CA", zh = "尚无 CA",
        )
    }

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
            // Header + CA status pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(if (stats.running) MITM_OK else MITM_ACCENT),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(
                            en = "MITM · domain fronting",
                            fa = "MITM · فرانتینگ دامنه",
                            ar = "MITM · تجاوز النطاق",
                            es = "MITM · domain fronting",
                            ru = "MITM · domain fronting",
                            zh = "MITM · 域前置",
                        ),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                }
                Surface(
                    color = caBadgeColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = caBadgeText,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = caBadgeColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            Text(
                text = tr(
                    en = "Terminates TLS locally with your device CA, then connects upstream with a benign SNI and fragmented ClientHello (with real-SNI and CDN redirect fallbacks). Apps that do not trust user CAs fall back to a plain tunnel.",
                    fa = "TLS را با CA محلی روی گوشی خاتمه می‌دهد و با SNI بی‌خطر و ClientHello تکه‌تکه (با fallback به SNI واقعی و ریدایرکت CDN) متصل می‌شود. برنامه‌هایی که به CA کاربر اعتماد ندارند با تونل ساده رد می‌شوند.",
                    ar = "ينهي TLS محليًا بـ CA الجهاز ثم يتصل بـ SNI حميد وClientHello مجزأ (مع بدائل SNI الحقيقي وCDN).",
                    es = "Termina TLS localmente con tu CA y sale con SNI benigno y ClientHello fragmentado (con fallbacks a SNI real y CDN).",
                    ru = "Завершает TLS локально своим CA и выходит с безобидным SNI и фрагментированным ClientHello (с откатом на реальный SNI и CDN).",
                    zh = "使用本机 CA 终止 TLS，再以无害 SNI 和分片 ClientHello 出站（支持真实 SNI 和 CDN 回退）。",
                ),
                fontSize = 12.sp,
                color = palette.textSecondary,
                lineHeight = 17.sp,
            )

            // Live runtime stats strip (when running or after activity)
            if (stats.running || stats.fronted > 0L || stats.fallback > 0L || stats.blocked > 0L) {
                Surface(
                    color = palette.cardSecondary.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, palette.hairline, RoundedCornerShape(10.dp)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MitmStatCell(
                            label = tr(en = "Winner", fa = "برنده", ar = "الأسرع", es = "Ganador", ru = "Лидер", zh = "胜出"),
                            value = stats.winnerShape.ifBlank { "—" },
                            color = MITM_ACCENT,
                            palette = palette,
                        )
                        MitmStatCell(
                            label = tr(en = "Fronted", fa = "فرانت", ar = "تجاوز", es = "Fronted", ru = "Фронт", zh = "前置"),
                            value = stats.fronted.toString(),
                            color = MITM_OK,
                            palette = palette,
                        )
                        MitmStatCell(
                            label = tr(en = "Tunnel", fa = "تونل ساده", ar = "عادي", es = "Túnel", ru = "Туннель", zh = "直通"),
                            value = stats.fallback.toString(),
                            color = palette.textPrimary,
                            palette = palette,
                        )
                        MitmStatCell(
                            label = tr(en = "Blocked", fa = "مسدود", ar = "محظور", es = "Bloq.", ru = "Блок", zh = "拦截"),
                            value = stats.blocked.toString(),
                            color = palette.textSecondary,
                            palette = palette,
                        )
                    }
                }
            }

            // Local CA card
            Surface(
                color = palette.cardSecondary.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, palette.hairline, RoundedCornerShape(12.dp)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tr(
                            en = "Local Certificate Authority (narcic.ca)",
                            fa = "مرجع گواهی محلی (narcic.ca)",
                            ar = "المرجع المحلي (narcic.ca)",
                            es = "Autoridad certificadora local (narcic.ca)",
                            ru = "Локальный центр сертификации (narcic.ca)",
                            zh = "本地证书颁发机构 (narcic.ca)",
                        ),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    if (ca.fingerprint.isNotBlank()) {
                        Text(
                            text = "SHA-256: ${ca.fingerprint}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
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
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MITM_ACCENT,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                tr(
                                    en = "Install CA", fa = "نصب CA", ar = "تثبيت CA",
                                    es = "Instalar CA", ru = "Установить CA", zh = "安装 CA",
                                ),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { MitmRuntime.exportCa() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                tr(
                                    en = "Export", fa = "خروجی", ar = "تصدير",
                                    es = "Exportar", ru = "Экспорт", zh = "导出",
                                ),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { MitmRuntime.regenerateCa() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                tr(
                                    en = "Regenerate", fa = "ساخت دوباره", ar = "إعادة إنشاء",
                                    es = "Regenerar", ru = "Пересоздать", zh = "重新生成",
                                ),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                        OutlinedButton(
                            onClick = { MitmRuntime.deleteCa() },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(9.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MITM_DANGER),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                tr(
                                    en = "Delete", fa = "حذف", ar = "حذف",
                                    es = "Eliminar", ru = "Удалить", zh = "删除",
                                ),
                                fontSize = 12.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = tr(
                            en = "Private key stays on this device. Remove the CA from Android Settings > Security > User credentials when you stop using MITM.",
                            fa = "کلید خصوصی روی گوشی می‌ماند. پس از توقف MITM، گواهی را از تنظیمات اندروید > امنیت > اعتبارنامه‌های کاربر حذف کنید.",
                            ar = "يبقى المفتاح الخاص على الجهاز. احذف الشهادة من إعدادات أندرويد عند التوقف.",
                            es = "La clave privada permanece en el dispositivo. Elimina la CA en Ajustes > Seguridad al terminar.",
                            ru = "Приватный ключ остаётся на устройстве. Удаляйте CA в Настройках > Безопасность.",
                            zh = "私钥仅保留在本机。停止使用 MITM 时请在系统设置 > 安全中移除该 CA。",
                        ),
                        fontSize = 10.5.sp,
                        color = palette.textSecondary,
                        lineHeight = 14.5.sp,
                    )
                }
            }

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

            // ClientHello shape selector (compact padding so labels fit on narrow phones)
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
                    val selected = settings.shape == shape
                    if (selected) {
                        Button(
                            onClick = { MitmRuntime.update { it.copy(shape = shape) } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MITM_ACCENT,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(shape, fontSize = 11.5.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { MitmRuntime.update { it.copy(shape = shape) } },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(shape, fontSize = 11.5.sp, maxLines = 1)
                        }
                    }
                }
            }
            Text(
                text = shapeDescription(settings.shape),
                fontSize = 11.sp,
                color = palette.textSecondary,
            )

            if (settings.shape == "oob" || settings.shape == "race") {
                ToggleRow(
                    title = tr(
                        en = "TCP urgent pointer (MSG_OOB, opt-in)",
                        fa = "نشانگر فوری TCP (MSG_OOB، اختیاری)",
                        ar = "مؤشر TCP العاجل (MSG_OOB)",
                        es = "Puntero urgente TCP (MSG_OOB)",
                        ru = "Срочный байт TCP (MSG_OOB)",
                        zh = "TCP 紧急指针 (MSG_OOB，可选)",
                    ),
                    checked = settings.oobUrgent,
                    palette = palette,
                ) { value -> MitmRuntime.update { it.copy(oobUrgent = value) } }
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
                    val selected = settings.dnsMode == mode
                    if (selected) {
                        Button(
                            onClick = { MitmRuntime.update { it.copy(dnsMode = mode) } },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MITM_ACCENT,
                                contentColor = Color.White,
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(mode.uppercase(), fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.SemiBold) }
                    } else {
                        OutlinedButton(
                            onClick = { MitmRuntime.update { it.copy(dnsMode = mode) } },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp),
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text(mode.uppercase(), fontSize = 12.sp, maxLines = 1) }
                    }
                }
            }

            OutlinedTextField(
                value = settings.defaultSni,
                onValueChange = { value ->
                    MitmRuntime.update { it.copy(defaultSni = value) }
                },
                placeholder = { Text("example.com", fontSize = 12.5.sp) },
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
                    MitmRuntime.update { it.copy(customFrontSni = value) }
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

            // Active built-in routes summary (matching x-vpn profile)
            Surface(
                color = palette.cardSecondary.copy(alpha = 0.5f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, palette.hairline, RoundedCornerShape(10.dp)),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = tr(
                            en = "Built-in routes (x-vpn profile)",
                            fa = "مسیرهای پیش‌فرض (پروفایل x-vpn)",
                            ar = "المسارات المدمجة (x-vpn)",
                            es = "Rutas integradas (perfil x-vpn)",
                            ru = "Встроенные маршруты (x-vpn)",
                            zh = "内置路由（x-vpn 配置）",
                        ),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = "Block: ads, DoH, port 853 · Direct: .ir, LAN, speedtest\n" +
                            "Google → www.google.com (fragA) · Meta → www.microsoft.com (fragB)\n" +
                            "Fastly/GitHub → www.python.org (oob · 151.101.x.223)\n" +
                            "X / Cloudflare → real SNI (188.114.99.0)",
                        fontSize = 10.5.sp,
                        color = palette.textSecondary,
                        lineHeight = 14.5.sp,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { MitmRuntime.reset() }) {
                    Text(
                        text = tr(
                            en = "Reset defaults", fa = "بازنشانی پیش‌فرض", ar = "إعادة الضبط",
                            es = "Restablecer", ru = "Сбросить", zh = "恢复默认",
                        ),
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun MitmStatCell(
    label: String,
    value: String,
    color: Color,
    palette: NaturalPalette,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, fontSize = 10.sp, color = palette.textSecondary)
        Text(text = value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun shapeDescription(shape: String): String = when (shape) {
    "race" -> tr(
        en = "Route preferred shape starts 80 ms ahead; all 3 race and fastest wins.",
        fa = "شکل ترجیحی مسیر ۸۰ میلی‌ثانیه جلوتر شروع می‌شود؛ هر ۳ مسابقه می‌دهند و سریع‌ترین برنده است.",
        ar = "الشكل المفضل يبدأ قبل 80 مللي ثانية ثم تتسابق الأشكال الثلاثة.",
        es = "La forma preferida inicia 80 ms antes; compiten las 3 y gana la más rápida.",
        ru = "Предпочтительная форма стартует на 80 мс раньше; затем гонка всех трёх.",
        zh = "路由首选形状提前 80 ms 启动，三种竞速取最快。",
    )
    "oob" -> tr(
        en = "43-byte first split with 30 ms pause (max 2 splits). TCP urgent byte is opt-in.",
        fa = "تکه‌بندی ۴۳ بایتی با مکث ۳۰ میلی‌ثانیه (حداکثر ۲ تکه). بایت فوری TCP اختیاری است.",
        ar = "تقسيم 43 بايت مع توقف 30 مللي ثانية (بحد أقصى 2).",
        es = "División de 43 bytes con pausa de 30 ms (máx. 2).",
        ru = "Разбиение по 43 байта с паузой 30 мс (макс. 2).",
        zh = "43 字节分片 + 30 ms 延迟（最多 2 片）。",
    )
    "fragA" -> tr(
        en = "ClientHello split 6 / 32 / 1 bytes; following writes 48 / 1 bytes (1 ms delay).",
        fa = "تقسیم ClientHello به ۶ / ۳۲ / ۱ بایت؛ بسته‌های بعدی ۴۸ / ۱ بایت (۱ میلی‌ثانیه).",
        ar = "تقسيم ClientHello إلى 6 / 32 / 1 بايت.",
        es = "ClientHello dividido en 6 / 32 / 1 bytes.",
        ru = "ClientHello разбит на 6 / 32 / 1 байт.",
        zh = "ClientHello 按 6 / 32 / 1 字节分片。",
    )
    else -> tr(
        en = "ClientHello split 38 / 1 bytes; following writes 48 / 1 bytes (1 ms delay).",
        fa = "تقسیم ClientHello به ۳۸ / ۱ بایت؛ بسته‌های بعدی ۴۸ / ۱ بایت (۱ میلی‌ثانیه).",
        ar = "تقسيم ClientHello إلى 38 / 1 بايت.",
        es = "ClientHello dividido en 38 / 1 bytes.",
        ru = "ClientHello разбит на 38 / 1 байт.",
        zh = "ClientHello 按 38 / 1 字节分片。",
    )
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
