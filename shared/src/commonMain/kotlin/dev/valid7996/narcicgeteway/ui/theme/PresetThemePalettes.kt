package dev.valid7996.narcicgeteway.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.AppSettings

/**
 * Cohesive color token set for a built-in theme preset in a specific polarity (Night or Day).
 * Used exclusively for Desktop UI & harmonized preset selection so Android mobile visuals
 * remain completely untouched.
 */
data class HarmonizedThemePalette(
    val id: String,
    val title: String,
    val subtitle: String,
    val accent: Color,
    val secondary: Color,
    val connect: Color,
    val connected: Color,
    val download: Color,
    val upload: Color,
    val downloadTile: Color,
    val uploadTile: Color,
    val bgTop: Color,
    val bgBottom: Color,
    val cardBg: Color,
    val cardElevated: Color,
    val dashBg: Color,
    val border: Color,
    val subtleBorder: Color,
    val navActive: Color,
    val navBg: Color,
    val navBorder: Color,
    val ambientGlow: Color,
    val ink: Color,
    val subInk: Color,
    val cardWater: Color,
)

data class DesktopPresetInfo(
    val id: String,
    val title: String,
    val subtitle: String,
)

val DesktopPresetInfos: List<DesktopPresetInfo> = listOf(
    DesktopPresetInfo("obsidian_silver", "Obsidian Silver", "Minimal smoked glass with high contrast"),
    DesktopPresetInfo("cyberpunk_pink", "Neon Cyberpunk", "Vibrant magenta and cosmic violet"),
    DesktopPresetInfo("matrix_emerald", "Matrix Emerald", "Digital emerald with cool cyan"),
    DesktopPresetInfo("ice_ocean", "Ice Ocean", "Crisp ice blue and deep indigo"),
    DesktopPresetInfo("sunset_amber", "Sunset Amber", "Warm gold, coral, and crisp ink"),
    DesktopPresetInfo("violet_cosmos", "Violet Cosmos", "Electric violet and soft aqua"),
)

private data class PresetPair(
    val night: HarmonizedThemePalette,
    val day: HarmonizedThemePalette,
)

