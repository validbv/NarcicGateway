package dev.valid7996.narcicgeteway.ui.proton

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import dev.valid7996.narcicgeteway.domain.proton.ProtonBuiltInServers
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
import dev.valid7996.narcicgeteway.domain.proton.ProtonTransportMode
import dev.valid7996.narcicgeteway.ui.engines.tactilePressClick
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val PROTON_ACCENT = Color(0xFF6D4AFF)

/**
 * Interactive Proton VPN panel:
 * - Browser WebView login (on Android) or session cookie sync + `.conf` WireGuard import
 * - Stealth TLS (port 443 random SNI) + UDP + IPv6 multi-lane mode selector
 * - Account reset / server sync
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProtonManagementPanel(
    repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val platform = LocalPlatform.current
    val motion = LocalMotionPolicy.current
    val scope = rememberCoroutineScope()

    val settings by ProtonRuntime.settings.collectAsState()
    val syncing by ProtonRuntime.syncing.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val protonServers = remember(profiles) { profiles.filter { it.isProton } }
    val aliveCount = remember(protonServers) { protonServers.count { (it.lastPingMs ?: -1) > 0 } }

    var showManualImport by rememberSaveable { mutableStateOf(false) }
    var confOrCookieInput by rememberSaveable { mutableStateOf("") }
    var uidInput by rememberSaveable { mutableStateOf("") }
    var busyImport by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                            text = "حساب Proton VPN · Stealth TLS",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = if (protonServers.isNotEmpty()) {
                                "${protonServers.size} سرور آماده ($aliveCount پینگ سالم)"
                            } else {
                                "برای دریافت سرورهای رایگان وارد حساب Proton شوید یا فایل .conf وارد کنید"
                            },
                            fontSize = 12.sp,
                            color = palette.textSecondary,
                        )
                    }
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = PROTON_ACCENT,
                        )
                    }
                }

                // Transport mode chips
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "حالت انتقال WireGuard / Stealth:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ProtonTransportMode.entries.forEach { mode ->
                            val selected = settings.transportMode == mode
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) PROTON_ACCENT.copy(alpha = 0.16f) else palette.cardSecondary)
                                    .border(
                                        1.dp,
                                        if (selected) PROTON_ACCENT else palette.hairline,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .tactilePressClick(
                                        motion = motion,
                                        pressedScale = 0.96f,
                                        hapticOnClick = true,
                                        onClick = { ProtonRuntime.updateSettings { it.copy(transportMode = mode) } },
                                    )
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = mode.labelFa,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) PROTON_ACCENT else palette.textPrimary,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!platform.isComputer) {
                        Button(
                            onClick = { ProtonRuntime.openBrowserAuth() },
                            colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.2f),
                        ) {
                            Text("ورود به Proton در برنامه", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = { platform.openUri(ProtonBuiltInServers.SIGN_IN_URL) },
                            colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.2f),
                        ) {
                            Text("دریافت .conf از Proton", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = { showManualImport = !showManualImport },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (showManualImport) "بستن پنل" else "واردکردن .conf / کوکی", fontSize = 11.5.sp)
                    }
                }

                if (protonServers.isNotEmpty() || settings.accountKey != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                ProtonRuntime.signOutAction?.invoke()
                                    ?: repository.clearProtonServers()
                                platform.toast("سرورهای و کلید نشست Proton پاک شدند")
                            },
                        ) {
                            Text("خروج و پاک‌سازی حساب Proton", fontSize = 12.sp, color = Color(0xFFEF4444))
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showManualImport || protonServers.isEmpty(),
            enter = if (motion.isOff) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(tween(220, easing = MotionPolicy.EaseOutExpo)),
            exit = if (motion.isOff) fadeOut(snap()) else fadeOut(tween(140)) + shrinkVertically(tween(180)),
        ) {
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
                        text = "ورود دستی فایل .conf وایرگارد یا کوکی نشست Proton",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    OutlinedTextField(
                        value = confOrCookieInput,
                        onValueChange = { confOrCookieInput = it },
                        placeholder = { Text("[Interface] PrivateKey=... یا رشته Cookie شامل AUTH-...", fontSize = 11.5.sp) },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (confOrCookieInput.contains("AUTH-") && !confOrCookieInput.contains("[Interface]")) {
                        OutlinedTextField(
                            value = uidInput,
                            onValueChange = { uidInput = it },
                            label = { Text("x-pm-uid (اختیاری؛ خودکار از AUTH-* خوانده می‌شود)", fontSize = 11.5.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val clip = platform.readClipboard()?.trim().orEmpty()
                                if (clip.isBlank()) platform.toast("کلیپ‌بورد خالی است") else confOrCookieInput = clip
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("چسباندن از کلیپ‌بورد", fontSize = 12.sp)
                        }
                        Button(
                            enabled = !busyImport && confOrCookieInput.isNotBlank(),
                            onClick = {
                                val raw = confOrCookieInput.trim()
                                busyImport = true
                                scope.launch(Dispatchers.IO) {
                                    try {
                                        if (raw.contains("[Interface]") && raw.contains("[Peer]")) {
                                            val imp = ProtonRuntime.importConfAction
                                            val res = imp?.invoke(raw, null) ?: runCatching {
                                                val p = ProtonBuiltInServers.parseWireGuardConf(raw)
                                                    ?: throw IllegalArgumentException("فایل .conf معتبر نیست")
                                                repository.upsertProtonServers(listOf(p))
                                                p
                                            }
                                            withContext(Dispatchers.Main) {
                                                res.onSuccess {
                                                    confOrCookieInput = ""
                                                    platform.toast("پروفایل ${it.logicalName} اضافه شد")
                                                }.onFailure { err ->
                                                    platform.toast(err.message ?: "خطا در خواندن فایل .conf")
                                                }
                                            }
                                        } else {
                                            val take = ProtonRuntime.takeFromCookiesAction
                                            if (take == null) {
                                                withContext(Dispatchers.Main) {
                                                    platform.toast("ماژول همگام‌سازی Proton آماده نیست")
                                                }
                                            } else {
                                                take(
                                                    uidInput.trim().ifBlank { null },
                                                    raw,
                                                    "5.0.421.0",
                                                    "Mozilla/5.0",
                                                ).onSuccess { out ->
                                                    withContext(Dispatchers.Main) {
                                                        confOrCookieInput = ""
                                                        platform.toast(out.messageFa)
                                                    }
                                                }.onFailure { err ->
                                                    withContext(Dispatchers.Main) {
                                                        platform.toast(err.message ?: "خطا در دریافت سرورهای Proton")
                                                    }
                                                }
                                            }
                                        }
                                    } finally {
                                        busyImport = false
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (busyImport) "در حال پردازش…" else "ثبت و همگام‌سازی", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }
}
