package dev.valid7996.narcicgeteway.ui.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.core.AutoSelect
import dev.valid7996.narcicgeteway.data.net.PingCoordinator
import dev.valid7996.narcicgeteway.domain.config.Subscription
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_cancel
import dev.valid7996.narcicgeteway.shared.resources.action_delete
import dev.valid7996.narcicgeteway.shared.resources.group_all
import dev.valid7996.narcicgeteway.shared.resources.group_manual
import dev.valid7996.narcicgeteway.shared.resources.groups_move
import dev.valid7996.narcicgeteway.shared.resources.ic_add
import dev.valid7996.narcicgeteway.shared.resources.ic_add_link
import dev.valid7996.narcicgeteway.shared.resources.ic_close
import dev.valid7996.narcicgeteway.shared.resources.ic_delete
import dev.valid7996.narcicgeteway.shared.resources.ic_dns
import dev.valid7996.narcicgeteway.shared.resources.ic_key
import dev.valid7996.narcicgeteway.shared.resources.ic_more_vert
import dev.valid7996.narcicgeteway.shared.resources.ic_search
import dev.valid7996.narcicgeteway.shared.resources.ic_speed
import dev.valid7996.narcicgeteway.shared.resources.nav_servers
import dev.valid7996.narcicgeteway.shared.resources.ping_progress_real
import dev.valid7996.narcicgeteway.shared.resources.ping_progress_tcp
import dev.valid7996.narcicgeteway.shared.resources.ping_stop
import dev.valid7996.narcicgeteway.shared.resources.ping_test
import dev.valid7996.narcicgeteway.shared.resources.select_all
import dev.valid7996.narcicgeteway.shared.resources.select_count
import dev.valid7996.narcicgeteway.shared.resources.select_none
import dev.valid7996.narcicgeteway.shared.resources.servers_actions
import dev.valid7996.narcicgeteway.shared.resources.servers_add
import dev.valid7996.narcicgeteway.shared.resources.servers_count
import dev.valid7996.narcicgeteway.shared.resources.subs_title
import dev.valid7996.narcicgeteway.ui.servers.AutoSelectCard
import dev.valid7996.narcicgeteway.ui.theme.HarmonizedThemePalette
import dev.valid7996.narcicgeteway.ui.theme.Personalization
import dev.valid7996.narcicgeteway.ui.theme.harmonizedPaletteFor
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

/**
 * Workstation Servers Workspace rendered strictly for Desktop (`platform.isComputer`).
 * Replaces horizontal subscription tabs with a vertical subscription folder panel on the start side
 * for effortless 1-click switching across subscriptions alongside a live search & responsive grid.
 */
