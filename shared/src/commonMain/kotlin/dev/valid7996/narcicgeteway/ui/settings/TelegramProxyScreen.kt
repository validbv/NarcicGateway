package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.tools.TelegramProxyItem
import dev.valid7996.narcicgeteway.data.tools.TelegramProxyRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.stringResource
import dev.valid7996.narcicgeteway.ui.components.PageHeader
import dev.valid7996.narcicgeteway.ui.engines.tactilePressClick
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.MotionPolicy
import dev.valid7996.narcicgeteway.ui.tgproxy.TgProxyBuilderPanel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TelegramProxySheet(
    onDismiss: () -> Unit,
    initialBuilderTab: Boolean = false,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 4.dp)
                    .size(width = 38.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(if (isDark) Color.White.copy(alpha = 0.3f) else Color(0xFF3C3C43).copy(alpha = 0.3f)),
            )
        },
    ) {
        dev.valid7996.narcicgeteway.ui.components.ProvidePageBack(onBack = onDismiss) {
            TelegramProxyScreen(
                contentPadding = PaddingValues(bottom = 28.dp),
                initialBuilderTab = initialBuilderTab,
            )
        }
    }
}

@Composable
fun TelegramProxyScreen(
    settings: AppSettings? = null,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
    initialBuilderTab: Boolean = false,
) {
    val palette = rememberNaturalPalette()
    val platform = LocalPlatform.current
    val toastProxiesFetched = stringResource(Res.string.tg_proxies_fetched)
    val lblTestPing = stringResource(Res.string.tg_test_ping_btn)
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val scope = rememberCoroutineScope()

    val proxies = remember { mutableStateListOf<TelegramProxyItem>().apply { addAll(TelegramProxyRepository.getInitialProxies()) } }
    var channelInput by remember { mutableStateOf("ProxyMTProto") }
    var isTestingAll by remember { mutableStateOf(false) }
    var isFetchingOnline by remember { mutableStateOf(false) }
    var activeFetchJob by remember { mutableStateOf<Job?>(null) }
    var activeTestJob by remember { mutableStateOf<Job?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            activeFetchJob?.cancel()
            activeTestJob?.cancel()
        }
    }

    fun fetchFromChannel(targetChannel: String = channelInput) {
        if (isFetchingOnline) return
        isFetchingOnline = true
        val channelToFetch = targetChannel.ifBlank { "ProxyMTProto" }
        activeFetchJob = scope.launch {
            val updated = TelegramProxyRepository.fetchOnlineProxies(channel = channelToFetch, limit = 45)
            proxies.clear()
            proxies.addAll(updated)
            isFetchingOnline = false
            val cleanChannelName = channelToFetch.trim().removePrefix("@").removePrefix("https://t.me/")
            platform.toast(toastProxiesFetched.replace("%1\$d", updated.size.toString()).replace("%2\$s", cleanChannelName))
        }
    }

    fun testAll() {
        if (isTestingAll) return
        isTestingAll = true
        activeTestJob = scope.launch {
            val updated = TelegramProxyRepository.pingAll(proxies)
            proxies.clear()
            proxies.addAll(updated)
            isTestingAll = false
        }
    }

    fun testSingle(index: Int) {
        val target = proxies.getOrNull(index) ?: return
        scope.launch {
            proxies[index] = target.copy(isTesting = true)
            val res = TelegramProxyRepository.pingSingle(target)
            proxies[index] = res
        }
    }

    val cardBg = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF)
    val cardBorder = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)
    val accentColor = palette.accent
    val motion = LocalMotionPolicy.current
    var builderTab by remember { mutableStateOf(initialBuilderTab) }

    val quickChannels = listOf(
        "ProxyMTProto",
        "MTProxy",
        "TelMTProto",
        "ProxyMTProto_Tel",
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(if (isDark) Color(0xFF000000) else Color(0xFFF2F2F7))
            .padding(contentPadding),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                PageHeader(
                    title = stringResource(Res.string.tg_proxies_title),
                    subtitle = if (builderTab) "Cloudflare Workers / Pages WEB Proxy" else "MTProto Direct & Fast Channel Fetcher",
                )
            }

            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cardBg,
                    border = BorderStroke(0.5.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val tabs = listOf(
                            false to tr(
                                en = "Ready Proxies (MTProto)",
                                fa = "پروکسی‌های آماده (MTProto)",
                                ar = "بروكسيات جاهزة (MTProto)",
                                es = "Proxies listos (MTProto)",
                                ru = "Готовые прокси (MTProto)",
                                zh = "内置代理（MTProto）",
                            ),
                            true to tr(
                                en = "Build on Cloudflare",
                                fa = "ساخت پروکسی روی کلادفلر",
                                ar = "إنشاء بروكسي على Cloudflare",
                                es = "Crear en Cloudflare",
                                ru = "Создать на Cloudflare",
                                zh = "在 Cloudflare 部署代理",
                            ),
                        )
                        tabs.forEach { (isBuilder, label) ->
                            val selected = builderTab == isBuilder
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) accentColor else Color.Transparent)
                                    .tactilePressClick(
                                        motion = motion,
                                        pressedScale = 0.97f,
                                        hapticOnClick = true,
                                        onClick = { builderTab = isBuilder },
                                    )
                                    .padding(vertical = 9.dp, horizontal = 8.dp),
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) Color.White else (if (isDark) Color(0xFFE5E5EA) else Color(0xFF1C1C1E)),
                                )
                            }
                        }
                    }
                }
            }

            if (builderTab) {
                item(key = "tg-builder-panel") {
                    AnimatedContent(
                        targetState = builderTab,
                        transitionSpec = {
                            if (motion.isOff) fadeIn(snap()).togetherWith(fadeOut(snap()))
                            else fadeIn(tween(180, easing = MotionPolicy.EaseOutExpo))
                                .togetherWith(fadeOut(tween(120, easing = MotionPolicy.EaseOutExpo)))
                        },
                        label = "tgProxyModeSwitch",
                    ) { _ ->
                        TgProxyBuilderPanel()
                    }
                }
            } else {

            // Telegram Channel Source Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(0.5.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(Res.string.tg_channel_source),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = if (isDark) Color(0xFFFFFFFF) else Color(0xFF1C1C1E),
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = accentColor.copy(alpha = 0.15f),
                            ) {
                                Text(
                                    text = stringResource(Res.string.tg_public_channel),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = channelInput,
                                onValueChange = { channelInput = it },
                                label = { Text(stringResource(Res.string.tg_channel_id_label)) },
                                placeholder = { Text(stringResource(Res.string.tg_channel_id_placeholder)) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = accentColor,
                                    unfocusedBorderColor = cardBorder,
                                ),
                                modifier = Modifier.weight(1f),
                            )

                            Button(
                                onClick = { fetchFromChannel(channelInput) },
                                enabled = !isFetchingOnline,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF34C759),
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier.height(54.dp),
                            ) {
                                if (isFetchingOnline) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Text(stringResource(Res.string.tg_fetch_btn), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Quick channel chips
                        Text(
                            text = stringResource(Res.string.tg_suggested_channels),
                            fontSize = 12.sp,
                            color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73),
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            quickChannels.forEach { ch ->
                                val isSelected = channelInput.equals(ch, ignoreCase = true)
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isSelected) accentColor else (if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)),
                                    modifier = Modifier.clickable {
                                        channelInput = ch
                                        fetchFromChannel(ch)
                                    },
                                ) {
                                    Text(
                                        text = "@$ch",
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Color.White else (if (isDark) Color(0xFFE5E5EA) else Color(0xFF1C1C1E)),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Summary Info Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(0.5.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF34C759)),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(Res.string.tg_proxies_ready, proxies.size),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = if (isDark) Color(0xFFE5E5EA) else Color(0xFF1C1C1E),
                                )
                            }

                            val bestPing = proxies.filter { it.pingMs > 0 }.minOfOrNull { it.pingMs }
                            if (bestPing != null) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF34C759).copy(alpha = 0.15f),
                                ) {
                                    Text(
                                        text = stringResource(Res.string.tg_best_ping, bestPing),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF34C759),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(Res.string.tg_info_desc),
                            fontSize = 12.sp,
                            color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73),
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            // Controls Bar
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { testAll() },
                            enabled = !isTestingAll,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = Color.White,
                            ),
                            modifier = Modifier.weight(1.2f).height(46.dp),
                        ) {
                            if (isTestingAll) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(Res.string.tg_testing), fontSize = 12.sp)
                            } else {
                                Text(stringResource(Res.string.tg_test_all_pings), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }

                        Button(
                            onClick = {
                                proxies.sortWith(compareBy<TelegramProxyItem> {
                                    if (it.pingMs > 0) 0 else 1
                                }.thenBy { if (it.pingMs > 0) it.pingMs else Long.MAX_VALUE })
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA),
                                contentColor = if (isDark) Color.White else Color.Black,
                            ),
                            modifier = Modifier.weight(1f).height(46.dp),
                        ) {
                            Text(stringResource(Res.string.tg_sort_ping), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }

                        val toastCopiedAll = stringResource(Res.string.tg_copy_all)
                        Button(
                            onClick = {
                                val allLinks = proxies.joinToString("\n\n") { "${it.title}: ${it.webUri}" }
                                platform.copyToClipboard(allLinks)
                                platform.toast(toastCopiedAll)
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA),
                                contentColor = if (isDark) Color.White else Color.Black,
                            ),
                            modifier = Modifier.weight(0.9f).height(46.dp),
                        ) {
                            Text(stringResource(Res.string.tg_copy_all), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // Proxy Cards List
            items(proxies.indices.toList(), key = { "${proxies[it].id}#$it" }) { index ->
                val proxy = proxies[index]
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cardBg,
                    border = BorderStroke(0.5.dp, cardBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = proxy.country,
                                    fontSize = 20.sp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = proxy.title.ifEmpty { "MTProto Proxy" },
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        color = if (isDark) Color(0xFFFFFFFF) else Color(0xFF000000),
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "${proxy.server}:${proxy.port}",
                                        fontSize = 12.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73),
                                    )
                                }
                            }

                            // Ping badge
                            if (proxy.isTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = accentColor,
                                )
                            } else {
                                val (bg, fg, text) = when {
                                    proxy.pingMs in 1..299 -> Triple(Color(0xFF34C759).copy(alpha = 0.15f), Color(0xFF34C759), "${proxy.pingMs} ms")
                                    proxy.pingMs in 300..799 -> Triple(Color(0xFFFF9500).copy(alpha = 0.15f), Color(0xFFFF9500), "${proxy.pingMs} ms")
                                    proxy.pingMs >= 800 -> Triple(Color(0xFFFF3B30).copy(alpha = 0.15f), Color(0xFFFF3B30), "${proxy.pingMs} ms")
                                    else -> Triple(if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA), if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73), lblTestPing)
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = bg,
                                    modifier = Modifier.clickable { testSingle(index) },
                                ) {
                                    Text(
                                        text = text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = fg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Action Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { platform.openUri(proxy.tgUri) },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accentColor,
                                    contentColor = Color.White,
                                ),
                                modifier = Modifier.weight(1.5f).height(38.dp),
                            ) {
                                Text(stringResource(Res.string.tg_connect_in_tg), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }

                            val toastCopiedLink = stringResource(Res.string.tg_copy_link)
                            Button(
                                onClick = {
                                    platform.copyToClipboard(proxy.webUri)
                                    platform.toast(toastCopiedLink)
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA),
                                    contentColor = if (isDark) Color.White else Color.Black,
                                ),
                                modifier = Modifier.weight(1f).height(38.dp),
                            ) {
                                Text(stringResource(Res.string.tg_copy_link), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
