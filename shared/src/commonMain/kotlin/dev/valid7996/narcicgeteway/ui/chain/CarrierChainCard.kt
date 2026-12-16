package dev.valid7996.narcicgeteway.ui.chain

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.config.CarrierChainSettings
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.ui.servers.ChainSearchField
import dev.valid7996.narcicgeteway.ui.servers.chainCandidateItems
import dev.valid7996.narcicgeteway.ui.servers.filterByChainQuery
import org.jetbrains.compose.resources.stringResource

/**
 * Chain control shared by the Proton and Windscribe engine panels: the selected Aether or
 * Firefox profile runs in front of the exit, and the exit dials through its SOCKS listener.
 * The old Cloudflare WARP recipe fields remain in [CarrierChainSettings] only to decode old
 * saved settings; this card no longer offers WARP.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarrierChainCard(
    settings: CarrierChainSettings,
    carriers: List<VpnProfile>,
    accent: Color,
    cardColor: Color,
    exitLabel: String,
    note: String,
    onChange: (CarrierChainSettings) -> Unit,
) {
    val clean = settings.normalized()
    val matching = remember(clean.carrier, carriers) {
        carriers.filter { if (clean.isFirefox) it.isNarcissus else it.isAether }
    }
    val chosen = matching.firstOrNull { it.id == clean.carrierProfileId }
    var pickerOpen by remember { mutableStateOf(false) }

    val sub = when {
        !clean.enabled -> tr(
            en = "$exitLabel connects directly, without a carrier.",
            fa = "$exitLabel مستقیم و بدون حامل وصل می‌شود.",
            ar = "$exitLabel يتصل مباشرة بدون ناقل.",
            es = "$exitLabel conecta directamente, sin portador.",
            ru = "$exitLabel подключается напрямую, без носителя.",
            zh = "$exitLabel 直连，不经过载体。",
        )
        clean.isFirefox -> tr(
            en = "On · Firefox VPN carrier in front of $exitLabel",
            fa = "فعال · حامل فایرفاکس در جلوی $exitLabel",
            ar = "نشط · ناقل Firefox أمام $exitLabel",
            es = "Activo · portador Firefox delante de $exitLabel",
            ru = "Вкл · носитель Firefox перед $exitLabel",
            zh = "已启用 · $exitLabel 前方为 Firefox 载体",
        )
        else -> tr(
            en = "On · Aether carrier in front of $exitLabel",
            fa = "فعال · حامل Aether در جلوی $exitLabel",
            ar = "نشط · ناقل Aether أمام $exitLabel",
            es = "Activo · portador Aether delante de $exitLabel",
            ru = "Вкл · носитель Aether перед $exitLabel",
            zh = "已启用 · $exitLabel 前方为 Aether 载体",
        )
    }

    Surface(
        color = cardColor,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (clean.enabled) accent.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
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
                            en = "Aether / Firefox chain",
                            fa = "زنجیره Aether / Firefox",
                            ar = "سلسلة Aether / Firefox",
                            es = "Cadena Aether / Firefox",
                            ru = "Цепочка Aether / Firefox",
                            zh = "Aether / Firefox 链",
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
                    enabled = matching.isNotEmpty(),
                    onCheckedChange = { enabled ->
                        val first = chosen?.id ?: matching.firstOrNull()?.id.orEmpty()
                        onChange(clean.copy(enabled = enabled, carrierProfileId = first))
                    },
                )
            }

            if (clean.enabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                SectionTitle(
                    tr("Carrier", "حامل", "الناقل", "Portador", "Носитель", "载体"),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ChainChoice(
                        label = "Aether",
                        selected = clean.isAether,
                        accent = accent,
                        onClick = {
                            onChange(clean.copy(carrier = CarrierChainSettings.CARRIER_AETHER, carrierProfileId = ""))
                        },
                    )
                    ChainChoice(
                        label = "Firefox VPN",
                        selected = clean.isFirefox,
                        accent = accent,
                        onClick = {
                            onChange(clean.copy(carrier = CarrierChainSettings.CARRIER_FIREFOX, carrierProfileId = ""))
                        },
                    )
                }

                if (matching.isEmpty()) {
                    Text(
                        text = if (clean.isFirefox) {
                            tr(
                                "No Firefox VPN profile is available. Add/sign in to Firefox first.",
                                "هیچ پروفایل فایرفاکسی موجود نیست؛ ابتدا وارد حساب فایرفاکس شوید.",
                                "لا يوجد ملف Firefox VPN؛ سجّل الدخول إلى Firefox أولًا.",
                                "No hay perfil de Firefox VPN; inicia sesión en Firefox primero.",
                                "Нет профиля Firefox VPN; сначала войдите в Firefox.",
                                "没有 Firefox VPN 配置；请先登录 Firefox。",
                            )
                        } else {
                            tr(
                                "No Aether profile is available. Add one from Servers → + → Aether.",
                                "هیچ پروفایل Aether موجود نیست؛ از سرورها → + → Aether یکی اضافه کن.",
                                "لا يوجد ملف Aether؛ أضف واحدًا من الخوادم → + → Aether.",
                                "No hay perfil Aether; añade uno desde Servidores → + → Aether.",
                                "Нет профиля Aether; добавьте его в Серверы → + → Aether.",
                                "没有 Aether 配置；请在服务器 → + → Aether 中添加。",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    SectionTitle(
                        tr("Carrier profile", "پروفایل حامل", "ملف الناقل", "Perfil del portador", "Профиль носителя", "载体配置"),
                    )
                    OutlinedButton(
                        onClick = { pickerOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            chosen?.name ?: tr(
                                "Select profile",
                                "انتخاب پروفایل",
                                "اختر ملفًا",
                                "Elegir perfil",
                                "Выбрать профиль",
                                "选择配置",
                            ),
                            maxLines = 1,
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

    if (pickerOpen) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var query by remember { mutableStateOf("") }
        val options = remember(matching, query) { matching.filterByChainQuery(query) }
        ModalBottomSheet(
            onDismissRequest = { pickerOpen = false },
            sheetState = sheetState,
        ) {
            Column(Modifier.fillMaxWidth().imePadding()) {
                Text(
                    text = tr(
                        "Choose ${if (clean.isFirefox) "Firefox" else "Aether"} carrier",
                        "انتخاب حامل ${if (clean.isFirefox) "فایرفاکس" else "Aether"}",
                        "اختر ناقل ${if (clean.isFirefox) "Firefox" else "Aether"}",
                        "Elegir portador ${if (clean.isFirefox) "Firefox" else "Aether"}",
                        "Выбрать носитель ${if (clean.isFirefox) "Firefox" else "Aether"}",
                        "选择 ${if (clean.isFirefox) "Firefox" else "Aether"} 载体",
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "search") {
                        ChainSearchField(value = query, onValueChange = { query = it })
                    }
                    chainCandidateItems(
                        options = options,
                        leading = { p -> if (p.id == chosen?.id) "●" else "○" },
                        picked = { p -> p.id == chosen?.id },
                        onSelect = { p ->
                            pickerOpen = false
                            onChange(clean.copy(enabled = true, carrierProfileId = p.id))
                        },
                    )
                    if (options.isEmpty()) {
                        item(key = "none") {
                            Text(
                                stringResource(Res.string.chain_no_results, query),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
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
            .background(
                if (selected) accent.copy(alpha = 0.16f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            )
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
