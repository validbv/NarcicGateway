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
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.proton.ProtonRuntime
import dev.valid7996.narcicgeteway.domain.proton.ProtonTransportMode
import dev.valid7996.narcicgeteway.ui.chain.CarrierChainCard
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
                            text = tr(
                                en = "Proton VPN Account · Stealth TLS",
                                fa = "حساب Proton VPN · Stealth TLS",
                                ar = "حساب Proton VPN · Stealth TLS",
                                es = "Cuenta Proton VPN · Stealth TLS",
                                ru = "Аккаунт Proton VPN · Stealth TLS",
                                zh = "Proton VPN 账户 · Stealth TLS",
                            ),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                        )
                        Text(
                            text = if (protonServers.isNotEmpty()) {
                                tr(
                                    en = "${protonServers.size} servers ready ($aliveCount healthy ping)",
                                    fa = "${protonServers.size} سرور آماده ($aliveCount پینگ سالم)",
                                    ar = "${protonServers.size} خوادم جاهزة ($aliveCount استجابة سليمة)",
                                    es = "${protonServers.size} servidores listos ($aliveCount ping saludable)",
                                    ru = "${protonServers.size} серверов готово ($aliveCount с хорошим пингом)",
                                    zh = "${protonServers.size} 台服务器就绪（$aliveCount 台延迟正常）",
                                )
                            } else {
                                tr(
                                    en = "Sign in to Proton or import a .conf file to load free servers",
                                    fa = "برای دریافت سرورهای رایگان وارد حساب Proton شوید یا فایل .conf وارد کنید",
                                    ar = "سجّل الدخول إلى Proton أو استورد ملف .conf للحصول على الخوادم المجانية",
                                    es = "Inicia sesión en Proton o importa un archivo .conf para obtener servidores gratuitos",
                                    ru = "Войдите в Proton или импортируйте файл .conf для бесплатных серверов",
                                    zh = "登录 Proton 或导入 .conf 文件以获取免费服务器",
                                )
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
                        text = tr(
                            en = "WireGuard / Stealth transport mode:",
                            fa = "حالت انتقال WireGuard / Stealth:",
                            ar = "وضع نقل WireGuard / Stealth:",
                            es = "Modo de transporte WireGuard / Stealth:",
                            ru = "Режим транспорта WireGuard / Stealth:",
                            zh = "WireGuard / Stealth 传输模式：",
                        ),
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
                            Text(tr("Sign in to Proton in app", "ورود به Proton در برنامه", "تسجيل الدخول إلى Proton", "Iniciar sesión en Proton", "Войти в Proton", "应用内登录 Proton"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = { platform.openUri(ProtonBuiltInServers.SIGN_IN_URL) },
                            colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.2f),
                        ) {
                            Text(tr("Get .conf from Proton", "دریافت .conf از Proton", "جلب .conf من Proton", "Obtener .conf de Proton", "Получить .conf из Proton", "从 Proton 获取 .conf"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = { showManualImport = !showManualImport },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (showManualImport) {
                                tr("Close panel", "بستن پنل", "إغلاق اللوحة", "Cerrar panel", "Закрыть панель", "关闭面板")
                            } else {
                                tr("Import .conf / Cookie", "واردکردن .conf / کوکی", "استيراد .conf / Cookie", "Importar .conf / Cookie", "Импорт .conf / Cookie", "导入 .conf / Cookie")
                            },
                            fontSize = 11.5.sp,
                        )
                    }
                }

                // Credentialless guest mode: free (Tier 0) servers, no account.
                Button(
                    enabled = !syncing,
                    onClick = {
                        // Durable scope in ProtonRuntime: leaving this panel
                        // must not kill the sync (device-proven failure).
                        val started = ProtonRuntime.launchGuestSync { result ->
                            result.onSuccess { out ->
                                runCatching { scope.launch(Dispatchers.Main) { platform.toast(out.messageFa) } }
                            }.onFailure { err ->
                                runCatching {
                                    scope.launch(Dispatchers.Main) {
                                        platform.toast(err.message ?: trRuntime("Failed to sync Proton guest servers", "خطا در دریافت سرورهای مهمان Proton", "فشل جلب خوادم ضيف Proton", "Error al obtener servidores de invitado Proton", "Ошибка получения гостевых серверов Proton", "获取 Proton 访客服务器失败"))
                                    }
                                }
                            }
                        }
                        if (!started && !syncing) {
                            platform.toast(trRuntime("Proton sync module not ready", "ماژول همگام‌سازی Proton آماده نیست", "وحدة مزامنة Proton غير جاهزة", "El módulo de Proton no está listo", "Модуль Proton не готов", "Proton 同步模块未就绪"))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PROTON_ACCENT, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (syncing) {
                            tr("Loading free servers…", "در حال دریافت سرورهای رایگان…", "جارٍ جلب الخوادم المجانية…", "Cargando servidores gratuitos…", "Загрузка бесплатных серверов…", "正在加载免费服务器…")
                        } else if (settings.guestMode) {
                            tr("Refresh Proton guest servers", "به‌روزرسانی سرورهای مهمان Proton", "تحديث خوادم ضيف Proton", "Actualizar servidores de invitado Proton", "Обновить гостевые серверы Proton", "刷新 Proton 访客服务器")
                        } else {
                            tr("Continue as guest", "ادامه به‌عنوان مهمان", "المتابعة كضيف", "Continuar como invitado", "Продолжить как гость", "以访客身份继续")
                        },
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = tr(
                        en = "Guest mode loads Proton's free servers without an account; pick any of them in the server list.",
                        fa = "حالت مهمان سرورهای رایگان Proton را بدون حساب می‌گیرد؛ هرکدام را از فهرست سرورها انتخاب کنید.",
                        ar = "وضع الضيف يجلب خوادم Proton المجانية دون حساب؛ اختر أيّاً منها من قائمة الخوادم.",
                        es = "El modo invitado carga los servidores gratuitos de Proton sin cuenta; elige cualquiera en la lista.",
                        ru = "Гостевой режим загружает бесплатные серверы Proton без аккаунта; выберите любой в списке серверов.",
                        zh = "访客模式无需账户即可加载 Proton 免费服务器；在服务器列表中任选其一。",
                    ),
                    fontSize = 11.5.sp,
                    color = palette.textSecondary,
                )

                if (protonServers.isNotEmpty() || settings.accountKey != null || settings.guestMode) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                ProtonRuntime.signOutAction?.invoke()
                                    ?: repository.clearProtonServers()
                                platform.toast(
                                    trRuntime(
                                        en = "Proton servers and session key cleared",
                                        fa = "سرورهای و کلید نشست Proton پاک شدند",
                                        ar = "تم مسح خوادم ومفتاح جلسة Proton",
                                        es = "Servidores y clave de sesión de Proton borrados",
                                        ru = "Серверы и ключ сессии Proton очищены",
                                        zh = "已清除 Proton 服务器与会话密钥",
                                    ),
                                )
                            },
                        ) {
                            Text(
                                tr(
                                    en = "Sign out & clear Proton account",
                                    fa = "خروج و پاک‌سازی حساب Proton",
                                    ar = "تسجيل الخروج ومسح حساب Proton",
                                    es = "Cerrar sesión y borrar cuenta Proton",
                                    ru = "Выйти и очистить аккаунт Proton",
                                    zh = "退出并清除 Proton 账户",
                                ),
                                fontSize = 12.sp,
                                color = Color(0xFFEF4444),
                            )
                        }
                    }
                }
            }
        }

        val chainCarriers = remember(profiles) {
            profiles.filter { !it.isLocked && (it.isAether || it.isNarcissus) }
        }
        if (!platform.isComputer) {
            CarrierChainCard(
                settings = settings.chain,
                carriers = chainCarriers,
                accent = PROTON_ACCENT,
                cardColor = cardColor,
                exitLabel = "Proton",
                note = tr(
                    en = "In chain mode Proton connects with Stealth TLS inside the carrier; direct UDP lanes are skipped.",
                    fa = "در حالت زنجیره، پروتون با Stealth TLS از داخل حامل عبور می‌کند و مسیر مستقیم UDP استفاده نمی‌شود.",
                    ar = "في وضع السلسلة يتصل Proton عبر Stealth TLS داخل الناقل، وتُتجاهل مسارات UDP المباشرة.",
                    es = "En modo cadena, Proton conecta con Stealth TLS dentro del portador; se omiten las rutas UDP directas.",
                    ru = "В режиме цепочки Proton подключается через Stealth TLS внутри носителя; прямые UDP-маршруты пропускаются.",
                    zh = "链模式下 Proton 通过载体内的 Stealth TLS 连接，跳过直连 UDP 路径。",
                ),
                onChange = { next -> ProtonRuntime.updateSettings { it.copy(chain = next) } },
            )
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
                        text = tr(
                            en = "Manual WireGuard .conf or Proton session cookie import",
                            fa = "ورود دستی فایل .conf وایرگارد یا کوکی نشست Proton",
                            ar = "استيراد يدوي لملف .conf أو ملف تعريف ارتباط جلسة Proton",
                            es = "Importación manual de .conf WireGuard o cookie de Proton",
                            ru = "Ручной импорт .conf WireGuard или cookie сессии Proton",
                            zh = "手动导入 WireGuard .conf 或 Proton 会话 Cookie",
                        ),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                    )
                    OutlinedTextField(
                        value = confOrCookieInput,
                        onValueChange = { confOrCookieInput = it },
                        placeholder = {
                            Text(
                                tr(
                                    en = "[Interface] PrivateKey=... or Cookie containing AUTH-...",
                                    fa = "[Interface] PrivateKey=... یا رشته Cookie شامل AUTH-...",
                                    ar = "[Interface] PrivateKey=... أو نص Cookie يحتوي AUTH-...",
                                    es = "[Interface] PrivateKey=... o Cookie con AUTH-...",
                                    ru = "[Interface] PrivateKey=... или строка Cookie с AUTH-...",
                                    zh = "[Interface] PrivateKey=... 或包含 AUTH-... 的 Cookie 字符串",
                                ),
                                fontSize = 11.5.sp,
                            )
                        },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (confOrCookieInput.contains("AUTH-") && !confOrCookieInput.contains("[Interface]")) {
                        OutlinedTextField(
                            value = uidInput,
                            onValueChange = { uidInput = it },
                            label = {
                                Text(
                                    tr(
                                        en = "x-pm-uid (optional; auto-detected from AUTH-*)",
                                        fa = "x-pm-uid (اختیاری؛ خودکار از AUTH-* خوانده می‌شود)",
                                        ar = "x-pm-uid (اختياري؛ يُستخرج تلقائياً من AUTH-*)",
                                        es = "x-pm-uid (opcional; autodetectado desde AUTH-*)",
                                        ru = "x-pm-uid (необяз.; определяется из AUTH-*)",
                                        zh = "x-pm-uid（可选；自动从 AUTH-* 解析）",
                                    ),
                                    fontSize = 11.5.sp,
                                )
                            },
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
                                if (clip.isBlank()) {
                                    platform.toast(trRuntime("Clipboard is empty", "کلیپ‌بورد خالی است", "الحافظة فارغة", "El portapapeles está vacío", "Буфер обмена пуст", "剪贴板为空"))
                                } else confOrCookieInput = clip
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(tr("Paste from clipboard", "چسباندن از کلیپ‌بورد", "لصق من الحافظة", "Pegar del portapapeles", "Вставить", "从剪贴板粘贴"), fontSize = 12.sp)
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
                                                    ?: throw IllegalArgumentException(
                                                        trRuntime("Invalid .conf file", "فایل .conf معتبر نیست", "ملف .conf غير صالح", "Archivo .conf no válido", "Недопустимый .conf файл", "无效的 .conf 文件"),
                                                    )
                                                repository.upsertProtonServers(listOf(p))
                                                p
                                            }
                                            withContext(Dispatchers.Main) {
                                                res.onSuccess {
                                                    confOrCookieInput = ""
                                                    platform.toast(
                                                        trRuntime(
                                                            en = "Profile ${it.logicalName} added",
                                                            fa = "پروفایل ${it.logicalName} اضافه شد",
                                                            ar = "تمت إضافة ملف ${it.logicalName}",
                                                            es = "Perfil ${it.logicalName} añadido",
                                                            ru = "Профиль ${it.logicalName} добавлен",
                                                            zh = "已添加配置文件 ${it.logicalName}",
                                                        ),
                                                    )
                                                }.onFailure { err ->
                                                    platform.toast(
                                                        err.message ?: trRuntime("Failed to parse .conf", "خطا در خواندن فایل .conf", "فشل قراءة ملف .conf", "Error al leer el .conf", "Ошибка чтения .conf", "读取 .conf 失败"),
                                                    )
                                                }
                                            }
                                        } else {
                                            val take = ProtonRuntime.takeFromCookiesAction
                                            if (take == null) {
                                                withContext(Dispatchers.Main) {
                                                    platform.toast(trRuntime("Proton sync module not ready", "ماژول همگام‌سازی Proton آماده نیست", "وحدة مزامنة Proton غير جاهزة", "El módulo de Proton no está listo", "Модуль Proton не готов", "Proton 同步模块未就绪"))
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
                                                        platform.toast(err.message ?: trRuntime("Failed to sync Proton servers", "خطا در دریافت سرورهای Proton", "فشل جلب خوادم Proton", "Error al obtener servidores de Proton", "Ошибка получения серверов Proton", "获取 Proton 服务器失败"))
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
                            Text(
                                if (busyImport) tr("Processing…", "در حال پردازش…", "جارٍ المعالجة…", "Procesando…", "Обработка…", "正在处理…")
                                else tr("Import & Sync", "ثبت و همگام‌سازی", "حفظ ومزامنة", "Importar y sincronizar", "Импорт и синхр.", "导入并同步"),
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}
