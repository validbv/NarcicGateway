package dev.valid7996.narcicgeteway.ui.engines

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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_close
import dev.valid7996.narcicgeteway.shared.resources.ic_search
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.format.formatProfileProtocol
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import org.jetbrains.compose.resources.painterResource

/**
 * Emits the searchable, pingable, selectable server list section for any engine inside
 * [EnginesScreen]'s lazy list without nesting scrollables.
 */
internal fun LazyListScope.engineServerListItems(
    sectionTitle: String,
    accent: Color,
    palette: NaturalPalette,
    servers: List<VpnProfile>,
    activeId: String?,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    pingingAll: Boolean,
    pingProgress: Pair<Int, Int>?,
    syncing: Boolean,
    pingingServerId: String?,
    onPingAll: () -> Unit,
    onSync: (() -> Unit)?,
    onPingSingle: (VpnProfile) -> Unit,
    onSelectServer: (VpnProfile) -> Unit,
    onDeleteServer: ((VpnProfile) -> Unit)? = null,
    manualSectionTitle: String? = null,
    isManualItem: ((VpnProfile) -> Boolean)? = null,
) {
    val manualServers = if (isManualItem != null) servers.filter(isManualItem) else emptyList()
    val poolServers = if (isManualItem != null) servers.filterNot(isManualItem) else servers
    item(key = "engine-servers-header") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HorizontalDivider(color = palette.hairline)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = sectionTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Surface(shape = CircleShape, color = accent.copy(alpha = 0.14f)) {
                        Text(
                            text = "${servers.size}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onSync != null) {
                        Surface(
                            shape = CircleShape,
                            color = palette.cardSurface,
                            border = BorderStroke(1.dp, palette.hairline),
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !syncing) { onSync() },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (syncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                                } else {
                                    Icon(
                                        painter = painterResource(Res.drawable.ic_sync),
                                        contentDescription = "Sync",
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = palette.cardSurface,
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !pingingAll && servers.isNotEmpty()) { onPingAll() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (pingingAll) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                            } else {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_bolt),
                                    contentDescription = "Ping all",
                                    tint = accent,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (pingProgress != null && pingProgress.second > 0) {
                LinearProgressIndicator(
                    progress = { (pingProgress.first.toFloat() / pingProgress.second.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = accent,
                    trackColor = palette.cardSecondary,
                )
            }

            // Slim Search Input matching ServersScreen style
            Surface(
                shape = RoundedCornerShape(11.dp),
                color = if (palette.isDark) Color(0x14FFFFFF) else Color(0x1F767680),
                modifier = Modifier.fillMaxWidth().height(38.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_search),
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = tr(
                                    en = "Search server, country or protocol…",
                                    fa = "جستجوی سرور، کشور یا پروتکل…",
                                    ar = "ابحث عن خادم أو دولة أو بروتوكول…",
                                    es = "Buscar servidor, país o protocolo…",
                                    ru = "Поиск сервера, страны или протокола…",
                                    zh = "搜索服务器、国家或协议…",
                                ),
                                color = palette.textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchChange,
                            singleLine = true,
                            textStyle = TextStyle(color = palette.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = "Clear",
                            tint = palette.textSecondary,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { onSearchChange("") },
                        )
                    }
                }
            }
        }
    }

    if (servers.isEmpty()) {
        item(key = "engine-servers-empty") {
            Surface(
                color = palette.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (searchQuery.isNotBlank()) {
                        tr(
                            en = "No server matched this filter.",
                            fa = "سروری با این فیلتر پیدا نشد.",
                            ar = "لم يتم العثور على خادم مطابق.",
                            es = "No se encontró ningún servidor con este filtro.",
                            ru = "Серверы по фильтру не найдены.",
                            zh = "未找到匹配此筛选的服务器。",
                        )
                    } else {
                        tr(
                            en = "No servers configured for this engine yet.",
                            fa = "سروری برای این موتور ثبت نشده است.",
                            ar = "لم يتم تسجيل خوادم لهذا المحرك بعد.",
                            es = "Aún no hay servidores registrados para este motor.",
                            ru = "Для этого движка ещё нет серверов.",
                            zh = "此引擎尚未配置任何服务器。",
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
        return
    }

    if (manualServers.isNotEmpty()) {
        item(key = "engine-servers-manual-header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = manualSectionTitle ?: tr(
                        en = "My Custom Additions",
                        fa = "شخصی / افزودهٔ من",
                        ar = "إضافاتي المخصصة",
                        es = "Mis añadidos",
                        ru = "Мои добавленные",
                        zh = "我的自定义添加",
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                Surface(shape = CircleShape, color = accent.copy(alpha = 0.14f)) {
                    Text(
                        text = "${manualServers.size}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        itemsIndexed(manualServers, key = { index, profile -> "manual-$index-${profile.id}" }) { _, profile ->
            EngineServerItemRow(
                profile = profile,
                active = profile.id == activeId,
                pinging = pingingServerId == profile.id,
                accent = accent,
                palette = palette,
                onPing = { onPingSingle(profile) },
                onClick = { onSelectServer(profile) },
                onDelete = onDeleteServer?.let { del -> { del(profile) } },
            )
        }
        if (poolServers.isNotEmpty()) {
            item(key = "engine-servers-pool-divider") {
                HorizontalDivider(color = palette.hairline, modifier = Modifier.padding(vertical = 4.dp))
            }
        }
    }

    itemsIndexed(poolServers, key = { index, profile -> "pool-$index-${profile.id}" }) { _, profile ->
        EngineServerItemRow(
            profile = profile,
            active = profile.id == activeId,
            pinging = pingingServerId == profile.id,
            accent = accent,
            palette = palette,
            onPing = { onPingSingle(profile) },
            onClick = { onSelectServer(profile) },
            onDelete = if (onDeleteServer != null &&
                (profile.windscribeSettings()?.isManualImport == true || profile.argoSettings()?.userAdded == true)
            ) {
                { onDeleteServer(profile) }
            } else {
                null
            },
        )
    }
}

@Composable
private fun EngineServerItemRow(
    profile: VpnProfile,
    active: Boolean,
    pinging: Boolean,
    accent: Color,
    palette: NaturalPalette,
    onPing: () -> Unit,
    onClick: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val borderColor = if (active) accent else palette.hairline
    val bgColor = if (active) accent.copy(alpha = if (palette.isDark) 0.14f else 0.08f) else palette.cardSurface

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (active) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val cc = profile.countryCode?.trim()?.uppercase()?.takeIf { it.length == 2 }
            if (cc != null) {
                FlagBadge(countryCode = cc, size = 30.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "🌐", fontSize = 15.sp)
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = dev.valid7996.narcicgeteway.ui.format.localizedProfileName(profile),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (active) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check),
                            contentDescription = "Active",
                            tint = accent,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }

                val subDetail = buildString {
                    append(formatProfileProtocol(profile))
                    profile.windscribeSettings()?.load?.let { l ->
                        append(" · ").append(l).append('%')
                    }
                }
                Text(
                    text = subDetail,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Live ping readout + test button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val ms = profile.lastPingMs
                if (ms != null) {
                    val pingColor = when {
                        // -2: measurable only through its own live tunnel
                        // (Lantern) and not connected — not a failure.
                        ms == -2 -> palette.textSecondary
                        // -3: VeePN guest sync has not produced usable
                        // servers yet — not a measured timeout.
                        ms == -3 -> palette.textSecondary
                        ms <= 0 -> Color(0xFFEF4444)
                        ms < 250 -> Color(0xFF10B981)
                        ms < 600 -> Color(0xFFD97706)
                        else -> Color(0xFFEF4444)
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = when {
                                ms > 0 -> "$ms ms"
                                ms == -2 -> tr("Connect first", "نیاز به اتصال", "اتصل أولاً", "Conéctate primero", "Сначала подключитесь", "先连接")
                                ms == -3 -> tr("Guest sync", "همگام مهمان", "مزامنة الضيف", "Sinc. invitado", "Синхр. гостя", "访客同步")
                                else -> tr("Timeout", "تایم‌اوت", "انتهت المهلة", "Agotado", "Тайм-аут", "超时")
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = pingColor,
                        )
                    }
                }
                IconButton(
                    onClick = onPing,
                    enabled = !pinging,
                    modifier = Modifier.size(30.dp),
                ) {
                    if (pinging) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                    } else {
                        Icon(
                            painter = painterResource(Res.drawable.ic_bolt),
                            contentDescription = "Ping",
                            tint = accent.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = "Delete",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}
