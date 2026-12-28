package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.components.NrgBadge
import dev.valid7996.narcicgeteway.ui.components.NrgCard
import dev.valid7996.narcicgeteway.ui.components.NrgIcons
import dev.valid7996.narcicgeteway.ui.components.NrgInsetDivider
import dev.valid7996.narcicgeteway.ui.components.nrgPressScale
import dev.valid7996.narcicgeteway.ui.format.ltrIsolate
import dev.valid7996.narcicgeteway.ui.format.localizedProfileName
import dev.valid7996.narcicgeteway.ui.theme.NrgSheetShape
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.pingSoftTint
import dev.valid7996.narcicgeteway.ui.theme.pingTint
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.painterResource

/** Lantern brand accent — warm amber, distinct from the emerald app accent. */
internal val LANTERN_ACCENT = Color(0xFFF59E0B)

/**
 * Places with measured latency first (lowest first), unmeasured after them alphabetically.
 * Stable, so a re-ping never reshuffles rows that kept their relative rank.
 */
internal fun sortLanternLocations(
    locations: List<VpnProfile>,
    activeId: String?,
): List<VpnProfile> {
    val measured = locations.filter { (it.lastPingMs ?: 0) > 0 && it.lastPingMs != PingService.FAILED_PING }
        .sortedWith(compareBy<VpnProfile> { it.lastPingMs ?: Int.MAX_VALUE }.thenBy { it.name })
    val unmeasured = locations.filter { it !in measured }.sortedBy { it.name }
    return measured + unmeasured
}

/** One Lantern location: flag, name, live ping pill, ping button, active check. */
@Composable
internal fun LanternLocationRow(
    profile: VpnProfile,
    active: Boolean,
    isFastest: Boolean,
    pinging: Boolean,
    accent: Color,
    palette: NaturalPalette,
    onClick: () -> Unit,
    onPing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val ms = profile.lastPingMs
    val hasPing = ms != null && ms > 0 && ms != PingService.FAILED_PING

    Row(
        modifier = modifier
            .fillMaxWidth()
            .nrgPressScale(interaction, pressedScale = 0.985f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlagBadge(countryCode = profile.countryCode, size = 26.dp, bordered = true)

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = localizedProfileName(profile),
                    fontSize = 14.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isFastest && hasPing) {
                    NrgBadge(
                        text = tr("Fastest", "سریع‌ترین", "الأسرع", "Más rápido", "Быстрейший", "最快"),
                        color = palette.onAccentSoft,
                        soft = palette.accentSoft,
                    )
                }
            }
            Text(
                text = profile.countryCode?.uppercase().orEmpty(),
                fontSize = 11.5.sp,
                color = palette.textSecondary,
                maxLines = 1,
            )
        }

        if (active) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(palette.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_check),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
            }
        }

        // Ping pill — green / amber / red by latency, neutral while unknown
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.pingSoftTint(if (hasPing) ms else null))
                .then(if (!hasPing) Modifier.border(1.dp, palette.hairline, CircleShape) else Modifier)
                .clickable(enabled = !pinging, onClick = onPing)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (pinging) {
                    CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp, color = accent)
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_bolt),
                        contentDescription = tr("Ping", "پینگ", "بينغ", "Ping", "Пинг", "测速"),
                        tint = if (hasPing) palette.pingTint(ms) else palette.textSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = when {
                        pinging -> "…"
                        hasPing -> ltrIsolate("$ms ms")
                        ms != null -> tr("Timeout", "تایم‌اوت", "انتهت المهلة", "Agotado", "Тайм-аут", "超时")
                        else -> tr("Test", "تست", "اختبار", "Probar", "Тест", "测试")
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (hasPing) palette.pingTint(ms) else palette.textSecondary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Lantern location list — used both inline (engine detail page) and inside
 * [LanternLocationSheet]. Shows every exit with its flag and real measured latency.
 */
@Composable
internal fun LanternLocationList(
    locations: List<VpnProfile>,
    activeId: String?,
    pingingAll: Boolean,
    pingProgress: Pair<Int, Int>?,
    pingingId: String?,
    syncing: Boolean,
    palette: NaturalPalette,
    modifier: Modifier = Modifier,
    onSync: (() -> Unit)? = null,
    onPingAll: () -> Unit,
    onPingSingle: (VpnProfile) -> Unit,
    onSelect: (VpnProfile) -> Unit,
) {
    val sorted = remember(locations, activeId) { sortLanternLocations(locations, activeId) }
    val fastestId = sorted.firstOrNull { (it.lastPingMs ?: 0) > 0 && it.lastPingMs != PingService.FAILED_PING }?.id
    val measuredCount = locations.count { (it.lastPingMs ?: 0) > 0 && it.lastPingMs != PingService.FAILED_PING }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = tr("Locations", "لوکیشن‌ها", "المواقع", "Ubicaciones", "Локации", "地区"),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textSecondary,
                )
                Text(
                    text = if (measuredCount > 0) {
                        tr(
                            "$measuredCount of ${locations.size} measured",
                            "$measuredCount از ${locations.size} اندازه‌گیری شد",
                            "تم قياس $measuredCount من ${locations.size}",
                            "$measuredCount de ${locations.size} medidos",
                            "Измерено $measuredCount из ${locations.size}",
                            "已测 $measuredCount / ${locations.size}",
                        )
                    } else {
                        tr(
                            "Tap a bolt to measure real latency",
                            "برای اندازه‌گیری پینگ واقعی، آذرخش را بزنید",
                            "اضغط البرق لقياس البينغ الحقيقي",
                            "Toca el rayo para medir la latencia real",
                            "Нажмите молнию, чтобы измерить реальный пинг",
                            "点击闪电测实际延迟",
                        )
                    },
                    fontSize = 11.5.sp,
                    color = palette.textTertiary,
                )
            }
            if (onSync != null) {
                TextButton(
                    onClick = onSync,
                    enabled = !syncing,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    if (syncing) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = LANTERN_ACCENT)
                    } else {
                        Icon(
                            painter = painterResource(Res.drawable.ic_sync),
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Sync", "همگام‌سازی", "مزامنة", "Sincronizar", "Синк", "同步"), color = palette.textSecondary, fontSize = 12.5.sp)
                }
            }
            TextButton(
                onClick = onPingAll,
                enabled = !pingingAll && locations.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 8.dp),
            ) {
                if (pingingAll) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = LANTERN_ACCENT)
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_bolt),
                        contentDescription = null,
                        tint = LANTERN_ACCENT,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(tr("Ping all", "پینگ همه", "بينغ الكل", "Probar todo", "Пинг всех", "全部测速"), color = LANTERN_ACCENT, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (pingProgress != null && pingProgress.second > 0) {
            LinearProgressIndicator(
                progress = { (pingProgress.first.toFloat() / pingProgress.second.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = LANTERN_ACCENT,
                trackColor = palette.chipBg,
            )
        }

        if (sorted.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(palette.chipBg)
                    .padding(16.dp),
            ) {
                Text(
                    text = tr(
                        "No Lantern locations yet. Tap Sync to fetch the list.",
                        "هنوز لوکیشنی برای Lantern نیست. برای دریافت لیست، همگام‌سازی را بزنید.",
                        "لا توجد مواقع Lantern بعد. اضغط مزامنة لجلب القائمة.",
                        "Aún no hay ubicaciones de Lantern. Toca Sincronizar.",
                        "Локаций Lantern пока нет. Нажмите «Синк».",
                        "尚无 Lantern 地区，点击同步获取列表。",
                    ),
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                )
            }
        } else {
            NrgCard(palette = palette) {
                sorted.forEachIndexed { index, profile ->
                    LanternLocationRow(
                        profile = profile,
                        active = profile.id == activeId,
                        isFastest = profile.id == fastestId,
                        pinging = pingingId == profile.id,
                        accent = LANTERN_ACCENT,
                        palette = palette,
                        onClick = { onSelect(profile) },
                        onPing = { onPingSingle(profile) },
                    )
                    if (index < sorted.lastIndex) NrgInsetDivider(insetStart = 62.dp, insetEnd = 14.dp, palette = palette)
                }
            }
        }
    }
}