private val PresetPairs: Map<String, PresetPair> = mapOf(
    "obsidian_silver" to PresetPair(
        night = HarmonizedThemePalette(
            id = "obsidian_silver",
            title = "Obsidian Silver",
            subtitle = "Minimal smoked glass with high contrast",
            accent = Color(0xFFE2E8F0),
            secondary = Color(0xFF38BDF8),
            connect = Color(0xFFE2E8F0),
            connected = Color(0xFF10B981),
            download = Color(0xFF38BDF8),
            upload = Color(0xFFA78BFA),
            downloadTile = Color(0xFF111827),
            uploadTile = Color(0xFF161C2C),
            bgTop = Color(0xFF0D1017),
            bgBottom = Color(0xFF06070B),
            cardBg = Color(0xFF131720),
            cardElevated = Color(0xFF1B212E),
            dashBg = Color(0xF0141923),
            border = Color(0xFF94A3B8),
            subtleBorder = Color(0x2ACBD5E1),
            navActive = Color(0xFFF1F5F9),
            navBg = Color(0xF510141D),
            navBorder = Color(0x3694A3B8),
            ambientGlow = Color(0xFF64748B),
            ink = Color(0xFFF8FAFC),
            subInk = Color(0xFF94A3B8),
            cardWater = Color(0xFF64748B),
        ),
        day = HarmonizedThemePalette(
            id = "obsidian_silver",
            title = "Obsidian Silver",
            subtitle = "Crisp daylight with silver and classic blue",
            accent = Color(0xFF1E293B),
            secondary = Color(0xFF0284C7),
            connect = Color(0xFF1E293B),
            connected = Color(0xFF059669),
            download = Color(0xFF0284C7),
            upload = Color(0xFF4F46E5),
            downloadTile = Color(0xFFEAF3FB),
            uploadTile = Color(0xFFEEF1F7),
            bgTop = Color(0xFFF3F6FA),
            bgBottom = Color(0xFFE5EBF3),
            cardBg = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFF8FAFC),
            dashBg = Color(0xFAFFFFFF),
            border = Color(0xFF475569),
            subtleBorder = Color(0xFFD0D9E4),
            navActive = Color(0xFF0F172A),
            navBg = Color(0xFAFFFFFF),
            navBorder = Color(0xFFD0D9E4),
            ambientGlow = Color(0x200284C7),
            ink = Color(0xFF0F172A),
            subInk = Color(0xFF475569),
            cardWater = Color(0x4064748B),
        ),
    ),

    "cyberpunk_pink" to PresetPair(
        night = HarmonizedThemePalette(
            id = "cyberpunk_pink",
            title = "Neon Cyberpunk",
            subtitle = "Vibrant magenta and cosmic violet",
            accent = Color(0xFFF72585),
            secondary = Color(0xFF8B5CF6),
            connect = Color(0xFFF72585),
            connected = Color(0xFF10B981),
            download = Color(0xFF06B6D4),
            upload = Color(0xFFF72585),
            downloadTile = Color(0xFF10192A),
            uploadTile = Color(0xFF210C22),
            bgTop = Color(0xFF10071B),
            bgBottom = Color(0xFF06030C),
            cardBg = Color(0xFF160B22),
            cardElevated = Color(0xFF221134),
            dashBg = Color(0xF0170C24),
            border = Color(0xFFF72585),
            subtleBorder = Color(0x36F72585),
            navActive = Color(0xFFF72585),
            navBg = Color(0xF513091E),
            navBorder = Color(0x3CF72585),
            ambientGlow = Color(0xFFF72585),
            ink = Color(0xFFFDF2F8),
            subInk = Color(0xFFC4B5FD),
            cardWater = Color(0xFF9D174D),
        ),
        day = HarmonizedThemePalette(
            id = "cyberpunk_pink",
            title = "Neon Cyberpunk",
            subtitle = "Soft rose with vivid berry and violet",
            accent = Color(0xFFDB2777),
            secondary = Color(0xFF7C3AED),
            connect = Color(0xFFDB2777),
            connected = Color(0xFF059669),
            download = Color(0xFF0284C7),
            upload = Color(0xFFDB2777),
            downloadTile = Color(0xFFEAF6FC),
            uploadTile = Color(0xFFFCE7F3),
            bgTop = Color(0xFFFDF4F8),
            bgBottom = Color(0xFFF5E6F0),
            cardBg = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFFFF8FB),
            dashBg = Color(0xFAFFFFFF),
            border = Color(0xFFDB2777),
            subtleBorder = Color(0xFFF1C6DD),
            navActive = Color(0xFFDB2777),
            navBg = Color(0xFAFFFFFF),
            navBorder = Color(0xFFECC2D9),
            ambientGlow = Color(0x20DB2777),
            ink = Color(0xFF1A0E1B),
            subInk = Color(0xFF6B4C65),
            cardWater = Color(0x40DB2777),
        ),
    ),

    "matrix_emerald" to PresetPair(
        night = HarmonizedThemePalette(
            id = "matrix_emerald",
            title = "Matrix Emerald",
            subtitle = "Digital emerald with cool cyan",
            accent = Color(0xFF10B981),
            secondary = Color(0xFF22D3EE),
            connect = Color(0xFF10B981),
            connected = Color(0xFF059669),
            download = Color(0xFF22D3EE),
            upload = Color(0xFF10B981),
            downloadTile = Color(0xFF0A2024),
            uploadTile = Color(0xFF092118),
            bgTop = Color(0xFF071512),
            bgBottom = Color(0xFF030A08),
            cardBg = Color(0xFF0B1E19),
            cardElevated = Color(0xFF122C25),
            dashBg = Color(0xF00B1E19),
            border = Color(0xFF10B981),
            subtleBorder = Color(0x3610B981),
            navActive = Color(0xFF34D399),
            navBg = Color(0xF5081713),
            navBorder = Color(0x3C10B981),
            ambientGlow = Color(0xFF10B981),
            ink = Color(0xFFECFDF5),
            subInk = Color(0xFF86EFAC),
            cardWater = Color(0xFF047857),
        ),
        day = HarmonizedThemePalette(
            id = "matrix_emerald",
            title = "Matrix Emerald",
            subtitle = "Fresh mint with high-contrast emerald",
            accent = Color(0xFF059669),
            secondary = Color(0xFF0284C7),
            connect = Color(0xFF059669),
            connected = Color(0xFF047857),
            download = Color(0xFF0284C7),
            upload = Color(0xFF059669),
            downloadTile = Color(0xFFE6F4FA),
            uploadTile = Color(0xFFE6F7F0),
            bgTop = Color(0xFFF2FBF7),
            bgBottom = Color(0xFFE2F5EC),
            cardBg = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFF7FCFA),
            dashBg = Color(0xFAFFFFFF),
            border = Color(0xFF059669),
            subtleBorder = Color(0xFFB7E4CE),
            navActive = Color(0xFF059669),
            navBg = Color(0xFAFFFFFF),
            navBorder = Color(0xFFB7E4CE),
            ambientGlow = Color(0x20059669),
            ink = Color(0xFF0B1F18),
            subInk = Color(0xFF3F6256),
            cardWater = Color(0x40059669),
        ),
    ),

    "ice_ocean" to PresetPair(
        night = HarmonizedThemePalette(
            id = "ice_ocean",
            title = "Ice Ocean",
            subtitle = "Crisp ice blue and deep indigo",
            accent = Color(0xFF38BDF8),
            secondary = Color(0xFF818CF8),
            connect = Color(0xFF0EA5E9),
            connected = Color(0xFF10B981),
            download = Color(0xFF38BDF8),
            upload = Color(0xFF818CF8),
            downloadTile = Color(0xFF0B1F33),
            uploadTile = Color(0xFF151833),
            bgTop = Color(0xFF071222),
            bgBottom = Color(0xFF030812),
            cardBg = Color(0xFF0B1A2E),
            cardElevated = Color(0xFF122742),
            dashBg = Color(0xF00B1B30),
            border = Color(0xFF38BDF8),
            subtleBorder = Color(0x3638BDF8),
            navActive = Color(0xFF38BDF8),
            navBg = Color(0xF5081526),
            navBorder = Color(0x3C38BDF8),
            ambientGlow = Color(0xFF0284C7),
            ink = Color(0xFFF0F9FF),
            subInk = Color(0xFF93C5FD),
            cardWater = Color(0xFF0369A1),
        ),
        day = HarmonizedThemePalette(
            id = "ice_ocean",
            title = "Ice Ocean",
            subtitle = "Bright sky with oceanic blue",
            accent = Color(0xFF0284C7),
            secondary = Color(0xFF4F46E5),
            connect = Color(0xFF0284C7),
            connected = Color(0xFF059669),
            download = Color(0xFF0284C7),
            upload = Color(0xFF4F46E5),
            downloadTile = Color(0xFFE4F3FC),
            uploadTile = Color(0xFFECEEFE),
            bgTop = Color(0xFFF2F9FF),
            bgBottom = Color(0xFFE0F0FE),
            cardBg = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFF7FBFF),
            dashBg = Color(0xFAFFFFFF),
            border = Color(0xFF0284C7),
            subtleBorder = Color(0xFFBAE0FA),
            navActive = Color(0xFF0284C7),
            navBg = Color(0xFAFFFFFF),
            navBorder = Color(0xFFB5DCF7),
            ambientGlow = Color(0x200284C7),
            ink = Color(0xFF0C1A2A),
            subInk = Color(0xFF47607A),
            cardWater = Color(0x400284C7),
        ),
    ),

    "sunset_amber" to PresetPair(
        night = HarmonizedThemePalette(
            id = "sunset_amber",
            title = "Sunset Amber",
            subtitle = "Warm gold, coral, and crisp ink",
            accent = Color(0xFFF59E0B),
            secondary = Color(0xFFFB7185),
            connect = Color(0xFFF59E0B),
            connected = Color(0xFF10B981),
            download = Color(0xFF38BDF8),
            upload = Color(0xFFF59E0B),
            downloadTile = Color(0xFF171E2C),
            uploadTile = Color(0xFF281808),
            bgTop = Color(0xFF180E06),
            bgBottom = Color(0xFF0A0603),
            cardBg = Color(0xFF20140A),
            cardElevated = Color(0xFF2E1E10),
            dashBg = Color(0xF022150A),
            border = Color(0xFFF59E0B),
            subtleBorder = Color(0x36F59E0B),
            navActive = Color(0xFFFBBF24),
            navBg = Color(0xF51A1008),
            navBorder = Color(0x3CF59E0B),
            ambientGlow = Color(0xFFD97706),
            ink = Color(0xFFFFFBEB),
            subInk = Color(0xFFFCD34D),
            cardWater = Color(0xFFB45309),
        ),
        day = HarmonizedThemePalette(
            id = "sunset_amber",
            title = "Sunset Amber",
            subtitle = "Warm cream with balanced amber",
            accent = Color(0xFFD97706),
            secondary = Color(0xFFE11D48),
            connect = Color(0xFFD97706),
            connected = Color(0xFF059669),
            download = Color(0xFF0284C7),
            upload = Color(0xFFD97706),
            downloadTile = Color(0xFFE6F3FA),
            uploadTile = Color(0xFFFEF3C7),
            bgTop = Color(0xFFFFFCF3),
            bgBottom = Color(0xFFFDF2D6),
            cardBg = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFFFFDF7),
            dashBg = Color(0xFAFFFFFF),
            border = Color(0xFFD97706),
            subtleBorder = Color(0xFFF6D992),
            navActive = Color(0xFFB45309),
            navBg = Color(0xFAFFFFFF),
            navBorder = Color(0xFFF2D48E),
            ambientGlow = Color(0x20D97706),
            ink = Color(0xFF23160A),
            subInk = Color(0xFF735737),
            cardWater = Color(0x40D97706),
        ),
    ),

    "violet_cosmos" to PresetPair(
        night = HarmonizedThemePalette(
            id = "violet_cosmos",
            title = "Violet Cosmos",
            subtitle = "Electric violet and soft aqua",
            accent = Color(0xFF8B5CF6),
            secondary = Color(0xFF22D3EE),
            connect = Color(0xFF8B5CF6),
            connected = Color(0xFF10B981),
            download = Color(0xFF22D3EE),
            upload = Color(0xFFA78BFA),
            downloadTile = Color(0xFF101D33),
            uploadTile = Color(0xFF1E1138),
            bgTop = Color(0xFF100A24),
            bgBottom = Color(0xFF060412),
            cardBg = Color(0xFF160F30),
            cardElevated = Color(0xFF221847),
            dashBg = Color(0xF0181134),
            border = Color(0xFF8B5CF6),
            subtleBorder = Color(0x388B5CF6),
            navActive = Color(0xFFA78BFA),
            navBg = Color(0xF5120C28),
            navBorder = Color(0x3C8B5CF6),
            ambientGlow = Color(0xFF7C3AED),
            ink = Color(0xFFF5F3FF),
            subInk = Color(0xFFC4B5FD),
            cardWater = Color(0xFF5B21B6),
        ),
        day = HarmonizedThemePalette(
            id = "violet_cosmos",
            title = "Violet Cosmos",
            subtitle = "Soft lavender with royal violet",
            accent = Color(0xFF6D28D9),
            secondary = Color(0xFF0284C7),
            connect = Color(0xFF6D28D9),
            connected = Color(0xFF059669),
            download = Color(0xFF0284C7),
            upload = Color(0xFF6D28D9),
            downloadTile = Color(0xFFE6F3FA),
            uploadTile = Color(0xFFF1EBFE),
            bgTop = Color(0xFFF7F5FF),
            bgBottom = Color(0xFFEBE4FC),
            cardBg = Color(0xFFFFFFFF),
            cardElevated = Color(0xFFFAF9FF),
            dashBg = Color(0xFAFFFFFF),
            border = Color(0xFF6D28D9),
            subtleBorder = Color(0xFFD5C8FB),
            navActive = Color(0xFF6D28D9),
            navBg = Color(0xFAFFFFFF),
            navBorder = Color(0xFFD0C2F8),
            ambientGlow = Color(0x206D28D9),
            ink = Color(0xFF19122B),
            subInk = Color(0xFF584B78),
            cardWater = Color(0x406D28D9),
        ),
    ),
)