@Composable
fun DesktopServersPanel(
    servers: List<VpnProfile>,
    subscriptions: List<Subscription>,
    shown: List<VpnProfile>,
    groupIndex: Int,
    showAllGroup: Boolean,
    activeId: String?,
    personalization: Personalization,
    initialColumns: Int,
    selecting: Boolean,
    selectedIds: Set<String>,
    autoId: String,
    autoLabel: String,
    autoMembers: List<VpnProfile>,
    autoLive: AutoSelect.Session?,
    pingProgress: PingCoordinator.Progress?,
    onSelectGroup: (Int) -> Unit,
    onOpenSubActions: (Subscription) -> Unit,
    onManageSubs: () -> Unit,
    onAddServer: () -> Unit,
    onOpenDeviceCode: () -> Unit,
    onColumnsChanged: (Int) -> Unit,
    onStopPing: () -> Unit,
    pingMenuContent: @Composable ColumnScope.(dismiss: () -> Unit, visibleTargets: List<VpnProfile>) -> Unit,
    overflowMenuContent: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
    onToggleSelectAll: (List<String>) -> Unit,
    onMoveSelection: () -> Unit,
    onDeleteSelection: () -> Unit,
    onCancelSelecting: () -> Unit,
    onSelectAuto: () -> Unit,
    onOpenAutoDetails: () -> Unit,
    onReorder: (List<String>) -> Unit,
    serverCard: @Composable (profile: VpnProfile, cols: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val palette = harmonizedPaletteFor(
        profileId = personalization.themeProfileId,
        dark = isDark,
        amoled = personalization.amoledBlack,
    )

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var desktopCols by rememberSaveable(initialColumns) {
        mutableIntStateOf(if (initialColumns in 2..3) initialColumns else 2)
    }
    var pingMenuOpen by remember { mutableStateOf(false) }
    var overflowMenuOpen by remember { mutableStateOf(false) }

    val visibleServers = remember(shown, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            shown
        } else {
            shown.filter { p ->
                p.name.contains(q, ignoreCase = true) ||
                    p.address.contains(q, ignoreCase = true) ||
                    p.protocol.contains(q, ignoreCase = true) ||
                    (p.countryCode?.contains(q, ignoreCase = true) == true)
            }
        }
    }
    val visibleIds = remember(visibleServers) { visibleServers.map { it.id } }
    val countsBySub = remember(servers) { servers.groupingBy { it.subscriptionId }.eachCount() }
    val activeSub = if (groupIndex >= 2) subscriptions.getOrNull(groupIndex - 2) else null

    Row(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bgTop, palette.bgBottom))),
    ) {
        // 1. Vertical Subscription Folder Rail (Start edge: Right in RTL, Left in LTR)
        Column(
            modifier = Modifier
                .width(244.dp)
                .fillMaxHeight()
                .background(palette.cardBg.copy(alpha = if (isDark) 0.72f else 0.92f))
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = tr("Subscriptions", "فهرست اشتراک‌ها", "قائمة الاشتراكات", "Suscripciones", "Подписки", "订阅列表"),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.ink,
                    )
                    Text(
                        text = tr(
                            "${subscriptions.size} subs · ${servers.size} servers",
                            "${subscriptions.size} اشتراک · ${servers.size} سرور",
                            "${subscriptions.size} اشتراك · ${servers.size} خادم",
                            "${subscriptions.size} subs · ${servers.size} servidores",
                            "Подписок: ${subscriptions.size} · серверов: ${servers.size}",
                            "${subscriptions.size} 个订阅 · ${servers.size} 个服务器",
                        ),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.subInk,
                    )
                }
                Surface(
                    onClick = onManageSubs,
                    shape = RoundedCornerShape(10.dp),
                    color = palette.accent.copy(alpha = if (isDark) 0.18f else 0.11f),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_add_link),
                            contentDescription = stringResource(Res.string.subs_title),
                            tint = palette.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(Res.string.subs_title),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isDark) palette.ink else palette.accent,
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.subtleBorder.copy(alpha = 0.65f))

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (showAllGroup) {
                    item(key = "desk-sub-all") {
                        SubscriptionFolderRow(
                            name = stringResource(Res.string.group_all),
                            count = servers.size,
                            selected = groupIndex == 0,
                            quotaBadge = null,
                            palette = palette,
                            isDark = isDark,
                            onClick = { onSelectGroup(0) },
                            onMoreClick = null,
                        )
                    }
                }
                item(key = "desk-sub-manual") {
                    val manualIdx = if (showAllGroup) 1 else 0
                    SubscriptionFolderRow(
                        name = stringResource(Res.string.group_manual),
                        count = countsBySub[""] ?: 0,
                        selected = groupIndex == manualIdx,
                        quotaBadge = null,
                        palette = palette,
                        isDark = isDark,
                        onClick = { onSelectGroup(manualIdx) },
                        onMoreClick = null,
                    )
                }
                if (subscriptions.isNotEmpty()) {
                    item(key = "desk-sub-divider") {
                        HorizontalDivider(
                            color = palette.subtleBorder.copy(alpha = 0.45f),
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
                itemsIndexed(subscriptions, key = { idx, sub -> "sub-$idx-${sub.id}" }) { idx, sub ->
                    val targetIdx = idx + 2
                    SubscriptionFolderRow(
                        name = sub.name,
                        count = countsBySub[sub.id] ?: 0,
                        selected = groupIndex == targetIdx,
                        quotaBadge = sub.formatQuotaBadge(),
                        palette = palette,
                        isDark = isDark,
                        onClick = { onSelectGroup(targetIdx) },
                        onMoreClick = { onOpenSubActions(sub) },
                    )
                }
            }
        }

        // Hairline divider separating subscription panel from server grid
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(palette.subtleBorder),
        )

        // 2. Main Desktop Server Grid Area
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(top = 16.dp),
        ) {
            // Top Toolbar: Title, Search, Ping, Columns, Add, More
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.accent.copy(alpha = if (isDark) 0.18f else 0.12f))
                            .border(1.dp, palette.accent.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_dns),
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Column {
                        Text(
                            text = activeSub?.name ?: stringResource(Res.string.nav_servers),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.sp,
                            ),
                            color = palette.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (visibleServers.isEmpty()) tr("No items", "بدون مورد", "لا توجد عناصر", "Sin elementos", "Нет элементов", "无项目") else stringResource(Res.string.servers_count, visibleServers.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.subInk,
                        )
                    }
                }

                // Live Search Box
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = tr(
                                "Search server, country, or protocol...",
                                "جستجوی سرور، کشور یا پروتکل...",
                                "ابحث عن الخادم أو الدولة أو البروتوكول...",
                                "Buscar servidor, país o protocolo...",
                                "Поиск сервера, страны или протокола...",
                                "搜索服务器、国家或协议...",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.subInk,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            painter = painterResource(Res.drawable.ic_search),
                            contentDescription = null,
                            tint = palette.subInk,
                            modifier = Modifier.size(17.dp),
                        )
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_close),
                                    contentDescription = null,
                                    tint = palette.subInk,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    } else null,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = palette.cardBg,
                        unfocusedContainerColor = palette.cardBg,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.subtleBorder,
                        focusedTextColor = palette.ink,
                        unfocusedTextColor = palette.ink,
                    ),
                    textStyle = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f).height(46.dp),
                )

                // Columns Switch (1 / 2 / 3)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.cardBg,
                    border = BorderStroke(1.dp, palette.subtleBorder),
                ) {
                    Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf(1, 2, 3).forEach { cols ->
                            val active = desktopCols == cols
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) palette.accent else Color.Transparent)
                                    .clickable {
                                        desktopCols = cols
                                        onColumnsChanged(cols)
                                    }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "$cols",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (active) {
                                        if (palette.accent.luminance() > 0.6f) Color.Black else Color.White
                                    } else {
                                        palette.subInk
                                    },
                                )
                            }
                        }
                    }
                }

                // Ping Button or Stop
                if (pingProgress != null) {
                    Surface(
                        onClick = onStopPing,
                        shape = RoundedCornerShape(11.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_close),
                                contentDescription = stringResource(Res.string.ping_stop),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(Res.string.ping_stop),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                } else {
                    Box {
                        Surface(
                            onClick = { pingMenuOpen = true },
                            shape = RoundedCornerShape(11.dp),
                            color = palette.cardBg,
                            border = BorderStroke(1.dp, palette.subtleBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_speed),
                                    contentDescription = stringResource(Res.string.ping_test),
                                    tint = palette.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(Res.string.ping_test),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = palette.ink,
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = pingMenuOpen,
                            onDismissRequest = { pingMenuOpen = false },
                        ) {
                            pingMenuContent({ pingMenuOpen = false }, visibleServers)
                        }
                    }
                }

                // Add Server Primary Action
                Surface(
                    onClick = onAddServer,
                    shape = RoundedCornerShape(11.dp),
                    color = palette.accent,
                ) {
                    val addTint = if (palette.accent.luminance() > 0.6f) Color.Black else Color.White
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_add),
                            contentDescription = null,
                            tint = addTint,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(Res.string.servers_add),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = addTint,
                        )
                    }
                }

                // Device Code Quick Button
                IconButton(onClick = onOpenDeviceCode, modifier = Modifier.size(36.dp)) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_key),
                        contentDescription = null,
                        tint = palette.subInk,
                        modifier = Modifier.size(18.dp),
                    )
                }

                // More Actions Menu
                Box {
                    IconButton(onClick = { overflowMenuOpen = true }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_more_vert),
                            contentDescription = stringResource(Res.string.servers_actions),
                            tint = palette.ink,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = overflowMenuOpen,
                        onDismissRequest = { overflowMenuOpen = false },
                    ) {
                        overflowMenuContent { overflowMenuOpen = false }
                    }
                }
            }

            pingProgress?.let { p ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        text = stringResource(
                            if (p.real) Res.string.ping_progress_real else Res.string.ping_progress_tcp,
                            p.done,
                            p.total,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.subInk,
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { if (p.total <= 0) 0f else (p.done.toFloat() / p.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().clip(CircleShape),
                        color = palette.accent,
                    )
                }
            }

            // Active Subscription Quota Banner
            if (activeSub != null && (activeSub.total != null || activeSub.expireAt != null || activeSub.used != null)) {
                Surface(
                    onClick = { onOpenSubActions(activeSub) },
                    color = palette.cardBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.subtleBorder),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = activeSub.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                activeSub.formatQuotaBadge()?.let { badge ->
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.connected.copy(alpha = 0.16f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = badge,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = palette.connected,
                                        )
                                    }
                                }
                                Text(
                                    text = tr("Manage subscription", "مدیریت اشتراک", "إدارة الاشتراك", "Gestionar suscripción", "Управление подпиской", "管理订阅"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.accent,
                                )
                            }
                        }
                        val subUsed = activeSub.used
                        if (activeSub.total != null && activeSub.total > 0 && subUsed != null) {
                            val fraction = (subUsed.toDouble() / activeSub.total).toFloat().coerceIn(0f, 1f)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                                color = if (fraction > 0.9f) Color(0xFFEF4444) else if (fraction > 0.75f) Color(0xFFF59E0B) else palette.connected,
                                trackColor = palette.subtleBorder,
                            )
                        }
                    }
                }
            }

            // Selection Bulk Action Bar
            AnimatedVisibility(visible = selecting) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(Res.string.select_count, selectedIds.size),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onToggleSelectAll(visibleIds) }) {
                            Text(
                                stringResource(
                                    if (selectedIds.size == visibleIds.size && visibleIds.isNotEmpty()) {
                                        Res.string.select_none
                                    } else {
                                        Res.string.select_all
                                    }
                                )
                            )
                        }
                        IconButton(
                            onClick = onMoveSelection,
                            enabled = selectedIds.isNotEmpty() && subscriptions.isNotEmpty(),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_add_link),
                                contentDescription = stringResource(Res.string.groups_move),
                            )
                        }
                        IconButton(onClick = onDeleteSelection, enabled = selectedIds.isNotEmpty()) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_delete),
                                contentDescription = stringResource(Res.string.action_delete),
                            )
                        }
                        IconButton(onClick = onCancelSelecting) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_close),
                                contentDescription = stringResource(Res.string.action_cancel),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (visibleServers.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) {
                                tr(
                                    "No servers matched your search",
                                    "هیچ سروری با این جستجو یافت نشد",
                                    "لم يتم العثور على خوادم تطابق بحثك",
                                    "No hay servidores que coincidan",
                                    "Серверы по запросу не найдены",
                                    "未找到匹配的服务器",
                                )
                            } else {
                                tr(
                                    "No servers in this section yet",
                                    "در این بخش سروری ثبت نشده است",
                                    "لا توجد خوادم في هذا القسم بعد",
                                    "Aún no hay servidores en esta sección",
                                    "В этом разделе пока нет серверов",
                                    "此分组暂无服务器",
                                )
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.ink,
                        )
                        Text(
                            text = tr(
                                "Use Add Server or Subscriptions to import configs or subscription links.",
                                "با دکمه «افزودن سرور» یا «اشتراک‌ها» می‌توانید پیکربندی یا لینک ساب خود را اضافه کنید.",
                                "استخدم زر إضافة خادم أو الاشتراكات لإضافة إعداداتك أو روابط الاشتراك.",
                                "Usa Añadir servidor o Suscripciones para agregar configuraciones o enlaces.",
                                "Используйте «Добавить» или «Подписки» для добавления конфигов или ссылок.",
                                "使用“添加服务器”或“订阅”来导入配置或订阅链接。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.subInk,
                        )
                    }
                }
            } else {
                val gridState = rememberLazyGridState()
                var order by remember { mutableStateOf(visibleServers) }
                LaunchedEffect(visibleServers) { order = visibleServers }
                val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
                    val fromIdx = order.indexOfFirst { it.id == from.key }
                    val toIdx = order.indexOfFirst { it.id == to.key }
                    if (fromIdx >= 0 && toIdx >= 0) {
                        order = order.toMutableList().apply { add(toIdx, removeAt(fromIdx)) }
                    }
                }

                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(desktopCols),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (autoMembers.size >= 2 && searchQuery.isBlank()) {
                        item(key = "desktop-auto-select", span = { GridItemSpan(maxLineSpan) }) {
                            AutoSelectCard(
                                groupLabel = autoLabel,
                                memberCount = autoMembers.size,
                                active = activeId == autoId,
                                live = autoLive,
                                memberName = { id -> servers.firstOrNull { it.id == id }?.name },
                                onSelect = onSelectAuto,
                                onDetails = onOpenAutoDetails,
                                personalization = personalization,
                            )
                        }
                    }

                    gridItemsIndexed(order, key = { index, p -> "${p.id}#$index" }) { index, profile ->
                        ReorderableItem(reorderState, key = "${profile.id}#$index") {
                            Box(
                                Modifier
                                    .then(if (desktopCols > 1) Modifier.fillMaxHeight() else Modifier)
                                    .then(
                                        if (selecting || searchQuery.isNotBlank()) Modifier
                                        else Modifier.longPressDraggableHandle(
                                            onDragStopped = { onReorder(order.map { it.id }) },
                                        )
                                    ),
                            ) {
                                serverCard(profile, desktopCols)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubscriptionFolderRow(
    name: String,
    count: Int,
    selected: Boolean,
    quotaBadge: String?,
    palette: HarmonizedThemePalette,
    isDark: Boolean,
    onClick: () -> Unit,
    onMoreClick: (() -> Unit)?,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) palette.accent.copy(alpha = if (isDark) 0.18f else 0.12f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, palette.accent.copy(alpha = 0.6f)) else null,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) palette.accent else Color.Transparent),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 12.5.sp,
                    ),
                    color = if (selected) palette.ink else palette.ink.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!quotaBadge.isNullOrBlank()) {
                    Text(
                        text = quotaBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = palette.connected,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) palette.accent.copy(alpha = 0.22f) else palette.cardElevated)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = if (selected) palette.accent else palette.subInk,
                )
            }

            if (onMoreClick != null) {
                IconButton(onClick = onMoreClick, modifier = Modifier.size(24.dp)) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_more_vert),
                        contentDescription = null,
                        tint = palette.subInk,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}
