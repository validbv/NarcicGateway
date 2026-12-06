package dev.valid7996.narcicgeteway.ui.outline

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.outline.OutlineCarrierMode
import dev.valid7996.narcicgeteway.domain.outline.OutlineParser
import dev.valid7996.narcicgeteway.domain.outline.OutlineRuntime
import dev.valid7996.narcicgeteway.domain.outline.OutlineSources
import dev.valid7996.narcicgeteway.ui.engines.tactilePressClick
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val OUTLINE_ACCENT = Color(0xFF10B981)
private val OUTLINE_WARN = Color(0xFFF59E0B)

/**
 * Interactive management panel for Outline (Shadowmere + public Shadowsocks lists + personal
 * `ss://` / `ssconf://` keys + Cloudflare WARP carrier bypass).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OutlineManagementPanel(
    repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
    onActivateProfile: ((VpnProfile) -> Unit)? = null,
) {
    val platform = LocalPlatform.current
    val motion = LocalMotionPolicy.current
    val scope = rememberCoroutineScope()

    val settings by OutlineRuntime.settings.collectAsState()
    val syncing by OutlineRuntime.syncing.collectAsState()
    val profiles by repository.profiles.collectAsState()

    val outlineServers = remember(profiles) { profiles.filter { it.isOutline } }
    val aliveCount = remember(outlineServers) { outlineServers.count { (it.lastPingMs ?: -1) > 0 } }
    val deadCount = remember(outlineServers, settings.favorites) {
        outlineServers.count {
            it.lastPingMs != null &&
                it.lastPingMs <= 0 &&
                it.id !in settings.favorites &&
                it.outlineSettings()?.userAdded != true
        }
    }
    val viaWarpCount = remember(outlineServers) { outlineServers.count { it.outlineSettings()?.viaCf == true } }
    val shadowmereCount = remember(outlineServers) { outlineServers.count { it.outlineSettings()?.isShadowmere == true } }

    var keyInput by rememberSaveable { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var sourcesExpanded by rememberSaveable { mutableStateOf(false) }
    var undoDeleted by remember { mutableStateOf<List<VpnProfile>>(emptyList()) }

    LaunchedEffect(undoDeleted) {
        if (undoDeleted.isNotEmpty()) {
            delay(6_000L)
            undoDeleted = emptyList()
        }
    }

    val enterAnim = remember(motion) {
        if (motion.isOff) fadeIn(snap())
        else scaleIn(
            initialScale = 0.95f,
            animationSpec = tween(durationMillis = motion.fastDurationMs, easing = MotionPolicy.EaseOutExpo),
        ) + fadeIn(tween(durationMillis = motion.fastDurationMs, easing = MotionPolicy.EaseOutExpo))
    }
    val exitAnim = remember(motion) {
        if (motion.isOff) fadeOut(snap())
        else scaleOut(
            targetScale = 0.95f,
            animationSpec = tween(durationMillis = 150, easing = MotionPolicy.EaseOutExpo),
        ) + fadeOut(tween(durationMillis = 150, easing = MotionPolicy.EaseOutExpo))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // One-time public-server privacy notice
        AnimatedVisibility(
            visible = !settings.warnedPublicNotice,
            enter = enterAnim,
            exit = exitAnim,
        ) {
            Surface(
                color = OUTLINE_WARN.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, OUTLINE_WARN.copy(alpha = 0.30f), RoundedCornerShape(14.dp)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "سرورهای عمومی Outline توسط افراد ناشناس اداره می‌شوند؛ برای بانک یا حساب‌های حساس از کلید شخصی خودتان استفاده کنید.",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { OutlineRuntime.updateSettings { it.copy(warnedPublicNotice = true) } },
                    ) {
                        Text("متوجه شدم", color = OUTLINE_WARN, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Summary & status card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "موتور Outline + Shadowmere",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = "${outlineServers.size} سرور ($shadowmereCount Shadowmere · $aliveCount سالم · $viaWarpCount از داخل WARP)",
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = OUTLINE_ACCENT,
                        )
                    }
                }

                // Carrier mode selector (Auto / Direct only / WARP tunnel)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "مسیر عبور در شبکه فیلتر:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlineCarrierMode.entries.forEach { mode ->
                            val selected = settings.carrierMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) OUTLINE_ACCENT.copy(alpha = 0.16f) else palette.cardSecondary)
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) OUTLINE_ACCENT else palette.hairline,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .tactilePressClick(
                                        motion = motion,
                                        pressedScale = 0.96f,
                                        hapticOnClick = true,
                                        onClick = { OutlineRuntime.updateSettings { it.copy(carrierMode = mode) } },
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = mode.labelFa,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) OUTLINE_ACCENT else palette.textPrimary,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = !syncing,
                        onClick = {
                            scope.launch(Dispatchers.IO) {
                                val action = OutlineRuntime.syncAction
                                if (action == null) {
                                    withContext(Dispatchers.Main) { platform.toast("همگام‌ساز Outline آماده نیست") }
                                    return@launch
                                }
                                action(true)
                                    .onSuccess { res ->
                                        val msg = buildString {
                                            append("${res.addedCount} سرور جدید · مجموع ${res.totalCount}")
                                            if (!res.shadowmereAnswered) append(" (Shadowmere نیاز به تونل فعال دارد)")
                                        }
                                        withContext(Dispatchers.Main) { platform.toast(msg) }
                                    }
                                    .onFailure { err ->
                                        withContext(Dispatchers.Main) {
                                            platform.toast(err.message ?: "خطا در دریافت فهرست Outline")
                                        }
                                    }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OUTLINE_ACCENT, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (syncing) "در حال دریافت…" else "به‌روزرسانی منابع", fontSize = 12.5.sp)
                    }

                    OutlinedButton(
                        enabled = deadCount > 0,
                        onClick = {
                            val removed = repository.removeDeadOutlineServers()
                            if (removed.isNotEmpty()) {
                                undoDeleted = removed
                            } else {
                                platform.toast("سرور قطعی برای حذف نیست")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("حذف قطع‌شده ($deadCount)", fontSize = 12.sp)
                    }
                }
            }
        }

        // Undo deletion banner
        AnimatedVisibility(
            visible = undoDeleted.isNotEmpty(),
            enter = if (motion.isOff) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(),
            exit = if (motion.isOff) fadeOut(snap()) else fadeOut(tween(150)) + shrinkVertically(),
        ) {
            Surface(
                color = palette.cardSecondary,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, OUTLINE_ACCENT.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${undoDeleted.size} سرور قطع حذف شد",
                        fontSize = 12.5.sp,
                        color = palette.textPrimary,
                    )
                    TextButton(
                        onClick = {
                            val batch = undoDeleted
                            undoDeleted = emptyList()
                            repository.restoreOutlineServers(batch)
                        },
                    ) {
                        Text("بازگردانی", color = OUTLINE_ACCENT, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }

        // Import personal ss:// or ssconf:// key
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "افزودن کلید شخصی (ss:// یا ssconf://)",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                )
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    placeholder = { Text("ss://... یا ssconf://...", fontSize = 12.sp) },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val clip = platform.readClipboard()?.trim().orEmpty()
                            if (clip.isBlank()) {
                                platform.toast("کلیپ‌بورد خالی است")
                            } else {
                                keyInput = clip
                                val found = OutlineParser.keysIn(clip).size
                                if (found == 0) platform.toast("کلید Outline در کلیپ‌بورد دیده نشد")
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("از کلیپ‌بورد", fontSize = 12.sp)
                    }
                    Button(
                        enabled = !importing && keyInput.isNotBlank(),
                        onClick = {
                            val raw = keyInput.trim()
                            importing = true
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val impAction = OutlineRuntime.importKeysAction
                                    if (impAction != null) {
                                        impAction(raw)
                                            .onSuccess { res ->
                                                val firstId = res.addedProfileIds.firstOrNull()
                                                withContext(Dispatchers.Main) {
                                                    keyInput = ""
                                                    platform.toast("${res.addedCount} کلید Outline اضافه شد")
                                                    firstId?.let { id ->
                                                        repository.profile(id)?.let { prof ->
                                                            repository.setActive(prof.id)
                                                            onActivateProfile?.invoke(prof)
                                                        }
                                                    }
                                                }
                                            }
                                            .onFailure { err ->
                                                withContext(Dispatchers.Main) {
                                                    platform.toast(err.message ?: "کلید معتبر یافت نشد")
                                                }
                                            }
                                    } else {
                                        val now = System.currentTimeMillis()
                                        val keys = OutlineParser.keysIn(raw)
                                        val items = keys.mapNotNull { k ->
                                            OutlineParser.parse(k, OutlineSources.USER_SOURCE, now)?.let {
                                                it.copy(profile = it.profile.copy(userAdded = true))
                                            }
                                        }
                                        withContext(Dispatchers.Main) {
                                            if (items.isEmpty()) {
                                                platform.toast("کلید معتبر ss:// پیدا نشد")
                                            } else {
                                                val ids = repository.upsertUserOutlineServers(items, now)
                                                keyInput = ""
                                                platform.toast("${ids.size} کلید اضافه شد")
                                            }
                                        }
                                    }
                                } finally {
                                    importing = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OUTLINE_ACCENT, contentColor = Color.White),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (importing) "در حال افزودن…" else "افزودن کلید", fontSize = 12.5.sp)
                    }
                }
            }
        }

        // Collapsible built-in sources selector
        Surface(
            color = cardColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.hairline, RoundedCornerShape(14.dp)),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .tactilePressClick(
                            motion = motion,
                            pressedScale = 0.98f,
                            hapticOnClick = true,
                            onClick = { sourcesExpanded = !sourcesExpanded },
                        )
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "منابع فهرست Outline (${OutlineSources.BUILT_IN.size} منبع)",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Text(
                        text = if (sourcesExpanded) "بستن" else "مدیریت",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = OUTLINE_ACCENT,
                    )
                }

                AnimatedVisibility(
                    visible = sourcesExpanded,
                    enter = if (motion.isOff) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(tween(220, easing = MotionPolicy.EaseOutExpo)),
                    exit = if (motion.isOff) fadeOut(snap()) else fadeOut(tween(140)) + shrinkVertically(tween(180)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlineSources.BUILT_IN.forEach { src ->
                            val enabled = src.id !in settings.disabledSources
                            val stat = settings.sourceStats[src.id]
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(
                                    checked = enabled,
                                    onCheckedChange = { on ->
                                        OutlineRuntime.updateSettings { s ->
                                            val next = if (on) s.disabledSources - src.id else s.disabledSources + src.id
                                            s.copy(disabledSources = next)
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = OUTLINE_ACCENT),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = src.label,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.textPrimary,
                                    )
                                    Text(
                                        text = buildString {
                                            append(src.where)
                                            val count = stat?.serverCount ?: 0
                                            if (count > 0) append(" · $count سرور")
                                            if (src.site != null) append(" · نیاز به تونل برای آپدیت زنده")
                                        },
                                        fontSize = 11.sp,
                                        color = palette.textSecondary,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
    }
}