fun HarmonizedThemePalette.localizedTitle(): String = when (id) {
    "obsidian_silver" -> trRuntime("Obsidian Silver", "نقره ای ابسیدین", "فضي أوبسيديان", "Plata obsidiana", "Обсидиановое серебро", "黑曜石银")
    "cyberpunk_pink" -> trRuntime("Neon Cyberpunk", "سایبرپانک نئون", "سايبربانك نيون", "Ciberpunk neón", "Неон киберпанк", "霓虹赛博")
    "matrix_emerald" -> trRuntime("Matrix Emerald", "ماتریکس زمردی", "زمرد ماتريكس", "Esmeralda Matrix", "Изумруд матрицы", "矩阵翡翠")
    "ice_ocean" -> trRuntime("Ice Ocean", "اقیانوس یخی", "المحيط الجليدي", "Océano helado", "Ледяной океан", "冰海蓝")
    "sunset_amber" -> trRuntime("Sunset Amber", "غروب کهربایی", "عنبر الغروب", "Ámbar atardecer", "Янтарный закат", "日落琥珀")
    "violet_cosmos" -> trRuntime("Violet Cosmos", "کیهان بنفش", "كون بنفسجي", "Cosmos violeta", "Фиолетовый космос", "紫韵星空")
    else -> title
}

