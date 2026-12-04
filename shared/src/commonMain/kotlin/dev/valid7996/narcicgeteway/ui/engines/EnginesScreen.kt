package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.data.net.PingService
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.geph.GephRuntime
import dev.valid7996.narcicgeteway.domain.geph.LocalGephActions
import dev.valid7996.narcicgeteway.domain.narcissus.NarcissusRuntime
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.domain.windscribe.LocalWindscribeActions
import dev.valid7996.narcicgeteway.domain.windscribe.WindscribeRuntime
import dev.valid7996.narcicgeteway.domain.warp.LocalWarpActions
import dev.valid7996.narcicgeteway.domain.warp.WarpRuntime
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.nav_engines
import dev.valid7996.narcicgeteway.ui.narcissus.NARCISSUS_ACCENT
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusAccountsAndSignInSection
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusBannerBox
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusCoreSettingsSection
import dev.valid7996.narcicgeteway.ui.narcissus.NarcissusStatusBanners
import dev.valid7996.narcicgeteway.ui.narcissus.rememberNarcissusManagementState
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalNarcissusActions
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkLocationUi
import dev.valid7996.narcicgeteway.ui.theme.Personalization
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import dev.valid7996.narcicgeteway.ui.tunnelbear.TUNNELBEAR_ACCENT
import dev.valid7996.narcicgeteway.ui.tunnelbear.TunnelBearManagementContent
import dev.valid7996.narcicgeteway.ui.urnetwork.URNETWORK_ACCENT
import dev.valid7996.narcicgeteway.ui.urnetwork.UrnetworkManagementPanel
import dev.valid7996.narcicgeteway.ui.windscribe.WINDSCRIBE_ACCENT
import dev.valid7996.narcicgeteway.ui.windscribe.WindscribeManagementPanel
import dev.valid7996.narcicgeteway.ui.geph.GEPH_ACCENT
import dev.valid7996.narcicgeteway.ui.geph.GephManagementPanel
import dev.valid7996.narcicgeteway.ui.warp.WARP_ACCENT
import dev.valid7996.narcicgeteway.ui.warp.WarpManagementPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

enum class BuiltInEngineKind(
    val title: String,
    val subtitle: String,
    val accent: Color,
) {
    Windscribe("Windscribe", "WireGuard · Iran Junk · .conf", WINDSCRIBE_ACCENT),
    Geph("Geph", "رایگان · بدون ایمیل · ضد فیلتر", GEPH_ACCENT),
    Warp("Cloudflare WARP", "MASQUE · HTTP/2 · H3 · WoW", WARP_ACCENT),
    Firefox("Firefox VPN", "HTTP/3 · Fastly MASQUE", NARCISSUS_ACCENT),
    Urnetwork("URnetwork", "۳۰ گیگ روزانه رایگان", URNETWORK_ACCENT),
    TunnelBear("TunnelBear", "OpenVPN TCP 7011 Split", TUNNELBEAR_ACCENT),
}

fun engineKindForProfile(profile: VpnProfile?): BuiltInEngineKind? = when {
    profile == null -> null
    profile.isWindscribe || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE -> BuiltInEngineKind.Windscribe
    profile.isGeph || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH -> BuiltInEngineKind.Geph
    profile.isWarp || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP -> BuiltInEngineKind.Warp
    profile.isNarcissus || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN -> BuiltInEngineKind.Firefox
    profile.isUrnetwork || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW -> BuiltInEngineKind.Urnetwork
    profile.isTunnelBear || profile.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR -> BuiltInEngineKind.TunnelBear
    else -> null
}

/**
 * Unified Engines hub hosting Windscribe, Firefox VPN (Narcissus), URnetwork, and TunnelBear
 * between Servers and Settings — each with its own account auth, engine configs, and selectable server list.
 */
