@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package dev.valid7996.narcicgeteway.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.shared.resources.Res
import dev.valid7996.narcicgeteway.shared.resources.*
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun SupportPage(
    contentPadding: PaddingValues,
    modifier: Modifier,
) {
    val platform = LocalPlatform.current
    val copied = stringResource(Res.string.support_copied)
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    SettingsPageScaffold(
        title = stringResource(Res.string.support_title),
        subtitle = stringResource(Res.string.support_subtitle),
        contentPadding = contentPadding,
        modifier = modifier,
        titleIcon = Res.drawable.ic_favorite,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFFFFFF),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .border(0.5.dp, if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA), RoundedCornerShape(16.dp)),
        ) {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFFF2D55)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_favorite),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Text(
                    tr(
                        en = "To help keep Narcic Gateway servers online and updated, you can support the project via any of the addresses below:",
                        fa = "برای زنده نگه‌داشتن سرورها و آپدیت‌های مداوم نرسیس، می‌توانید از هر یک از راه‌های زیر حمایت کنید:",
                        ar = "للمساعدة في إبقاء خوادم نرسيس متاحة ومحدّثة باستمرار، يمكنك الدعم عبر أي من الطرق التالية:",
                        es = "Para ayudar a mantener los servidores activos y actualizados, puedes apoyar el proyecto mediante las siguientes direcciones:",
                        ru = "Чтобы поддерживать серверы в сети и выпускать регулярные обновления, вы можете поддержать проект одним из способов ниже:",
                        zh = "为了维持服务器稳定运行与持续更新，您可以通过以下任意方式支持我们：",
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = if (isDark) Color(0xFFF2F2F7) else Color(0xFF000000),
                )
            }
        }

        SettingsGroup {
            WalletRow(
                icon = Res.drawable.ic_coin_tether,
                label = "USDT (BEP20)",
                address = "0x1d033c99F40cF9c3D1C418174a9E2883887d860A",
                accentColor = Color(0xFF26A17B),
                onCopy = { platform.copyToClipboard(it); platform.toast(copied) },
            )
            SettingsDivider()
            WalletRow(
                icon = Res.drawable.ic_coin_tron,
                label = "TRX (TRC20)",
                address = "TAPVr6SsZwVZFY985SDTypqYAqeTA8DwKT",
                accentColor = Color(0xFFEF0027),
                onCopy = { platform.copyToClipboard(it); platform.toast(copied) },
            )
            SettingsDivider()
            WalletRow(
                icon = Res.drawable.ic_coin_ton,
                label = "TON (The Open Network)",
                address = "UQDMVgbXRWoFRYU5BZOtPkbFvoeTMnuYbK_HG81KbA6z4ohv",
                accentColor = Color(0xFF0098EA),
                onCopy = { platform.copyToClipboard(it); platform.toast(copied) },
            )
        }

        Text(
            tr(
                en = "Tap any address to copy it to your clipboard. Thank you sincerely for your support.",
                fa = "با لمس هر آدرس، به راحتی در حافظه کپی می‌شود. صمیمانه از حمایت و همراهی شما سپاسگزاریم.",
                ar = "انقر على أي عنوان لنسخه بسهولة. شكرًا جزيلاً لدعمكم وتعاونكم.",
                es = "Toca cualquier dirección para copiarla al portapapeles. Gracias de corazón por tu apoyo.",
                ru = "Нажмите на любой адрес, чтобы скопировать его. Искренне благодарим за поддержку!",
                zh = "轻触任意地址即可轻松复制。衷心感谢您的支持与陪伴。",
            ),
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun WalletRow(
    icon: DrawableResource,
    label: String,
    address: String,
    accentColor: Color = Color.Unspecified,
    onCopy: (String) -> Unit,
) {
    val palette = rememberNaturalPalette()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCopy(address) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isDark) Color(0xFF2C2C2E) else Color(0xFFE5E5EA)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon),
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isDark) Color(0xFFF2F2F7) else Color(0xFF000000),
            )
            Spacer(Modifier.height(3.dp))
            Text(
                address,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = if (isDark) Color(0xFF8E8E93) else Color(0xFF6E6E73),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            painterResource(Res.drawable.ic_content_paste),
            contentDescription = stringResource(Res.string.action_copy),
            tint = palette.accent,
            modifier = Modifier.size(20.dp),
        )
    }
}