fun HarmonizedThemePalette.localizedSubtitle(): String {
    val dark = bgTop.luminance() < 0.5f
    return when (id) {
        "obsidian_silver" -> if (dark) {
            trRuntime("Minimal smoked glass with high contrast", "شیشه دودی مینیمال با کنتراست بالا", "زجاج داكن بسيط بتباين عالٍ", "Cristal ahumado minimalista de alto contraste", "Минималистичное тёмное стекло с высоким контрастом", "高对比度极简烟熏玻璃")
        } else {
            trRuntime("Crisp daylight with silver and classic blue", "روز روشن با نقره‌ای و آبی کلاسیک", "إضاءة نهارية مع فضي وأزرق كلاسيكي", "Luz diurna nítida con plata y azul clásico", "Светлый день с серебром и классическим синим", "明亮日间配经典银蓝")
        }
        "cyberpunk_pink" -> if (dark) {
            trRuntime("Vibrant magenta and cosmic violet", "سرخابی درخشان و بنفش کیهانی", "أرجواني ساطع وبنفسجي كوني", "Magenta vibrante y violeta cósmico", "Яркая фуксия и космический фиолетовый", "耀眼品红与星空紫")
        } else {
            trRuntime("Soft rose with vivid berry and violet", "رز روشن با تمشک و بنفش خوانا", "وردي فاتح مع توتي وبنفسجي واضح", "Rosa suave con tono baya y violeta", "Светлая роза с ягодным и фиолетовым", "浅玫瑰配浆果紫")
        }
        "matrix_emerald" -> if (dark) {
            trRuntime("Digital emerald with cool cyan", "زمرد دیجیتال با فیروزه‌ای خنک", "زمرد رقمي مع سماوي بارد", "Esmeralda digital con cian frío", "Цифровой изумруд и прохладный циан", "数字翡翠配冷青色")
        } else {
            trRuntime("Fresh mint with high-contrast emerald", "نعنایی لطیف و زمرد پرکنتراست", "نعناعي لطيف مع زمرد عالي التباين", "Menta fresca con esmeralda de alto contraste", "Мягкая мята и контрастный изумруд", "清新薄荷配高对比翡翠")
        }
        "ice_ocean" -> if (dark) {
            trRuntime("Crisp ice blue and deep indigo", "آبی یخی شفاف و نیلی عمیق", "أزرق جليدي نقي ونيلي عميق", "Azul hielo nítido e índigo profundo", "Чистый ледяной синий и глубокий индиго", "清透冰蓝配深靛蓝")
        } else {
            trRuntime("Bright sky with oceanic blue", "آسمانی روشن و آبی اقیانوسی", "سماء مشرقة وأزرق محيطي", "Cielo luminoso con azul oceánico", "Светлое небо и океанский синий", "明朗晴空配海洋蓝")
        }
        "sunset_amber" -> if (dark) {
            trRuntime("Warm gold, coral, and crisp ink", "طلایی گرم، مرجانی و خوانا", "ذهبي دافئ ومرجاني واضح", "Oro cálido, coral y alto contraste", "Тёплое золото, коралл и чёткий текст", "暖金珊瑚与高对比")
        } else {
            trRuntime("Warm cream with balanced amber", "کرِم گرم با کهربایی متعادل", "كريمي دافئ مع عنبر متوازن", "Crema cálida con ámbar equilibrado", "Тёплый крем со сбалансированным янтарём", "暖奶油配平衡琥珀")
        }
        "violet_cosmos" -> if (dark) {
            trRuntime("Electric violet and soft aqua", "ویولت الکتریک و آکوای لطیف", "بنفسجي كهربائي وأكوا ناعم", "Violeta eléctrico y aguamarina suave", "Электрический фиолет и мягкая аква", "电光紫配柔水色")
        } else {
            trRuntime("Soft lavender with royal violet", "اسطوخودوس روشن با بنفش سلطنتی", "لافندر فاتح مع بنفسجي ملكي", "Lavanda suave con violeta real", "Светлая лаванда и королевский фиолет", "淡薰衣草配皇家紫")
        }
        else -> subtitle
    }
}

