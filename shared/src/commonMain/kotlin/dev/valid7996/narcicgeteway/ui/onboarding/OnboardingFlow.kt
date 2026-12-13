package dev.valid7996.narcicgeteway.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.model.AnimationMode
import dev.valid7996.narcicgeteway.domain.model.AppLanguage
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import dev.valid7996.narcicgeteway.domain.model.ThemeMode
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.ui.platform.BackHandler
import dev.valid7996.narcicgeteway.ui.theme.LocalMotionPolicy
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun OnboardingFlow(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onLanguage: (AppLanguage) -> Unit,
    onFinish: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val totalSteps = 4

    BackHandler(enabled = step > 0) {
        step--
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp)
                .padding(top = 44.dp, bottom = 28.dp),
        ) {
            StepIndicator(currentStep = step, totalSteps = totalSteps)
            Spacer(Modifier.height(20.dp))

            val motionPolicy = LocalMotionPolicy.current
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val spec = motionPolicy.easeSpec<androidx.compose.ui.unit.IntOffset>(normalMs = 280, mediumMs = 140)
                    val fadeSpec = motionPolicy.easeSpec<Float>(normalMs = 220, mediumMs = 130)
                    if (targetState > initialState) {
                        (slideInHorizontally(spec) { it } + fadeIn(fadeSpec)) togetherWith
                            (slideOutHorizontally(spec) { -it } + fadeOut(fadeSpec))
                    } else {
                        (slideInHorizontally(spec) { -it } + fadeIn(fadeSpec)) togetherWith
                            (slideOutHorizontally(spec) { it } + fadeOut(fadeSpec))
                    }
                },
                label = "onboarding-step-transition",
                modifier = Modifier.weight(1f),
            ) { current ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    when (current) {
                        0 -> WelcomeStep()
                        1 -> LanguageStep(settings, onLanguage)
                        2 -> ThemeProfileStep(settings, onUpdate)
                        3 -> ThemeModeStep(settings, onUpdate)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { step-- },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.onb_back),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                if (step < totalSteps - 1) {
                    Button(
                        onClick = { step++ },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.onb_next),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                    }
                } else {
                    Button(
                        onClick = onFinish,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.onb_get_started),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StepIndicator(currentStep: Int, totalSteps: Int) {
    val motion = LocalMotionPolicy.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(totalSteps) { idx ->
            val isCurrent = idx == currentStep
            val isDone = idx < currentStep
            val width by animateDpAsState(
                targetValue = if (isCurrent) 32.dp else 12.dp,
                animationSpec = motion.easeSpec(220, 130),
                label = "indicator-width",
            )
            val color by animateColorAsState(
                targetValue = when {
                    isCurrent -> MaterialTheme.colorScheme.primary
                    isDone -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                },
                animationSpec = motion.easeSpec(220, 130),
                label = "indicator-color",
            )
            Box(
                modifier = Modifier
                    .height(6.dp)
                    .width(width)
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

@Composable
private fun WelcomeStep() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))

        Box(
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.05f),
                        ),
                    ),
                )
                .border(
                    width = 2.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary,
                        ),
                    ),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_nrg_mark),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(54.dp),
            )
        }

        Spacer(Modifier.height(28.dp))

        Text(
            text = stringResource(Res.string.onb_welcome_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = stringResource(Res.string.onb_welcome_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp,
            modifier = Modifier.padding(horizontal = 8.dp),
        )

        Spacer(Modifier.height(32.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                WelcomeFeatureRow(
                    icon = "🌐",
                    title = stringResource(Res.string.onboarding_lang_title),
                    subtitle = stringResource(Res.string.onboarding_lang_sub),
                )
                WelcomeFeatureRow(
                    icon = "🎨",
                    title = stringResource(Res.string.onboarding_theme_title),
                    subtitle = stringResource(Res.string.onboarding_theme_sub),
                )
                WelcomeFeatureRow(
                    icon = "🌓",
                    title = stringResource(Res.string.onboarding_dark_title),
                    subtitle = stringResource(Res.string.onboarding_dark_sub),
                )
            }
        }
    }
}

@Composable
private fun WelcomeFeatureRow(icon: String, title: String, subtitle: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(icon, fontSize = 22.sp)
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private data class ThemePreviewInfo(
    val name: String,
    val accent: Color,
    val avatar: String,
    val desc: String,
)

@Composable
private fun LanguageStep(
    settings: AppSettings,
    onLanguage: (AppLanguage) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.onb_lang_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.onb_lang_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))

        val languages = listOf(
            Triple(AppLanguage.Persian, "فارسی" to "Persian", "🇮🇷"),
            Triple(AppLanguage.English, "English" to "English", "🇬🇧"),
            Triple(AppLanguage.Arabic, "العربية" to "Arabic", "🇸🇦"),
            Triple(AppLanguage.System, stringResource(Res.string.settings_language_system) to "System Default", "🌐"),
            Triple(AppLanguage.Chinese, "中文" to "Chinese", "🇨🇳"),
            Triple(AppLanguage.Russian, "Русский" to "Russian", "🇷🇺"),
            Triple(AppLanguage.Spanish, "Español" to "Spanish", "🇪🇸"),
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            languages.forEach { (lang, labels, flag) ->
                val (primaryLabel, subLabel) = labels
                val isSelected = settings.language == lang
                ChoiceCard(
                    title = primaryLabel,
                    subtitle = subLabel,
                    selected = isSelected,
                    leading = { Text(flag, fontSize = 20.sp) },
                    onClick = {
                        if (settings.language != lang) onLanguage(lang)
                    },
                )
            }
        }
    }
}