/** Bottom-sheet variant: "choose a Lantern location" with flags + real ping. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LanternLocationSheet(
    locations: List<VpnProfile>,
    activeId: String?,
    pingingAll: Boolean,
    pingProgress: Pair<Int, Int>?,
    pingingId: String?,
    syncing: Boolean,
    onDismiss: () -> Unit,
    onSync: (() -> Unit)?,
    onPingAll: () -> Unit,
    onPingSingle: (VpnProfile) -> Unit,
    onSelect: (VpnProfile) -> Unit,
) {
    val palette = rememberNaturalPalette()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.cardElevated,
        shape = NrgSheetShape,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(LANTERN_ACCENT.copy(alpha = if (palette.isDark) 0.20f else 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(imageVector = NrgIcons.Lantern, contentDescription = null, tint = LANTERN_ACCENT, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = tr("Choose a Lantern location", "انتخاب لوکیشن Lantern", "اختر موقع Lantern", "Elige una ubicación de Lantern", "Выберите локацию Lantern", "选择 Lantern 地区"),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = tr("Free · real ping per country", "رایگان · پینگ واقعی هر کشور", "مجاني · بينغ حقيقي لكل دولة", "Gratis · ping real por país", "Бесплатно · реальный пинг по странам", "免费 · 各国真实延迟"),
                        fontSize = 12.sp,
                        color = palette.textSecondary,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "lantern-list") {
                    LanternLocationList(
                        locations = locations,
                        activeId = activeId,
                        pingingAll = pingingAll,
                        pingProgress = pingProgress,
                        pingingId = pingingId,
                        syncing = syncing,
                        palette = palette,
                        onSync = onSync,
                        onPingAll = onPingAll,
                        onPingSingle = onPingSingle,
                        onSelect = onSelect,
                    )
                }
            }
        }
    }
}