fun canonicalPresetId(profileId: String?): String = when (profileId) {
    "blossom" -> "cyberpunk_pink"
    "noir", null, "" -> "obsidian_silver"
    else -> if (profileId in PresetPairs) profileId else "obsidian_silver"
}

/**
 * Returns the harmonized Night or Day palette for [profileId].
 * Unknown IDs default to Obsidian & Silver. When [amoled] is true in dark mode,
 * deep canvas stops shift to pitch black while panels keep gentle elevation.
 */
fun harmonizedPaletteFor(
    profileId: String?,
    dark: Boolean,
    amoled: Boolean = false,
): HarmonizedThemePalette {
    val pair = PresetPairs.getValue(canonicalPresetId(profileId))
    val base = if (dark) pair.night else pair.day
    if (!dark || !amoled) return base
    return base.copy(
        bgTop = Color(0xFF000000),
        bgBottom = Color(0xFF000000),
        cardBg = Color(0xFF09090D),
        cardElevated = Color(0xFF13131A),
        dashBg = Color(0xF508080C),
        navBg = Color(0xFA040407),
    )
}

/**
 * Ensures accents stay high-contrast against their dark or light surface.
 */
fun readableAccentOn(accent: Color, isDark: Boolean, fallback: Color): Color = when {
    !isDark && accent.luminance() > 0.60f -> fallback
    isDark && accent.luminance() < 0.08f -> fallback
    else -> accent
}