@Composable
private fun ThemeProfileStep(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    val palette = rememberNaturalPalette(settings.amoledBlack)
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.settings_animation_mode),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.settings_anim_level_sub),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(18.dp))

        val levels = listOf(
            Triple(AnimationMode.Normal, stringResource(Res.string.settings_anim_normal), palette.accent),
            Triple(AnimationMode.Medium, stringResource(Res.string.settings_anim_medium), palette.warning),
            Triple(AnimationMode.Off, stringResource(Res.string.settings_anim_off), palette.textSecondary),
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            levels.forEach { (mode, title, accent) ->
                ChoiceCard(
                    title = title,
                    selected = settings.animationMode == mode,
                    accentColor = accent,
                    onClick = {
                        onUpdate {
                            it.copy(
                                animationMode = mode,
                                animationModeExplicit = true,
                                reduceMotion = (mode == AnimationMode.Off),
                            )
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun ThemeModeStep(
    settings: AppSettings,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.onb_theme_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(Res.string.onb_theme_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))

        val modes = listOf(
            Triple(
                ThemeMode.System,
                stringResource(Res.string.settings_theme_system),
                stringResource(Res.string.onboarding_dark_system_desc),
            ) to ("📱" to MaterialTheme.colorScheme.primary),
            Triple(
                ThemeMode.Dark,
                stringResource(Res.string.settings_theme_dark),
                stringResource(Res.string.onboarding_dark_dark_desc),
            ) to ("🌙" to Color(0xFF818CF8)),
            Triple(
                ThemeMode.Light,
                stringResource(Res.string.settings_theme_light),
                stringResource(Res.string.onboarding_dark_light_desc),
            ) to ("☀️" to Color(0xFFF59E0B)),
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            modes.forEach { (info, meta) ->
                val (mode, title, desc) = info
                val (icon, accent) = meta
                val isSelected = settings.themeMode == mode
                ChoiceCard(
                    title = title,
                    subtitle = desc,
                    selected = isSelected,
                    accentColor = accent,
                    leading = { Text(icon, fontSize = 22.sp) },
                    onClick = { onUpdate { it.copy(themeMode = mode) } },
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Text(
            text = stringResource(Res.string.onboarding_display_options),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // AMOLED Black
            ChoiceCard(
                title = stringResource(Res.string.onboarding_amoled_title),
                subtitle = stringResource(Res.string.onboarding_amoled_sub),
                selected = settings.amoledBlack,
                accentColor = Color.White,
                leading = { Text("🖤", fontSize = 20.sp) },
                onClick = { onUpdate { it.copy(amoledBlack = !it.amoledBlack) } },
            )

            // Dynamic Color
            ChoiceCard(
                title = stringResource(Res.string.onboarding_dynamic_color_title),
                subtitle = stringResource(Res.string.onboarding_dynamic_color_sub),
                selected = settings.dynamicColor,
                accentColor = MaterialTheme.colorScheme.primary,
                leading = { Text("✨", fontSize = 20.sp) },
                onClick = { onUpdate { it.copy(dynamicColor = !it.dynamicColor) } },
            )
        }
    }
}

@Composable
private fun SwatchDots(colors: List<Color>) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        colors.forEach { swatch ->
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(swatch)
                    .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
            )
        }
    }
}

@Composable
private fun ChoiceCard(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
    accentColor: Color? = null,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val motion = LocalMotionPolicy.current
    val activeAccent = accentColor ?: MaterialTheme.colorScheme.primary
    val container by animateColorAsState(
        if (selected) activeAccent.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = motion.easeSpec(180, 120),
        label = "choice-container-color",
    )
    val borderColor by animateColorAsState(
        if (selected) activeAccent
        else Color.Transparent,
        animationSpec = motion.easeSpec(180, 120),
        label = "choice-border-color",
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = container,
        modifier = Modifier
            .fillMaxWidth()
            .border(2.dp, borderColor, RoundedCornerShape(20.dp)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(14.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) (if (activeAccent == Color.White) MaterialTheme.colorScheme.onSurface else activeAccent)
                    else MaterialTheme.colorScheme.onSurface,
                )
                if (subtitle != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) (if (activeAccent == Color.White) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f) else activeAccent.copy(alpha = 0.85f))
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (trailing != null) {
                trailing()
            } else if (selected) {
                Icon(
                    painter = painterResource(Res.drawable.ic_check_circle),
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
