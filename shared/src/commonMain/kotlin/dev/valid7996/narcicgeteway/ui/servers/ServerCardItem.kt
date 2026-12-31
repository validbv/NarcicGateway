@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.valid7996.narcicgeteway.ui.servers

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import dev.valid7996.narcicgeteway.domain.i18n.tr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.platform.currentTimeMillis
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.action_delete
import dev.valid7996.narcicgeteway.shared.resources.action_edit
import dev.valid7996.narcicgeteway.shared.resources.action_share
import dev.valid7996.narcicgeteway.shared.resources.action_share_qr
import dev.valid7996.narcicgeteway.shared.resources.address_copied
import dev.valid7996.narcicgeteway.shared.resources.card_countdown_days_hours_mins
import dev.valid7996.narcicgeteway.shared.resources.card_countdown_days_mins
import dev.valid7996.narcicgeteway.shared.resources.card_countdown_hours_mins_secs
import dev.valid7996.narcicgeteway.shared.resources.card_countdown_mins_secs
import dev.valid7996.narcicgeteway.shared.resources.card_countdown_secs
import dev.valid7996.narcicgeteway.shared.resources.groups_move
import dev.valid7996.narcicgeteway.shared.resources.ic_add_link
import dev.valid7996.narcicgeteway.shared.resources.ic_bolt
import dev.valid7996.narcicgeteway.shared.resources.ic_check
import dev.valid7996.narcicgeteway.shared.resources.ic_delete
import dev.valid7996.narcicgeteway.shared.resources.ic_edit
import dev.valid7996.narcicgeteway.shared.resources.ic_ios_share
import dev.valid7996.narcicgeteway.shared.resources.ic_key
import dev.valid7996.narcicgeteway.shared.resources.ic_lock
import dev.valid7996.narcicgeteway.shared.resources.ic_more_vert
import dev.valid7996.narcicgeteway.shared.resources.ic_qr_code_2
import dev.valid7996.narcicgeteway.shared.resources.lock_expired
import dev.valid7996.narcicgeteway.shared.resources.ping_real
import dev.valid7996.narcicgeteway.shared.resources.server_card_lock_and_share
import dev.valid7996.narcicgeteway.shared.resources.server_locked_sub_label
import dev.valid7996.narcicgeteway.shared.resources.servers_rename
import dev.valid7996.narcicgeteway.ui.components.FlagBadge
import dev.valid7996.narcicgeteway.ui.format.formatBytes
import dev.valid7996.narcicgeteway.ui.format.formatProfileProtocol
import dev.valid7996.narcicgeteway.ui.format.ltrIsolate
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionBudget
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionBudget
import dev.valid7996.narcicgeteway.ui.theme.Personalization
import dev.valid7996.narcicgeteway.ui.theme.LocalLotusTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalNarcicTheme
import dev.valid7996.narcicgeteway.ui.theme.LocalShellTheme
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal fun extractCountryCode(text: String): String? {
    var i = 0
    while (i <= text.length - 4) {
        if (text[i] == '\uD83C' && text[i + 1] in '\uDDE6'..'\uDDFF' &&
            text[i + 2] == '\uD83C' && text[i + 3] in '\uDDE6'..'\uDDFF'
        ) {
            val c1 = ('A'.code + (text[i + 1].code - 0xDDE6)).toChar()
            val c2 = ('A'.code + (text[i + 3].code - 0xDDE6)).toChar()
            return "$c1$c2"
        }
        i++
    }
    return null
}

internal fun cleanProfileName(name: String): String {
    val sb = StringBuilder(name.length)
    var i = 0
    while (i < name.length) {
        if (i <= name.length - 4 &&
            name[i] == '\uD83C' && name[i + 1] in '\uDDE6'..'\uDDFF' &&
            name[i + 2] == '\uD83C' && name[i + 3] in '\uDDE6'..'\uDDFF'
        ) {
            i += 4
        } else {
            sb.append(name[i])
            i++
        }
    }
    return sb.toString().replace(Regex("""\s+"""), " ").trim().ifBlank { name }
}

/**
 * Clean, breathable native server row matching the approved Light & Dark mockups:
 * - Top row: country flag + bold server name + amber lock (when locked/sealed) + active badge + `⋮` menu
 * - Middle row: formatted protocol (`VLESS · Reality`, `Hysteria2`, `TunnelBear · OpenVPN`) & protected label or copyable endpoint
 * - Bottom row: signal bars + live ping ms (+ optional MTU) on right; download & upload traffic on left
 */