/**
 * Builds a harmonized Desktop [Personalization] that adapts seamlessly between Night and Day modes.
 */
fun AppSettings.toDesktopPersonalization(dark: Boolean): Personalization {
    val preset = harmonizedPaletteFor(themeProfileId, dark = dark, amoled = amoledBlack)
    val resolveAccent = { raw: Long?, fallback: Color ->
        raw?.argbLongToColor()?.let { readableAccentOn(it, isDark = dark, fallback = fallback) } ?: fallback
    }
    return Personalization(
        downloadColor = resolveAccent(customDownloadColor, preset.download),
        uploadColor = resolveAccent(customUploadColor, preset.upload),
        downloadTileColor = preset.downloadTile,
        uploadTileColor = preset.uploadTile,
        connectColor = resolveAccent(customConnectColor, preset.connect),
        connectedColor = resolveAccent(customConnectedColor, preset.connected),
        tapHintColor = preset.subInk,
        configCardColor = preset.cardBg,
        configCardTextColor = preset.ink,
        serverCardColor = preset.cardBg,
        serverActiveColor = preset.accent,
        textColor = preset.ink,
        serverBorderColor = resolveAccent(customServerBorderColor, preset.border),
        cardWaterColor = preset.cardWater,
        cardBgColor = preset.cardBg,
        dashboardBorderColor = preset.subtleBorder,
        dashboardBgColor = preset.dashBg,
        dashboardTextColor = preset.ink,
        navActiveColor = resolveAccent(customNavActiveColor, preset.navActive),
        navBgColor = preset.navBg,
        navBorderColor = preset.navBorder,
        ambientGlowColor = preset.ambientGlow,
        bgGradientTop = preset.bgTop,
        bgGradientBottom = preset.bgBottom,
        alwaysShowDashboard = alwaysShowDashboard,
        settingsTileLayout = settingsTileLayout,
        cornerStyle = cardCornerStyle,
        density = listDensity,
        showServerPing = showServerPing,
        showServerUsage = showServerUsage,
        monospaceAddress = monospaceAddress,
        showTrafficTiles = showTrafficTiles,
        trafficTilesAboveHero = trafficTilesAboveHero,
        trafficTileSize = trafficTileSize,
        trafficCardStyle = trafficCardStyle,
        themeProfileId = canonicalPresetId(themeProfileId),
        amoledBlack = dark && amoledBlack,
        dynamicColor = dynamicColor,
    )
}