@Composable
fun EnginesScreen(
    repository: ConfigRepository,
    contentPadding: PaddingValues,
    personalization: Personalization,
    onServerActivated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberNaturalPalette(amoled = personalization.amoledBlack)
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()

    val profiles by repository.profiles.collectAsStateWithLifecycle()
    val activeId by repository.activeId.collectAsStateWithLifecycle()
    val activeProfile = remember(profiles, activeId) { profiles.firstOrNull { it.id == activeId } }

    var selectedEngineName by rememberSaveable {
        mutableStateOf((engineKindForProfile(activeProfile) ?: BuiltInEngineKind.Windscribe).name)
    }
    LaunchedEffect(activeId) {
        engineKindForProfile(activeProfile)?.let { kind ->
            selectedEngineName = kind.name
        }
    }
    val selectedEngine = runCatching { BuiltInEngineKind.valueOf(selectedEngineName) }
        .getOrDefault(BuiltInEngineKind.Windscribe)

    val wsAccounts by WindscribeRuntime.accounts.collectAsStateWithLifecycle()
    val wsHasUsable = wsAccounts.any { it.sessionValid && it.sessionAuthHash.isNotBlank() }
    val gephHasAccount by GephRuntime.hasAccount.collectAsStateWithLifecycle()
    val warpIdentity by WarpRuntime.identity.collectAsStateWithLifecycle()
    val warpCoreReady by WarpRuntime.coreAvailable.collectAsStateWithLifecycle()
    val warpReady = warpCoreReady || warpIdentity.enrolled
    val fxAccounts by NarcissusRuntime.accounts.collectAsStateWithLifecycle()
    val fxHasUsable = fxAccounts.isNotEmpty()
    val urnHasAccount by UrnetworkRuntime.hasAccount.collectAsStateWithLifecycle()
    val tbAccounts by TunnelBearRuntime.accounts.collectAsStateWithLifecycle()
    val tbHasAccount = tbAccounts.isNotEmpty()

    val wsServers = remember(profiles) {
        profiles.filter { it.isWindscribe || it.subscriptionId == ConfigRepository.DEFAULT_SUB_WINDSCRIBE }
    }
    val gephServers = remember(profiles) {
        profiles.filter { it.isGeph || it.subscriptionId == ConfigRepository.DEFAULT_SUB_GEPH }
    }
    val warpServers = remember(profiles) {
        profiles.filter { it.isWarp || it.subscriptionId == ConfigRepository.DEFAULT_SUB_WARP }
    }
    val fxServers = remember(profiles) {
        profiles.filter { it.isNarcissus || it.subscriptionId == ConfigRepository.DEFAULT_SUB_FIREFOX_VPN }
    }
    val urnServers = remember(profiles) {
        profiles.filter { it.isUrnetwork || it.subscriptionId == ConfigRepository.DEFAULT_SUB_URNW }
    }
    val tbServers = remember(profiles) {
        profiles.filter { it.isTunnelBear || it.subscriptionId == ConfigRepository.DEFAULT_SUB_TUNNELBEAR }
    }

    val currentServers = when (selectedEngine) {
        BuiltInEngineKind.Windscribe -> wsServers
        BuiltInEngineKind.Geph -> gephServers
        BuiltInEngineKind.Warp -> warpServers
        BuiltInEngineKind.Firefox -> fxServers
        BuiltInEngineKind.Urnetwork -> urnServers
        BuiltInEngineKind.TunnelBear -> tbServers
    }

    var searchQuery by rememberSaveable(selectedEngineName) { mutableStateOf("") }
    val filteredServers = remember(currentServers, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) currentServers
        else currentServers.filter { p ->
            p.name.lowercase().contains(q) ||
                p.address.lowercase().contains(q) ||
                p.protocol.lowercase().contains(q) ||
                (p.countryCode?.lowercase()?.contains(q) == true)
        }
    }

    var pingingAll by remember { mutableStateOf(false) }
    var pingProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var pingingSingleId by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var fxConfigExpanded by rememberSaveable { mutableStateOf(false) }

    val wsActions = LocalWindscribeActions.current
    val gephActions = LocalGephActions.current
    val warpActions = LocalWarpActions.current
    val fxActions = LocalNarcissusActions.current
    val urnActions = LocalUrnetworkActions.current

    val headerSurface = if (palette.isDark) Color(0xFF121317) else Color(0xFFF9F9FB)
    val cardColor = if (palette.isDark) Color(0xFF1C202E) else Color(0xFFF3F5FA)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bgCanvas),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(headerSurface)
                .padding(top = contentPadding.calculateTopPadding()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.nav_engines),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    Surface(shape = CircleShape, color = palette.accentSoft) {
                        Text(
                            text = "۶ موتور · ${selectedEngine.title}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onAccentSoft,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            ) {
                val wideRow = maxWidth >= 560.dp
                val chunked = BuiltInEngineKind.entries.chunked(if (wideRow) 3 else 2)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chunked.forEach { rowKinds ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowKinds.forEach { kind ->
                                val count = when (kind) {
                                    BuiltInEngineKind.Windscribe -> wsServers.size
                                    BuiltInEngineKind.Geph -> gephServers.size
                                    BuiltInEngineKind.Warp -> warpServers.size
                                    BuiltInEngineKind.Firefox -> fxServers.size
                                    BuiltInEngineKind.Urnetwork -> urnServers.size
                                    BuiltInEngineKind.TunnelBear -> tbServers.size
                                }
                                val ready = when (kind) {
                                    BuiltInEngineKind.Windscribe -> wsHasUsable
                                    BuiltInEngineKind.Geph -> gephHasAccount
                                    BuiltInEngineKind.Warp -> warpReady
                                    BuiltInEngineKind.Firefox -> fxHasUsable
                                    BuiltInEngineKind.Urnetwork -> urnHasAccount
                                    BuiltInEngineKind.TunnelBear -> tbHasAccount
                                }
                                val isSelected = kind == selectedEngine
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isSelected) kind.accent.copy(alpha = if (palette.isDark) 0.22f else 0.14f) else palette.cardSurface,
                                    border = BorderStroke(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) kind.accent else palette.hairline,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { selectedEngineName = kind.name },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(if (ready) Color(0xFF10B981) else kind.accent.copy(alpha = 0.65f)),
                                            )
                                            Text(
                                                text = kind.title,
                                                fontSize = 12.5.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) kind.accent else palette.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = count.toString(),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = palette.textSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = palette.hairline)
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .weight(1f),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "engine-controls-${selectedEngine.name}") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (selectedEngine) {
                        BuiltInEngineKind.Windscribe -> {
                            WindscribeManagementPanel(
                                cardColor = cardColor,
                                repository = repository,
                                showConnectionOptionsExpanded = false,
                            )
                        }

                        BuiltInEngineKind.Geph -> {
                            GephManagementPanel(
                                cardColor = cardColor,
                                repository = repository,
                                showAdvancedExpanded = false,
                            )
                        }

                        BuiltInEngineKind.Warp -> {
                            WarpManagementPanel(
                                cardColor = cardColor,
                                showAdvancedExpanded = false,
                            )
                        }

                        BuiltInEngineKind.Firefox -> {
                            if (fxActions == null) {
                                NarcissusBannerBox(
                                    text = "بخش مدیریت Firefox VPN (Narcissus) در این حالت در دسترس نیست.",
                                    color = NARCISSUS_ACCENT,
                                )
                            } else {
                                val fxState = rememberNarcissusManagementState(actions = fxActions)
                                NarcissusStatusBanners(state = fxState, showIntroBanner = false)
                                NarcissusAccountsAndSignInSection(
                                    state = fxState,
                                    accounts = fxAccounts,
                                    cardColor = cardColor,
                                    showRefreshHeader = true,
                                )
                                Surface(
                                    color = cardColor,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { fxConfigExpanded = !fxConfigExpanded },
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "تنظیمات هسته و رله Firefox VPN",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            Text(
                                                text = if (fxConfigExpanded) "بستن" else "تنظیم",
                                                color = NARCISSUS_ACCENT,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                        if (fxConfigExpanded) {
                                            HorizontalDivider()
                                            NarcissusCoreSettingsSection(
                                                state = fxState,
                                                cardColor = cardColor,
                                                includeAdvanced = true,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        BuiltInEngineKind.Urnetwork -> {
                            UrnetworkManagementPanel(
                                cardColor = cardColor,
                                showExpandedConfig = false,
                            )
                        }

                        BuiltInEngineKind.TunnelBear -> {
                            TunnelBearManagementContent(
                                cardColor = cardColor,
                                repository = repository,
                                showConnectionOptionsExpanded = false,
                            )
                        }
                    }
                }
            }

            val onSync: () -> Unit = {
                if (!syncing) {
                    syncing = true
                    scope.launch(Dispatchers.IO) {
                        try {
                            when (selectedEngine) {
                                BuiltInEngineKind.Windscribe -> {
                                    if (wsActions != null && WindscribeRuntime.hasUsableAccount()) {
                                        wsActions.refreshActiveAccountAndServers()
                                            .onSuccess { c -> platform.toast("$c سرور Windscribe به‌روزرسانی شد") }
                                            .onFailure { err -> platform.toast(err.message ?: "خطا در دریافت سرورها") }
                                    } else if (wsActions != null) {
                                        wsActions.syncPublicFreeServers()
                                            .onSuccess { c -> platform.toast("$c سرور رایگان Windscribe همگام‌سازی شد؛ برای اتصال و پینگ واقعی وارد شوید") }
                                            .onFailure {
                                                repository.ensureBuiltInWindscribeServers()
                                                platform.toast("فهرست پایه Windscribe همگام شد؛ برای پینگ واقعی وارد شوید")
                                            }
                                    } else {
                                        repository.ensureBuiltInWindscribeServers()
                                        platform.toast("فهرست پایه Windscribe همگام شد")
                                    }
                                }
                                BuiltInEngineKind.Geph -> {
                                    if (gephActions != null && gephActions.isBinaryAvailable()) {
                                        gephActions.syncExits()
                                            .onSuccess { c -> platform.toast("$c کشور خروجی Geph به‌روزرسانی شد") }
                                            .onFailure { err ->
                                                repository.ensureBuiltInGephServers()
                                                platform.toast(err.message ?: "خطا در دریافت لیست کشورهای Geph")
                                            }
                                    } else {
                                        repository.ensureBuiltInGephServers()
                                        platform.toast("پروفایل خودکار Geph همگام شد")
                                    }
                                }
                                BuiltInEngineKind.Warp -> {
                                    val c = repository.syncWarpServers(WarpRuntime.settings.value)
                                    warpActions?.refreshState()
                                    platform.toast("$c مسیر Cloudflare WARP همگام‌سازی شد")
                                }
                                BuiltInEngineKind.Firefox -> {
                                    repository.updateSubscription(ConfigRepository.DEFAULT_SUB_FIREFOX_VPN)
                                        .onSuccess { c -> platform.toast("$c سرور Firefox VPN همگام‌سازی شد") }
                                        .onFailure {
                                            repository.ensureBuiltInNarcissusServers()
                                            platform.toast("لیست سرورهای Firefox VPN همگام شد")
                                        }
                                }
                                BuiltInEngineKind.Urnetwork -> {
                                    val c = urnActions?.syncServers() ?: 0
                                    if (c > 0) platform.toast("$c کشور URnetwork به‌روزرسانی شد")
                                    else {
                                        repository.ensureBuiltInUrnetworkServers()
                                        platform.toast("فهرست پایه URnetwork همگام شد")
                                    }
                                }
                                BuiltInEngineKind.TunnelBear -> {
                                    val c = repository.syncBuiltInTunnelBearServers()
                                    platform.toast("$c سرور TunnelBear همگام‌سازی شد")
                                }
                            }
                        } finally {
                            syncing = false
                        }
                    }
                }
            }

            engineServerListItems(
                sectionTitle = "سرورهای ${selectedEngine.title}",
                accent = selectedEngine.accent,
                palette = palette,
                servers = filteredServers,
                activeId = activeId,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                pingingAll = pingingAll,
                pingProgress = pingProgress,
                syncing = syncing,
                pingingServerId = pingingSingleId,
                onPingAll = {
                    val gephBlocked = selectedEngine == BuiltInEngineKind.Geph &&
                        (gephActions?.isBinaryAvailable() != true || !gephHasAccount)
                    val warpBlocked = selectedEngine == BuiltInEngineKind.Warp &&
                        warpActions?.isBinaryAvailable() != true
                    if (selectedEngine == BuiltInEngineKind.Windscribe &&
                        !wsHasUsable &&
                        filteredServers.none { it.windscribeSettings()?.hasInlineWireGuard() == true }
                    ) {
                        platform.toast("برای پینگ واقعی WireGuard ابتدا وارد حساب Windscribe شوید یا فایل .conf وارد کنید")
                    } else if (gephBlocked) {
                        platform.toast(
                            if (gephActions?.isBinaryAvailable() != true) "موتور Geph در این بیلد موجود نیست"
                            else "برای اندازه‌گیری پینگ Geph ابتدا «ساخت حساب رایگان» را بزنید",
                        )
                    } else if (warpBlocked) {
                        platform.toast("هسته Cloudflare WARP در این بیلد موجود نیست")
                    } else if (!pingingAll && filteredServers.isNotEmpty()) {
                        val targets = when (selectedEngine) {
                            BuiltInEngineKind.Geph -> filteredServers.filter { it.gephSettings()?.isAuto != true }.take(8)
                                .ifEmpty { filteredServers.take(8) }
                            BuiltInEngineKind.Warp -> filteredServers.take(4)
                            else -> filteredServers
                        }
                        pingingAll = true
                        pingProgress = 0 to targets.size
                        scope.launch(Dispatchers.Default) {
                            try {
                                PingService.measureAll(
                                    profiles = targets,
                                    useRealDelay = true,
                                    concurrency = 8,
                                    chainConfig = repository::chainProbeConfig,
                                    detectCountry = false,
                                    onProgress = { done, total -> pingProgress = done to total },
                                ) { id, ms, cc ->
                                    repository.setPing(id, ms ?: PingService.FAILED_PING, cc, persist = false)
                                }
                                repository.flushProfiles()
                            } finally {
                                pingingAll = false
                                pingProgress = null
                            }
                        }
                    }
                },
                onSync = onSync,
                onPingSingle = { profile ->
                    val ws = profile.windscribeSettings()
                    val gp = profile.gephSettings()
                    val wp = profile.warpSettings()
                    if (ws != null && !ws.hasInlineWireGuard() && !WindscribeRuntime.hasUsableAccount()) {
                        platform.toast("برای پینگ واقعی WireGuard ابتدا وارد حساب Windscribe شوید یا فایل .conf وارد کنید")
                    } else if (gp != null && (gephActions?.isBinaryAvailable() != true || !gephHasAccount)) {
                        platform.toast(
                            if (gephActions?.isBinaryAvailable() != true) "موتور Geph در این بیلد موجود نیست"
                            else "برای اندازه‌گیری پینگ Geph ابتدا «ساخت حساب رایگان» را بزنید",
                        )
                    } else if (wp != null && warpActions?.isBinaryAvailable() != true) {
                        platform.toast("هسته Cloudflare WARP در این بیلد موجود نیست")
                    } else if (pingingSingleId == null) {
                        pingingSingleId = profile.id
                        scope.launch(Dispatchers.Default) {
                            try {
                                val ms = PingService.realDelay(profile, chainConfig = repository::chainProbeConfig)
                                val msInt = if (ms > 0L) ms.toInt() else PingService.FAILED_PING
                                repository.setPing(profile.id, msInt, profile.countryCode, persist = true)
                            } finally {
                                pingingSingleId = null
                            }
                        }
                    }
                },
                onSelectServer = { profile ->
                    // Sync URnetwork selected location into UrnetworkActions when choosing a country server.
                    profile.urNetworkSettings()?.let { urn ->
                        if (urn.isBest) {
                            urnActions?.setLocation(null)
                        } else {
                            val cc = urn.countryCode.lowercase()
                            val locId = runCatching {
                                urn.locationJson.substringAfter("\"country_location_id\":\"").substringBefore('"')
                            }.getOrNull().orEmpty()
                            if (locId.isNotBlank()) {
                                urnActions?.setLocation(
                                    UrnetworkLocationUi(
                                        id = locId,
                                        code = cc,
                                        name = urn.countryName.ifBlank { profile.name },
                                        providers = 0,
                                    ),
                                )
                            }
                        }
                    }
                    repository.setActive(profile.id)
                    onServerActivated()
                },
                onDeleteServer = { profile ->
                    repository.remove(profile.id)
                },
            )
        }
    }
}
