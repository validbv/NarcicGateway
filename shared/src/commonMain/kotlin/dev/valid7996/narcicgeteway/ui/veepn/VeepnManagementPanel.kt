package dev.valid7996.narcicgeteway.ui.veepn

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.veepn.VeepnRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import dev.valid7996.narcicgeteway.ui.theme.rememberNaturalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope

val VEEPN_ACCENT = Color(0xFF00B4A2)

/** VeePN free guest panel: no account, selectable free locations below. */
@Composable
fun VeepnManagementPanel(
    repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val platform = LocalPlatform.current
    val syncing by VeepnRuntime.syncing.collectAsState()
    val profiles by repository.profiles.collectAsState()
    val serverCount = profiles.count { it.isVeepn }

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
            Text(
                text = tr(
                    en = "VeePN free guest · no account",
                    fa = "مهمان رایگان VeePN · بدون حساب",
                    ar = "ضيف VeePN المجاني · بدون حساب",
                    es = "Invitado gratis de VeePN · sin cuenta",
                    ru = "Бесплатный гость VeePN · без аккаунта",
                    zh = "VeePN 免费访客 · 无需账户",
                ),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary,
            )
            Text(
                text = tr(
                    en = "Continue as guest to load the free locations, then pick a country below. Ping is measured through the real proxy.",
                    fa = "به‌عنوان مهمان ادامه دهید تا مکان‌های رایگان بیایند، بعد کشور را از لیست زیر انتخاب کنید. پینگ از پروکسی واقعی اندازه‌گیری می‌شود.",
                    ar = "تابع كضيف لتحميل المواقع المجانية، ثم اختر دولة من القائمة أدناه. يُقاس البينغ عبر البروكسي الحقيقي.",
                    es = "Continúa como invitado para cargar las ubicaciones gratis y elige un país abajo. El ping se mide por el proxy real.",
                    ru = "Продолжите как гость, чтобы загрузить бесплатные локации, затем выберите страну ниже. Пинг измеряется через реальный прокси.",
                    zh = "以访客继续加载免费位置，然后在下方选择国家。延迟通过真实代理测量。",
                ),
                fontSize = 12.5.sp,
                color = palette.textSecondary,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = trRuntime(
                        en = "$serverCount free locations",
                        fa = "$serverCount مکان رایگان",
                        ar = "$serverCount موقع مجاني",
                        es = "$serverCount ubicaciones gratis",
                        ru = "Бесплатных локаций: $serverCount",
                        zh = "$serverCount 个免费位置",
                    ),
                    fontSize = 12.5.sp,
                    color = palette.textSecondary,
                )
                Button(
                    enabled = !syncing,
                    onClick = {
                        val started = VeepnRuntime.launchGuestSync { result ->
                            CoroutineScope(Dispatchers.Main).launch {
                                result
                                    .onSuccess { platform.toast(it.messageFa) }
                                    .onFailure { error ->
                                        platform.toast(
                                            error.message ?: trRuntime(
                                                "Failed to load VeePN guest servers",
                                                "خطا در دریافت سرورهای مهمان VeePN",
                                                "فشل جلب خوادم ضيف VeePN",
                                                "Error al obtener servidores de invitado VeePN",
                                                "Ошибка получения гостевых серверов VeePN",
                                                "获取 VeePN 访客服务器失败",
                                            ),
                                        )
                                    }
                            }
                        }
                        if (!started && !syncing) {
                            platform.toast(
                                trRuntime(
                                    "VeePN sync module not ready",
                                    "ماژول همگام‌سازی VeePN آماده نیست",
                                    "وحدة مزامنة VeePN غير جاهزة",
                                    "El módulo de VeePN no está listo",
                                    "Модуль VeePN не готов",
                                    "VeePN 同步模块未就绪",
                                ),
                            )
                        }
                    },
                ) {
                    if (syncing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(
                            tr(
                                en = "Continue as guest",
                                fa = "ادامه به‌عنوان مهمان",
                                ar = "المتابعة كضيف",
                                es = "Continuar como invitado",
                                ru = "Продолжить как гость",
                                zh = "以访客继续",
                            ),
                        )
                    }
                }
            }
        }
    }
}