/**
 * Builds a Material 3 [ColorScheme] tailored for Desktop UI using [harmonizedPaletteFor].
 */
fun ColorScheme.withDesktopThemeProfile(
    profileId: String?,
    dark: Boolean,
    amoled: Boolean = false,
): ColorScheme {
    val preset = harmonizedPaletteFor(profileId, dark = dark, amoled = amoled)
    val onAccent = if (preset.accent.luminance() > 0.52f) Color(0xFF0F172A) else Color.White
    val onSec = if (preset.secondary.luminance() > 0.52f) Color(0xFF0F172A) else Color.White
    val primaryContainer = if (dark) lerp(preset.accent, preset.bgTop, 0.76f) else lerp(preset.accent, Color.White, 0.86f)
    val onPrimaryContainer = if (dark) lerp(preset.accent, Color.White, 0.85f) else lerp(preset.accent, Color.Black, 0.65f)
    val surfaceHigh = if (dark) preset.cardElevated else lerp(preset.bgBottom, Color.White, 0.45f)

    return copy(
        primary = preset.accent,
        onPrimary = onAccent,
        secondary = preset.secondary,
        onSecondary = onSec,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = preset.accent,
        surfaceTint = preset.accent,
        background = preset.bgTop,
        onBackground = preset.ink,
        surface = preset.cardBg,
        onSurface = preset.ink,
        onSurfaceVariant = preset.subInk,
        outline = preset.subtleBorder,
        outlineVariant = preset.subtleBorder,
        surfaceContainerLowest = preset.bgBottom,
        surfaceContainerLow = preset.bgTop,
        surfaceContainer = preset.cardBg,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = if (dark) lerp(surfaceHigh, Color.White, 0.06f) else preset.bgBottom,
        surfaceDim = preset.bgBottom,
    )
}

/**
 * Switches the active Desktop preset theme while clearing stale single-polarity color overrides.
 */
fun AppSettings.applyDesktopPreset(presetId: String): AppSettings = copy(
    customDownloadColor = null,
    customUploadColor = null,
    customDownloadTileColor = null,
    customUploadTileColor = null,
    customConnectColor = null,
    customConnectedColor = null,
    customTapHintColor = null,
    customConfigCardColor = null,
    customConfigCardTextColor = null,
    customServerCardColor = null,
    customServerActiveColor = null,
    customServerBorderColor = null,
    customCardWaterColor = null,
    customCardBgColor = null,
    customDashboardBorderColor = null,
    customDashboardBgColor = null,
    customDashboardTextColor = null,
    customTextColor = null,
    customNavActiveColor = null,
    customNavBgColor = null,
    customNavBorderColor = null,
    customAmbientGlowColor = null,
    customBgGradientTop = null,
    customBgGradientBottom = null,
    themeProfileId = canonicalPresetId(presetId),
)
