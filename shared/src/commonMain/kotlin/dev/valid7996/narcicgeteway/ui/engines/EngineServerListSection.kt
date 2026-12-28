package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import dev.valid7996.narcicgeteway.shared.resources.ic_close
import dev.valid7996.narcicgeteway.shared.resources.ic_sync
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.components.NrgBadge
import dev.valid7996.narcicgeteway.ui.components.NrgSearchField
import dev.valid7996.narcicgeteway.ui.components.nrgPressScale
import dev.valid7996.narcicgeteway.ui.format.formatProfileProtocol
import dev.valid7996.narcicgeteway.ui.format.ltrIsolate
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.pingSoftTint
import dev.valid7996.narcicgeteway.ui.theme.pingTint
import org.jetbrains.compose.resources.painterResource

/**
 * Emits the searchable, pingable, selectable server list section for any engine inside
 * [EnginesScreen]'s lazy list without nesting scrollables. 4.4.0: shared search field, flag
 * badges, and a tinted latency pill per row; the function signature is unchanged.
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
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textSecondary,
                    )
                    NrgBadge(text = "${servers.size}", color = accent, soft = accent.copy(alpha = 0.14f))
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onSync != null) {
                        TextButton(
                            onClick = onSync,
                            enabled = !syncing,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                        ) {
                            if (syncing) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                            } else {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_sync),
                                    contentDescription = tr("Sync", "همگام‌سازی", "مزامنة", "Sincronizar", "Синк", "同步"),
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(
                                tr("Sync", "همگام‌سازی", "مزامنة", "Sincronizar", "Синк", "同步"),
                                color = palette.textSecondary,
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                    TextButton(
                        onClick = onPingAll,
                        enabled = !pingingAll && servers.isNotEmpty(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
                    ) {
                        if (pingingAll) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                        } else {
                            Icon(
                                painter = painterResource(Res.drawable.ic_bolt),
                                contentDescription = tr("Ping all", "پینگ همه", "بينغ الكل", "Probar todo", "Пинг всех", "全部测速"),
                                tint = accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            tr("Ping all", "پینگ همه", "بينغ الكل", "Probar todo", "Пинг всех", "全部测速"),
                            color = accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (pingProgress != null && pingProgress.second > 0) {
                LinearProgressIndicator(
                    progress = { (pingProgress.first.toFloat() / pingProgress.second.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = accent,
                    trackColor = palette.chipBg,
                )
            }

            NrgSearchField(
                query = searchQuery,
                onQueryChange = onSearchChange,
                placeholder = tr(
                    en = "Search server, country or protocol…",
                    fa = "جستجوی سرور، کشور یا پروتکل…",
                    ar = "ابحث عن خادم أو دولة أو بروتوكول…",
                    es = "Buscar servidor, país o protocolo…",
                    ru = "Поиск сервера, страны или протокола…",
                    zh = "搜索服务器、国家或协议…",
                ),
                palette = palette,
                accent = accent,
            )
        }
    }

    if (servers.isEmpty()) {
        item(key = "engine-servers-empty") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(palette.chipBg)
                    .padding(16.dp),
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
                    fontSize = 13.sp,
                    color = palette.textSecondary,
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
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
                NrgBadge(text = "${manualServers.size}", color = accent, soft = accent.copy(alpha = 0.14f))
            }
        }
        // One lazy item per row (not one card wrapping all rows) so long lists stay cheap to compose.
        items(manualServers, key = { "manual-${it.id}" }) { profile ->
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
    }

    items(poolServers, key = { it.id }) { profile ->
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
    val interaction = androidx.compose.foundation.interaction.MutableInteractionSource()
    val ms = profile.lastPingMs
    val hasPing = ms != null && ms > 0 && ms != PingService.FAILED_PING
    val cc = profile.countryCode?.trim()?.uppercase()

    val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    androidx.compose.material3.Surface(
        shape = shape,
        color = if (active) accent.copy(alpha = if (palette.isDark) 0.14f else 0.08f) else palette.cardSurface,
        border = androidx.compose.foundation.BorderStroke(if (active) 1.5.dp else 1.dp, if (active) accent else palette.hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .nrgPressScale(interaction, pressedScale = 0.985f)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!cc.isNullOrBlank()) {
                FlagBadge(countryCode = cc, size = 26.dp, bordered = true)
            } else {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = EngineIcons.PublicGlobe,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = dev.valid7996.narcicgeteway.ui.format.localizedProfileName(profile),
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (active) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check),
                            contentDescription = tr("Active", "فعال", "نشط", "Activo", "Активен", "已激活"),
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
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Latency pill (tinted by real ping) + per-row ping button + optional delete
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (ms != null) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(palette.pingSoftTint(if (hasPing) ms else null))
                            .border(1.dp, palette.hairline, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = if (hasPing) ltrIsolate("$ms ms") else tr("Timeout", "تایم‌اوت", "انتهت المهلة", "Agotado", "Тайм-аут", "超时"),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = if (hasPing) palette.pingTint(ms) else palette.danger,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(palette.chipBg)
                        .clickable(enabled = !pinging, onClick = onPing),
                    contentAlignment = Alignment.Center,
                ) {
                    if (pinging) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                    } else {
                        Icon(
                            painter = painterResource(Res.drawable.ic_bolt),
                            contentDescription = tr("Ping", "پینگ", "بينغ", "Ping", "Пинг", "测速"),
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (onDelete != null) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDelete),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_close),
                            contentDescription = tr("Delete", "حذف", "حذف", "Eliminar", "Удалить", "删除"),
                            tint = palette.textSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }
        }
    }
}
