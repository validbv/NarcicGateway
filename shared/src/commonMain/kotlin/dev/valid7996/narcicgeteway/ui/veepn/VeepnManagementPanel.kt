package dev.valid7996.narcicgeteway.ui.veepn

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

val VEEPN_ACCENT = Color(0xFF00B4A2)
private val VEEPN_WARN = Color(0xFFE0A422)
private val VEEPN_ERR = Color(0xFFE05252)

/** VeePN free guest panel: live guest/credential readiness + optimal region + sync. */
@Composable
fun VeepnManagementPanel(
    repository: ConfigRepository,
    cardColor: Color,
    palette: NaturalPalette = rememberNaturalPalette(),
) {
    val platform = LocalPlatform.current
    val syncing by VeepnRuntime.syncing.collectAsState()
    val guestState by VeepnRuntime.state.collectAsState()
    val lastError by VeepnRuntime.lastError.collectAsState()
    val profiles by repository.profiles.collectAsState()

    val veepnProfiles = profiles.filter { it.isVeepn }
    val serverCount = veepnProfiles.size
    val readyCount = veepnProfiles.count { profile ->
        val region = profile.veepnSettings()?.region.orEmpty()
        region.isNotBlank() && guestState.serversByRegion[region].orEmpty().isNotEmpty()
    }
    val hasToken = guestState.token.isNotBlank()
    val optimal = guestState.optimalRegion.uppercase()
    val isReady = hasToken && readyCount > 0
    val statusColor = when {
        syncing -> VEEPN_ACCENT
        isReady -> VEEPN_ACCENT
        hasToken -> VEEPN_WARN
        else -> palette.textSecondary
    }
    val statusText = when {
        syncing -> tr(
            en = "Syncing…", fa = "در حال همگام‌سازی…", ar = "جارٍ المزامنة…",
            es = "Sincronizando…", ru = "Синхронизация…", zh = "同步中…",
        )
        isReady -> tr(
            en = "Ready", fa = "آماده", ar = "جاهز",
            es = "Listo", ru = "Готово", zh = "已就绪",
        )
        hasToken -> tr(
            en = "No credentials", fa = "بدون اعتبارنامه", ar = "بدون بيانات",
            es = "Sin credenciales", ru = "Нет данных", zh = "无凭据",
        )
        else -> tr(
            en = "Not synced", fa = "همگام نشده", ar = "غير مزامن",
            es = "Sin sincronizar", ru = "Не синхр.", zh = "未同步",
        )
    }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(
                            en = "VeePN free guest · no account",
                            fa = "مهمان رایگان VeePN · بدون حساب",
                            ar = "ضيف VeePN المجاني · بدون حساب",
                            es = "Invitado gratis de VeePN · sin cuenta",
                            ru = "Бесплатный гость VeePN · без аккаунта",
                            zh = "VeePN 免费访客 · 无需账户",
                        ),
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                }
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = statusText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }

            Text(
                text = tr(
                    en = "Uses the Chrome extension guest API with multi-domain racing, TCP/DoH DNS fallback, and HTTPS-443 server ranking. Credentials are stored encrypted on this device.",
                    fa = "از API مهمان افزونه کروم با مسابقه چنددامنه‌ای، fallback دی‌ان‌اس (TCP/DoH) و رتبه‌بندی سرورها روی HTTPS 443 استفاده می‌کند. اعتبارنامه‌ها رمزنگاری‌شده روی گوشی ذخیره می‌شوند.",
                    ar = "يستخدم واجهة ضيف إضافة كروم مع سباق النطاقات وDNS احتياطي وترتيب الخوادم عبر HTTPS 443. تُخزّن البيانات مشفّرة محليًا.",
                    es = "Usa la API de invitado de la extensión de Chrome con carrera de dominios, DNS TCP/DoH y ranking HTTPS 443. Las credenciales se guardan cifradas.",
                    ru = "Использует гостевой API расширения Chrome с гонкой доменов, резервным TCP/DoH DNS и ранжированием серверов по HTTPS 443. Данные хранятся зашифрованными.",
                    zh = "使用 Chrome 扩展访客 API，支持多域名竞速、TCP/DoH DNS 回退及 HTTPS 443 延迟排序。凭据在本地加密保存。",
                ),
                fontSize = 12.sp,
                color = palette.textSecondary,
                lineHeight = 17.sp,
            )

            // Live status summary box
            Surface(
                color = palette.cardSecondary.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, palette.hairline, RoundedCornerShape(10.dp)),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VeepnStatItem(
                        label = tr(
                            en = "Locations", fa = "مکان‌ها", ar = "المواقع",
                            es = "Ubicaciones", ru = "Локации", zh = "位置",
                        ),
                        value = "$readyCount / $serverCount",
                        valueColor = if (readyCount > 0) VEEPN_ACCENT else palette.textPrimary,
                        palette = palette,
                    )
                    VeepnStatItem(
                        label = tr(
                            en = "Optimal", fa = "بهینه", ar = "الأفضل",
                            es = "Óptimo", ru = "Оптим.", zh = "最佳",
                        ),
                        value = optimal.ifBlank { "—" },
                        valueColor = palette.textPrimary,
                        palette = palette,
                    )
                    VeepnStatItem(
                        label = tr(
                            en = "Synced", fa = "همگام‌سازی", ar = "المزامنة",
                            es = "Sincr.", ru = "Синхр.", zh = "同步",
                        ),
                        value = formatRelativeSync(guestState.lastSyncedAt),
                        valueColor = palette.textSecondary,
                        palette = palette,
                    )
                }
            }

            if (!lastError.isNullOrBlank() && !syncing) {
                Surface(
                    color = VEEPN_ERR.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, VEEPN_ERR.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                ) {
                    Text(
                        text = lastError.orEmpty(),
                        fontSize = 11.5.sp,
                        color = VEEPN_ERR,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (readyCount > 0) {
                        trRuntime(
                            en = "$readyCount ready for connect",
                            fa = "$readyCount مکان آماده اتصال",
                            ar = "$readyCount جاهز للاتصال",
                            es = "$readyCount listas para conectar",
                            ru = "Готово к подключению: $readyCount",
                            zh = "$readyCount 个位置可连接",
                        )
                    } else {
                        trRuntime(
                            en = "Tap sync to fetch credentials",
                            fa = "برای دریافت اعتبارنامه همگام کنید",
                            ar = "اضغط للمزامنة وجلب البيانات",
                            es = "Pulsa sincronizar para cargar",
                            ru = "Нажмите для загрузки данных",
                            zh = "点击同步获取凭据",
                        )
                    },
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                Button(
                    enabled = !syncing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VEEPN_ACCENT,
                        contentColor = Color.White,
                    ),
                    shape = RoundedCornerShape(10.dp),
                    onClick = {
                        val started = VeepnRuntime.launchGuestSync { result ->
                            CoroutineScope(Dispatchers.Main).launch {
                                result
                                    .onSuccess { outcome ->
                                        platform.toast(
                                            trRuntime(
                                                en = outcome.messageEn,
                                                fa = outcome.messageFa,
                                                ar = "${outcome.locations} مواقع VeePN المجانية (${outcome.readyRegions} جاهزة)",
                                                es = "${outcome.locations} ubicaciones VeePN gratis (${outcome.readyRegions} listas)",
                                                ru = "Загружено ${outcome.locations} локаций VeePN (${outcome.readyRegions} готово)",
                                                zh = "已加载 ${outcome.locations} 个 VeePN 免费位置（${outcome.readyRegions} 个就绪）",
                                            ),
                                        )
                                    }
                                    .onFailure { error ->
                                        platform.toast(
                                            error.message ?: trRuntime(
                                                en = "Failed to load VeePN guest servers",
                                                fa = "خطا در دریافت سرورهای مهمان VeePN",
                                                ar = "فشل جلب خوادم ضيف VeePN",
                                                es = "Error al obtener servidores de invitado VeePN",
                                                ru = "Ошибка получения гостевых серверов VeePN",
                                                zh = "获取 VeePN 访客服务器失败",
                                            ),
                                        )
                                    }
                            }
                        }
                        if (!started && !syncing) {
                            platform.toast(
                                trRuntime(
                                    en = "VeePN sync module not ready",
                                    fa = "ماژول همگام‌سازی VeePN آماده نیست",
                                    ar = "وحدة مزامنة VeePN غير جاهزة",
                                    es = "El módulo de VeePN no está listo",
                                    ru = "Модуль VeePN не готов",
                                    zh = "VeePN 同步模块未就绪",
                                ),
                            )
                        }
                    },
                ) {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                    } else {
                        Text(
                            text = if (isReady) {
                                tr(
                                    en = "Refresh guest", fa = "به‌روزرسانی مهمان", ar = "تحديث الضيف",
                                    es = "Actualizar", ru = "Обновить", zh = "刷新访客",
                                )
                            } else {
                                tr(
                                    en = "Continue as guest", fa = "ادامه به‌عنوان مهمان", ar = "المتابعة كضيف",
                                    es = "Continuar como invitado", ru = "Продолжить как гость", zh = "以访客继续",
                                )
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VeepnStatItem(
    label: String,
    value: String,
    valueColor: Color,
    palette: NaturalPalette,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = label, fontSize = 10.5.sp, color = palette.textSecondary)
        Text(
            text = value,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = valueColor,
        )
    }
}

private fun formatRelativeSync(timestampMs: Long): String {
    if (timestampMs <= 0L) return "—"
    val diffSec = ((System.currentTimeMillis() - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "${diffSec}s"
        diffSec < 3600 -> "${diffSec / 60}m"
        diffSec < 86_400 -> "${diffSec / 3600}h"
        else -> "${diffSec / 86_400}d"
    }
}