@Composable
internal fun ServerCard(
    profile: VpnProfile,
    active: Boolean,
    @Suppress("UNUSED_PARAMETER") subscriptionName: String?,
    onClick: () -> Unit,
    onShare: () -> Unit = {},
    onShareLocked: (() -> Unit)? = null,
    onShareQr: () -> Unit = {},
    shareLink: String? = null,
    onRename: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onMoveGroup: (() -> Unit)? = null,
    selecting: Boolean = false,
    isSelected: Boolean = false,
    @Suppress("UNUSED_PARAMETER") onPingTcp: () -> Unit = {},
    onPingReal: () -> Unit = {},
    onTogglePin: (() -> Unit)? = null,
    onDelete: () -> Unit,
    personalization: Personalization = Personalization.Default,
    columns: Int = 1,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val palette = rememberNaturalPalette(amoled = personalization.amoledBlack)
    val motion = LocalMotionPolicy.current
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val copiedToastText = stringResource(Res.string.address_copied)

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !motion.isOff) 0.985f else 1f,
        animationSpec = motion.easeSpec(motion.pressDurationMs, 95),
        label = "srv-card-press",
    )

    val compact = columns > 1
    val isSelectedCard = selecting && isSelected
    // Card styling dispatch by homeTheme (via MainScaffold's locals + the
    // theme-aware NaturalPalette): Narges gold, Niloufar green, Orb navy,
    // Classic unchanged radius. No hard-coded green/blue active tints, so
    // the Narges (Narcic) card can never show blue.
    val shape = RoundedCornerShape(
        when {
            LocalNarcicTheme.current -> 19.dp
            LocalLotusTheme.current -> 22.dp
            LocalShellTheme.current -> 20.dp
            else -> 16.dp
        },
    )
    val selectBorder = palette.accent

    val cardBg = when {
        isSelectedCard -> palette.accentSoft
        active -> palette.accentSoft
        else -> palette.cardSurface
    }
    val cardBorder = when {
        isSelectedCard -> selectBorder
        active -> palette.accent
        else -> palette.hairline
    }

    val isManagedAuth = !profile.isLocked && (profile.isNarcissus || profile.isUrnetwork || profile.isTunnelBear)
    val isLockedDisplay = profile.isLocked ||
        profile.source is ProfileSource.Sealed ||
        (!isManagedAuth && ConfigRepository.isDefaultSubscription(profile.subscriptionId)) ||
        (!isManagedAuth && profile.subscriptionId.isNotBlank() && shareLink == null)

    val isDefaultConfig = ConfigRepository.isDefaultSubscription(profile.subscriptionId) || profile.isLocked
    val pingMs = profile.lastPingMs ?: -1
    val (signalLevel, pingColor) = when {
        pingMs in 1..140 -> 3 to palette.onAccentSoft
        pingMs in 141..300 -> 2 to palette.warning
        pingMs > 300 -> 1 to palette.danger
        else -> 0 to palette.textTertiary
    }

    val configMtu: Int? = remember(profile) {
        when (val src = profile.source) {
            is ProfileSource.Link -> Regex("""[?&#]mtu=(\d+)""", RegexOption.IGNORE_CASE)
                .find(src.link)?.groupValues?.get(1)?.toIntOrNull()
            is ProfileSource.RawJson -> Regex(""""mtu"\s*:\s*(\d+)""")
                .find(src.json)?.groupValues?.get(1)?.toIntOrNull()
            else -> null
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .border(if (active || isSelectedCard) 1.5.dp else 1.dp, cardBorder, shape)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        shape = shape,
        color = cardBg,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 11.dp else 14.dp, vertical = 11.dp),
        ) {
            // Top Row: (Checkbox) + Flag + Bold Name + Amber Lock on right; Active Check / Expiry + 3-dot menu on left
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (selecting) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) selectBorder else Color.Transparent)
                                .border(1.5.dp, if (isSelected) selectBorder else palette.textTertiary, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    painter = painterResource(Res.drawable.ic_check),
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                    }

                    val flagCountry = extractCountryCode(profile.name) ?: profile.countryCode
                    if (!flagCountry.isNullOrBlank()) {
                        FlagBadge(
                            countryCode = flagCountry,
                            size = 18.dp,
                            modifier = Modifier.border(0.5.dp, palette.hairline, RoundedCornerShape(4.dp)),
                        )
                    }

                    Text(
                        text = cleanProfileName(dev.valid7996.narcicgeteway.ui.format.localizedProfileName(profile)),
                        fontSize = if (compact) 13.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )

                    if (isLockedDisplay) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_lock),
                            contentDescription = null,
                            tint = palette.warning,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                    if (profile.pinned) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_bolt),
                            contentDescription = tr(
                                en = "Pinned",
                                fa = "سنجاق‌شده",
                                ar = "مثبت",
                                es = "Fijado",
                                ru = "Закреплён",
                                zh = "已置顶",
                            ),
                            tint = palette.accent,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }

                Spacer(Modifier.width(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (active) {
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_check),
                                contentDescription = "Active",
                                tint = Color.White,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(26.dp),
                        ) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_more_vert),
                                contentDescription = "More",
                                tint = palette.textTertiary,
                                modifier = Modifier.size(18.dp),
                            )
                        }

                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            if (isManagedAuth) {
                                onEdit?.let {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                tr(
                                                    en = "Account profile & authentication",
                                                    fa = "پروفایل حساب و احراز هویت",
                                                    ar = "ملف الحساب والمصادقة",
                                                    es = "Perfil de cuenta y autenticación",
                                                    ru = "Профиль аккаунта и авторизация",
                                                    zh = "账号配置与认证",
                                                ),
                                            )
                                        },
                                        leadingIcon = { Icon(painterResource(Res.drawable.ic_key), null, Modifier.size(18.dp)) },
                                        onClick = { menuOpen = false; it() },
                                    )
                                }
                            }
                            if (!isDefaultConfig && !isLockedDisplay) {
                                if (!isManagedAuth) {
                                    onEdit?.let {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(Res.string.action_edit)) },
                                            leadingIcon = { Icon(painterResource(Res.drawable.ic_edit), null, Modifier.size(18.dp)) },
                                            onClick = { menuOpen = false; it() },
                                        )
                                    }
                                }
                                onRename?.let {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.servers_rename)) },
                                        leadingIcon = { Icon(painterResource(Res.drawable.ic_edit), null, Modifier.size(18.dp)) },
                                        onClick = { menuOpen = false; it() },
                                    )
                                }
                                onMoveGroup?.let {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.groups_move)) },
                                        leadingIcon = { Icon(painterResource(Res.drawable.ic_add_link), null, Modifier.size(18.dp)) },
                                        onClick = { menuOpen = false; it() },
                                    )
                                }
                                if (shareLink != null) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.action_share)) },
                                        leadingIcon = { Icon(painterResource(Res.drawable.ic_ios_share), null, Modifier.size(18.dp)) },
                                        onClick = { menuOpen = false; onShare() },
                                    )
                                    onShareLocked?.let { shareLocked ->
                                        DropdownMenuItem(
                                            text = { Text(stringResource(Res.string.server_card_lock_and_share)) },
                                            leadingIcon = { Icon(painterResource(Res.drawable.ic_lock), null, tint = palette.warning, modifier = Modifier.size(18.dp)) },
                                            onClick = { menuOpen = false; shareLocked() },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(stringResource(Res.string.action_share_qr)) },
                                        leadingIcon = { Icon(painterResource(Res.drawable.ic_qr_code_2), null, Modifier.size(18.dp)) },
                                        onClick = { menuOpen = false; onShareQr() },
                                    )
                                    HorizontalDivider()
                                }
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.ping_real)) },
                                leadingIcon = { Icon(painterResource(Res.drawable.ic_bolt), null, Modifier.size(18.dp)) },
                                onClick = { menuOpen = false; onPingReal() },
                            )
                            onTogglePin?.let { toggle ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            tr(
                                                en = if (profile.pinned) "Unpin from top" else "Pin to top",
                                                fa = if (profile.pinned) "برداشتن سنجاق" else "سنجاق به بالا",
                                                ar = if (profile.pinned) "إلغاء التثبيت" else "تثبيت في الأعلى",
                                                es = if (profile.pinned) "Quitar de fijados" else "Fijar arriba",
                                                ru = if (profile.pinned) "Открепить" else "Закрепить сверху",
                                                zh = if (profile.pinned) "取消置顶" else "置顶",
                                            ),
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            painter = painterResource(Res.drawable.ic_key),
                                            contentDescription = null,
                                            tint = if (profile.pinned) palette.accent else LocalContentColor.current,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    onClick = { menuOpen = false; toggle() },
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(Res.string.action_delete), color = MaterialTheme.colorScheme.error) },
                                leadingIcon = { Icon(painterResource(Res.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp)) },
                                onClick = { menuOpen = false; onDelete() },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(5.dp))

            // Middle Row: Clean protocol on right; protected label (locked) or clean monospace host:port (unlocked) on left
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatProfileProtocol(profile),
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )

                if (!compact) {
                    Spacer(Modifier.width(10.dp))
                    if (isLockedDisplay) {
                        Text(
                            text = stringResource(Res.string.server_locked_sub_label),
                            fontSize = 11.5.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (profile.address.isNotBlank() && profile.address != "-") {
                        val endpoint = if (profile.port > 0) "${profile.address}:${profile.port}" else profile.address
                        Text(
                            text = ltrIsolate(endpoint),
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    platform.copyToClipboard(endpoint)
                                    scope.launch { platform.toast(copiedToastText) }
                                }
                                .padding(horizontal = 2.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(thickness = 0.5.dp, color = palette.hairline)
            Spacer(Modifier.height(7.dp))

            // Bottom Row: Signal & Ping + MTU on right; Download/Upload or Expiry on left
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(palette.cardSecondary)
                        .clickable(onClick = onPingReal)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    ServerSignalBars(level = signalLevel, color = pingColor)
                    Text(
                        text = if (pingMs > 0) ltrIsolate("$pingMs ms") else "---",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = pingColor,
                        maxLines = 1,
                    )
                    if (!compact && configMtu != null) {
                        Text(
                            text = ltrIsolate("· MTU $configMtu"),
                            fontSize = 11.sp,
                            color = palette.textSecondary,
                            maxLines = 1,
                        )
                    }
                }

                if (!compact) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "↓ ${ltrIsolate(formatBytes(profile.bytesDown))}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1,
                        )
                        Text(
                            text = "↑ ${ltrIsolate(formatBytes(profile.bytesUp))}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary,
                            maxLines = 1,
                        )
                    }
                } else {
                    profile.expiresAt?.let { exp ->
                        ExpiryCountdownBadge(
                            expiresAt = exp,
                            isDark = palette.isDark,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerSignalBars(
    level: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.height(12.dp),
        horizontalArrangement = Arrangement.spacedBy(1.8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(4.dp, 7.5.dp, 11.dp).forEachIndexed { index, h ->
            val barColor = if (index < level) color else color.copy(alpha = 0.25f)
            Box(
                modifier = Modifier
                    .width(2.8.dp)
                    .height(h)
                    .clip(RoundedCornerShape(1.dp))
                    .background(barColor),
            )
        }
    }
}

@Composable
fun ExpiryCountdownBadge(
    expiresAt: Long,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 9.sp,
    fontWeight: FontWeight = FontWeight.Bold,
) {
    var now by remember(expiresAt) { mutableLongStateOf(currentTimeMillis()) }
    val motionPaused = LocalMotionBudget.current == MotionBudget.Paused

    dev.valid7996.narcicgeteway.ui.components.WhileStarted(expiresAt, motionPaused) {
        if (motionPaused) return@WhileStarted
        while (true) {
            now = currentTimeMillis()
            val remainingMs = expiresAt - now
            if (remainingMs <= 0) break
            val waitMs = if (remainingMs >= 24L * 3_600_000L) {
                (remainingMs % 60_000L).let { if (it == 0L) 60_000L else it }.coerceAtLeast(1_000L)
            } else {
                1_000L
            }
            delay(waitMs)
        }
    }

    val remainingMs = expiresAt - now
    val (expText, expColor) = if (remainingMs <= 0) {
        stringResource(Res.string.lock_expired) to Color(0xFFFF3B30)
    } else {
        val totalSeconds = (remainingMs / 1000L).coerceAtLeast(0)
        val days = totalSeconds / (24 * 3600L)
        val hours = (totalSeconds % (24 * 3600L)) / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L

        val formatted = when {
            days > 0 -> {
                if (hours > 0) stringResource(Res.string.card_countdown_days_hours_mins, days, hours, minutes)
                else stringResource(Res.string.card_countdown_days_mins, days, minutes)
            }
            hours > 0 -> stringResource(Res.string.card_countdown_hours_mins_secs, hours, minutes, seconds)
            minutes > 0 -> stringResource(Res.string.card_countdown_mins_secs, minutes, seconds)
            else -> stringResource(Res.string.card_countdown_secs, seconds)
        }
        val color = when {
            remainingMs < 10 * 60_000L -> Color(0xFFFF3B30)
            remainingMs < 60 * 60_000L -> Color(0xFFFF9500)
            else -> if (isDark) Color(0xFFAAAAAA) else Color(0xFF666666)
        }
        formatted to color
    }

    Text(
        text = expText,
        fontSize = fontSize,
        fontWeight = fontWeight,
        color = expColor,
        maxLines = 1,
        modifier = modifier,
    )
}
