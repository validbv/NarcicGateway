package dev.valid7996.narcicgeteway.ui.chain

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.config.CarrierChainSettings
import dev.valid7996.narcicgeteway.domain.config.WarpProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr

/**
 * Chain control shared by the Proton and Windscribe engine panels: a single
 * toggle that puts Cloudflare WARP in front of the exit, with the carrier
 * method and its relevant options shown inline. Tor and Psiphon are not
 * offered here on purpose.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarrierChainCard(
    settings: CarrierChainSettings,
    accent: Color,
    cardColor: Color,
    exitLabel: String,
    note: String,
    onChange: (CarrierChainSettings) -> Unit,
) {
    val clean = settings.normalized()
    val sub = when {
        !clean.enabled -> tr(
            en = "$exitLabel connects directly, without Cloudflare.",
            fa = "$exitLabel مستقیم و بدون کلودفلر وصل می‌شود.",
            ar = "$exitLabel يتصل مباشرة بدون Cloudflare.",
            es = "$exitLabel conecta directamente, sin Cloudflare.",
            ru = "$exitLabel подключается напрямую, без Cloudflare.",
            zh = "$exitLabel 直连，不经过 Cloudflare。",
        )
        clean.isMasque -> tr(
            en = "On · MASQUE carrier in front of $exitLabel",
            fa = "فعال · حامل MASQUE در جلوی $exitLabel",
            ar = "نشط · ناقل MASQUE أمام $exitLabel",
            es = "Activo · portador MASQUE delante de $exitLabel",
            ru = "Вкл · носитель MASQUE перед $exitLabel",
            zh = "已启用 · $exitLabel 前方为 MASQUE 载体",
        )
        else -> tr(
            en = "On · WireGuard carrier in front of $exitLabel",
            fa = "فعال · حامل WireGuard در جلوی $exitLabel",
            ar = "نشط · ناقل WireGuard أمام $exitLabel",
            es = "Activo · portador WireGuard delante de $exitLabel",
            ru = "Вкл · носитель WireGuard перед $exitLabel",
            zh = "已启用 · $exitLabel 前方为 WireGuard 载体",
        )
    }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (clean.enabled) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = tr(
                            en = "Cloudflare WARP chain",
                            fa = "زنجیره Cloudflare WARP",
                            ar = "سلسلة Cloudflare WARP",
                            es = "Cadena Cloudflare WARP",
                            ru = "Цепочка Cloudflare WARP",
                            zh = "Cloudflare WARP 链",
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (clean.enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = clean.enabled,
                    onCheckedChange = { onChange(clean.copy(enabled = it)) },
                )
            }

            if (clean.enabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                SectionTitle(
                    tr(
                        en = "Carrier",
                        fa = "حامل",
                        ar = "الناقل",
                        es = "Portador",
                        ru = "Носитель",
                        zh = "载体",
                    ),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChainChoice(
                        label = "MASQUE",
                        selected = clean.isMasque,
                        accent = accent,
                        onClick = { onChange(clean.copy(carrier = CarrierChainSettings.CARRIER_MASQUE)) },
                    )
                    ChainChoice(
                        label = "WARP · WireGuard",
                        selected = !clean.isMasque,
                        accent = accent,
                        onClick = { onChange(clean.copy(carrier = CarrierChainSettings.CARRIER_WARP)) },
                    )
                }

                SectionTitle(
                    if (clean.isMasque) {
                        tr("MASQUE method", "روش MASQUE", "طريقة MASQUE", "Método MASQUE", "Способ MASQUE", "MASQUE 方式")
                    } else {
                        tr("WARP method", "روش WARP", "طريقة WARP", "Método WARP", "Способ WARP", "WARP 方式")
                    },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (clean.isMasque) {
                        masqueMethods().forEach { (id, label) ->
                            ChainChoice(
                                label = label,
                                selected = CarrierChainSettings.normalizeMasqueMethod(clean.masqueMethod) == id,
                                accent = accent,
                                onClick = { onChange(clean.copy(masqueMethod = id)) },
                            )
                        }
                    } else {
                        warpMethods().forEach { (id, label) ->
                            ChainChoice(
                                label = label,
                                selected = CarrierChainSettings.normalizeWarpMethod(clean.warpMethod) == id,
                                accent = accent,
                                onClick = { onChange(clean.copy(warpMethod = id)) },
                            )
                        }
                    }
                }

                if (clean.isMasque) {
                    SectionTitle(
                        tr("MASQUE IP version", "نسخه IP در MASQUE", "إصدار IP لـ MASQUE", "Versión IP MASQUE", "Версия IP MASQUE", "MASQUE IP 版本"),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ipVersions().forEach { (id, label) ->
                            ChainChoice(
                                label = label,
                                selected = WarpProfile.normalizeIpVersion(clean.ipVersion) == id,
                                accent = accent,
                                onClick = { onChange(clean.copy(ipVersion = id)) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = clean.masqueSni,
                        onValueChange = { onChange(clean.copy(masqueSni = it)) },
                        label = {
                            Text(
                                tr(
                                    en = "MASQUE SNI list (one per line)",
                                    fa = "لیست SNI در MASQUE (هر خط یکی)",
                                    ar = "قائمة SNI لـ MASQUE (واحد في كل سطر)",
                                    es = "Lista SNI MASQUE (uno por línea)",
                                    ru = "Список SNI MASQUE (по одному в строке)",
                                    zh = "MASQUE SNI 列表（每行一个）",
                                ),
                                fontSize = 11.5.sp,
                            )
                        },
                        placeholder = { Text(WarpProfile.MASQUE_SNI_SUGGESTIONS.first(), fontSize = 12.sp) },
                        singleLine = false,
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(onClick = { onChange(clean.copy(masqueSni = WarpProfile.DEFAULT_MASQUE_SNI)) }) {
                            Text(tr("All", "همه", "الكل", "Todos", "Все", "全部"), fontSize = 11.5.sp)
                        }
                        WarpProfile.MASQUE_SNI_SUGGESTIONS.forEach { suggestion ->
                            OutlinedButton(onClick = { onChange(clean.copy(masqueSni = suggestion)) }) {
                                Text(suggestion, fontSize = 11.5.sp)
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                SectionTitle(
                    tr(
                        en = "Clean-IP scan",
                        fa = "اسکن آی‌پی تمیز",
                        ar = "فحص العناوين النظيفة",
                        es = "Escaneo de IP limpia",
                        ru = "Скан чистых IP",
                        zh = "优选 IP 扫描",
                    ),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    scanChoices().forEach { (id, label) ->
                        ChainChoice(
                            label = label,
                            selected = WarpProfile.normalizeScanMode(clean.scan) == id,
                            accent = accent,
                            onClick = { onChange(clean.copy(scan = id)) },
                        )
                    }
                }

                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ChainChoice(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(
                1.dp,
                if (selected) accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun masqueMethods(): List<Pair<String, String>> = listOf(
    CarrierChainSettings.MASQUE_H2 to "MASQUE · HTTP/2",
    CarrierChainSettings.MASQUE_H3 to "MASQUE · HTTP/3",
    CarrierChainSettings.MASQUE_H3_OVER_H2 to tr(
        "H3 New Method", "روش جدید H3", "طريقة H3 الجديدة", "Nuevo método H3", "Новый способ H3", "H3 新方式",
    ),
    CarrierChainSettings.MASQUE_H2_SPLIT to tr(
        "H2 Split Hello", "تکه‌کردن Hello در H2", "تجزئة Hello في H2", "H2 Split Hello", "H2 Split Hello", "H2 分片 Hello",
    ),
    CarrierChainSettings.MASQUE_H2_SAVED to tr(
        "H2 Saved IPs", "H2 آی‌پی‌های ذخیره‌شده", "H2 عناوين محفوظة", "H2 IPs guardadas", "H2 сохран. IP", "H2 已存 IP",
    ),
)

@Composable
private fun warpMethods(): List<Pair<String, String>> = listOf(
    CarrierChainSettings.WARP_DUAL to tr(
        "WireGuard · IPv4/IPv6", "WireGuard · IPv4/IPv6", "WireGuard · IPv4/IPv6", "WireGuard · IPv4/IPv6", "WireGuard · IPv4/IPv6", "WireGuard · IPv4/IPv6",
    ),
    CarrierChainSettings.WARP_IPV6 to tr(
        "WireGuard · IPv6", "WireGuard · IPv6", "WireGuard · IPv6", "WireGuard · IPv6", "WireGuard · IPv6", "WireGuard · IPv6",
    ),
    CarrierChainSettings.WARP_IN_WARP to tr(
        "WARP-in-WARP", "WARP داخل WARP", "WARP داخل WARP", "WARP en WARP", "WARP в WARP", "WARP 嵌套",
    ),
    CarrierChainSettings.WARP_IN_WARP_V6 to tr(
        "WARP-in-WARP · IPv6", "WARP داخل WARP · IPv6", "WARP داخل WARP · IPv6", "WARP en WARP · IPv6", "WARP в WARP · IPv6", "WARP 嵌套 · IPv6",
    ),
)

@Composable
private fun ipVersions(): List<Pair<String, String>> = listOf(
    WarpProfile.MASQUE_IP_AUTO to tr("Auto", "خودکار", "تلقائي", "Auto", "Авто", "自动"),
    "v4" to tr("IPv4", "IPv4", "IPv4", "IPv4", "IPv4", "IPv4"),
    "v6" to tr("IPv6", "IPv6", "IPv6", "IPv6", "IPv6", "IPv6"),
    "both" to tr("Dual", "هر دو", "كلاهما", "Dual", "Оба", "双栈"),
)

@Composable
private fun scanChoices(): List<Pair<String, String>> = listOf(
    WarpProfile.SCAN_TURBO to tr("Turbo", "سریع", "سريع", "Rápido", "Быстро", "极速"),
    WarpProfile.SCAN_BALANCED to tr("Balanced", "متعادل", "متوازن", "Equilibrado", "Сбаланс.", "均衡"),
    WarpProfile.SCAN_THOROUGH to tr("Thorough", "دقیق", "دقيق", "Exhaustivo", "Тщательно", "精细"),
    WarpProfile.SCAN_IRONCLAD to tr("Ironclad", "تضمین‌شده", "مضمون", "Blindado", "Проверенный", "稳固验证"),
)
