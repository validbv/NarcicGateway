package dev.valid7996.narcicgeteway.ui.urnetwork

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.urnetwork.UrnetworkRuntime
import dev.valid7996.narcicgeteway.ui.platform.LocalPlatform
import dev.valid7996.narcicgeteway.ui.servers.LocalUrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkActions
import dev.valid7996.narcicgeteway.ui.servers.UrnetworkUsageUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val URNETWORK_ACCENT = Color(0xFF0EA5E9)

@Composable
fun UrnetworkAuthDialogHost(
    onAuthCompleteAndConnect: () -> Unit,
) {
    val actions = LocalUrnetworkActions.current ?: return
    var activePrompt by remember { mutableStateOf<UrnetworkRuntime.AuthPromptRequest?>(null) }

    LaunchedEffect(Unit) {
        UrnetworkRuntime.authPrompts.collect { req ->
            activePrompt = req
        }
    }

    val prompt = activePrompt ?: return
    UrnetworkAuthDialog(
        prompt = prompt,
        actions = actions,
        onDismiss = { activePrompt = null },
        onAuthenticatedReady = {
            val shouldConnect = prompt.autoConnectAfterAuth
            activePrompt = null
            if (shouldConnect) onAuthCompleteAndConnect()
        },
    )
}

@Composable
private fun UrnetworkAuthDialog(
    prompt: UrnetworkRuntime.AuthPromptRequest,
    actions: UrnetworkActions,
    onDismiss: () -> Unit,
    onAuthenticatedReady: () -> Unit,
) {
    val platform = LocalPlatform.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val surfaceColor = if (isDark) Color(0xFF151822) else Color(0xFFFDFDFE)
    val cardColor = if (isDark) Color(0xFF1E2231) else Color(0xFFF2F4F8)

    var hasAccount by remember { mutableStateOf(actions.hasAccount()) }
    var accountName by remember { mutableStateOf(actions.accountName()) }
    var seed by remember { mutableStateOf(actions.seedPhrase()) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    var showSeed by remember { mutableStateOf(false) }
    var phrase by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var blocker by remember { mutableStateOf(actions.blockerEnabled()) }
    var usage by remember { mutableStateOf<UrnetworkUsageUi?>(null) }
    var errorMsg by remember { mutableStateOf(prompt.reason) }
    var infoMsg by remember { mutableStateOf<String?>(null) }
    var pendingAutoConnect by remember { mutableStateOf(false) }

    LaunchedEffect(hasAccount) {
        if (hasAccount) {
            usage = actions.usage()
        }
    }

    LaunchedEffect(pendingAutoConnect) {
        if (pendingAutoConnect) {
            delay(350)
            onAuthenticatedReady()
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = RoundedCornerShape(18.dp),
        containerColor = surfaceColor,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = if (hasAccount) {
                        tr("Manage URnetwork Account", "مدیریت حساب URnetwork", "إدارة حساب URnetwork", "Gestionar cuenta URnetwork", "Управление аккаунтом URnetwork", "管理 URnetwork 账户")
                    } else {
                        tr("Set Up URnetwork Account", "راه‌اندازی و ساخت حساب URnetwork", "إعداد وإنشاء حساب URnetwork", "Configurar cuenta URnetwork", "Настройка аккаунта URnetwork", "设置并创建 URnetwork 账户")
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = prompt.serverName,
                    style = MaterialTheme.typography.labelMedium,
                    color = URNETWORK_ACCENT,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!actions.isCoreAvailable()) {
                    Text(
                        text = tr(
                            "URnetwork core (liburnetwork.so) is missing from this build.",
                            "هسته URnetwork (liburnetwork.so) در این نسخه موجود نیست.",
                            "نواة URnetwork (liburnetwork.so) غير متوفرة في هذا الإصدار.",
                            "Falta el núcleo URnetwork (liburnetwork.so).",
                            "Ядро URnetwork (liburnetwork.so) отсутствует в этой сборке.",
                            "此版本缺少 URnetwork 核心 (liburnetwork.so)。",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFEF4444),
                    )
                    return@Column
                }

                errorMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFEF4444),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x1AEF4444))
                            .padding(10.dp),
                    )
                }
                infoMsg?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF10B981),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0x1A10B981))
                            .padding(10.dp),
                    )
                }

                if (!hasAccount) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(cardColor)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = tr(
                                "• URnetwork account is free (30 GB daily quota) with no email or password.",
                                "• حساب URnetwork رایگان است (۳۰ گیگ سهمیه روزانه) و بدون ایمیل و رمز ساخته می‌شود.",
                                "• حساب URnetwork مجاني (حصة يومية 30 GB) دون بريد أو كلمة مرور.",
                                "• La cuenta URnetwork es gratuita (30 GB diarios) sin correo ni contraseña.",
                                "• Аккаунт URnetwork бесплатный (30 ГБ в день) без почты и пароля.",
                                "• URnetwork 账户免费（每日 30 GB 配额），无需邮箱或密码。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = tr(
                                "• Traffic routes via network providers; use HTTPS for sensitive actions.",
                                "• ترافیک از دستگاه ارائه‌دهندگان شبکه عبور می‌کند؛ برای کارهای حساس از HTTPS استفاده کنید.",
                                "• يمر الاتصال عبر مزوّدي الشبكة؛ استخدم HTTPS للمهام الحساسة.",
                                "• El tráfico pasa por proveedores de la red; usa HTTPS para datos sensibles.",
                                "• Трафик идёт через провайдеров сети; используйте HTTPS для важных действий.",
                                "• 流量通过网络提供方节点转发；敏感操作请使用 HTTPS。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = tr(
                                "• After creation, you receive a recovery phrase — keep it safe to restore later.",
                                "• پس از ساخت، یک عبارت بازیابی دریافت می‌کنید که تنها راه بازیابی حساب است.",
                                "• بعد الإنشاء ستحصل على عبارة استرداد وهي الطريقة الوحيدة لاسترجاع الحساب.",
                                "• Tras crearla recibirás una frase de recuperación para restaurar tu cuenta.",
                                "• После создания вы получите фразу восстановления — единственный способ вернуть аккаунт.",
                                "• 创建后会获得一组恢复助记词，是恢复账户的唯一方式。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = tr("Terms (ur.io/terms)", "قوانین (ur.io/terms)", "الشروط (ur.io/terms)", "Términos (ur.io/terms)", "Условия (ur.io/terms)", "条款 (ur.io/terms)"),
                                color = URNETWORK_ACCENT,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { platform.openUri("https://ur.io/terms") },
                            )
                            Text(
                                text = tr("Privacy (ur.io/privacy)", "حریم خصوصی (ur.io/privacy)", "الخصوصية (ur.io/privacy)", "Privacidad (ur.io/privacy)", "Приватность (ur.io/privacy)", "隐私 (ur.io/privacy)"),
                                color = URNETWORK_ACCENT,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable { platform.openUri("https://ur.io/privacy") },
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !busy) { acceptedTerms = !acceptedTerms; errorMsg = null }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = acceptedTerms,
                            onCheckedChange = { if (!busy) { acceptedTerms = it; errorMsg = null } },
                        )
                        Text(
                            text = tr(
                                "I accept URnetwork's Terms of Use and Privacy Policy",
                                "قوانین استفاده و حریم خصوصی URnetwork را می‌پذیرم",
                                "أوافق على شروط الاستخدام وسياسة الخصوصية لـ URnetwork",
                                "Acepto los Términos y la Política de privacidad de URnetwork",
                                "Я принимаю Условия использования и Политику URnetwork",
                                "我同意 URnetwork 的使用条款与隐私政策",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Button(
                        onClick = {
                            if (busy || !acceptedTerms) return@Button
                            busy = true
                            errorMsg = null
                            scope.launch {
                                val err = actions.createAccount()
                                if (err == null) {
                                    hasAccount = true
                                    accountName = actions.accountName()
                                    seed = actions.seedPhrase()
                                    UrnetworkRuntime.setHasAccount(true)
                                    infoMsg = trRuntime("Account created", "حساب ساخته شد", "تم إنشاء الحساب", "Cuenta creada", "Аккаунт создан", "账户已创建") +
                                        if (prompt.autoConnectAfterAuth) trRuntime(" — connecting…", " — در حال اتصال…", " — جارٍ الاتصال…", " — conectando…", " — подключение…", " — 正在连接…") else ""
                                    // Refresh live countries asynchronously after onboarding.
                                    launch { runCatching { actions.syncServers() } }
                                    if (prompt.autoConnectAfterAuth) pendingAutoConnect = true
                                } else {
                                    errorMsg = err
                                }
                                busy = false
                            }
                        },
                        enabled = acceptedTerms && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = URNETWORK_ACCENT),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy && !showRestore) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White,
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        Text(tr("Create Account & Connect", "ساخت حساب کاربری و اتصال", "إنشاء حساب والاتصال", "Crear cuenta y conectar", "Создать аккаунт и подключиться", "创建账户并连接"), fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(cardColor)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = tr("Active Account", "حساب فعال", "حساب نشط", "Cuenta activa", "Активный аккаунт", "已激活账户") +
                                (accountName?.let { " — $it" }.orEmpty()),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        usage?.let { u ->
                            LinearProgressIndicator(progress = { u.fraction }, modifier = Modifier.fillMaxWidth())
                            val usedStr = formatUrnetworkBytes(u.used)
                            val totalStr = formatUrnetworkBytes(u.total)
                            val remStr = formatUrnetworkBytes(u.remaining)
                            Text(
                                text = tr(
                                    "Today's usage: $usedStr / $totalStr ($remStr left)",
                                    "مصرف امروز: $usedStr از $totalStr (باقی‌مانده: $remStr)",
                                    "استهلاك اليوم: $usedStr من $totalStr (المتبقي: $remStr)",
                                    "Uso de hoy: $usedStr de $totalStr (queda: $remStr)",
                                    "Сегодня: $usedStr из $totalStr (осталось: $remStr)",
                                    "今日用量: $usedStr / $totalStr (剩余: $remStr)",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tr("Ad & tracker blocker", "مسدودکنندهٔ تبلیغات و ردیاب", "حظر الإعلانات والمتتبعات", "Bloqueador de anuncios y rastreadores", "Блокировщик рекламы и трекеров", "广告与追踪器拦截"), style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = blocker,
                                onCheckedChange = {
                                    blocker = it
                                    actions.setBlocker(it)
                                },
                            )
                        }
                        if (showSeed) {
                            Text(
                                text = seed ?: tr("Recovery phrase not saved on device.", "عبارت بازیابی ذخیره نشده است.", "عبارة الاسترداد غير محفوظة.", "Frase de recuperación no guardada.", "Фраза восстановления не сохранена.", "未保存恢复助记词。"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            seed?.let { s ->
                                OutlinedButton(
                                    onClick = {
                                        platform.copyToClipboard(s)
                                        platform.toast(trRuntime("Recovery phrase copied", "عبارت بازیابی کپی شد", "تم نسخ عبارة الاسترداد", "Frase copiada", "Фраза скопирована", "已复制恢复助记词"))
                                    },
                                ) { Text(tr("Copy recovery phrase", "کپی عبارت بازیابی", "نسخ عبارة الاسترداد", "Copiar frase", "Скопировать фразу", "复制助记词")) }
                            }
                        } else {
                            OutlinedButton(onClick = { showSeed = true }) { Text(tr("Show recovery phrase", "نمایش عبارت بازیابی", "عرض عبارة الاسترداد", "Mostrar frase", "Показать фразу", "显示恢复助记词")) }
                        }
                        OutlinedButton(
                            onClick = {
                                if (busy) return@OutlinedButton
                                busy = true
                                scope.launch {
                                    val count = actions.syncServers()
                                    infoMsg = if (count > 0) {
                                        trRuntime("$count countries updated in server list.", "$count کشور در لیست سرورها به‌روزرسانی شد.", "تم تحديث $count دولة في قائمة الخوادم.", "$count países actualizados en la lista.", "Обновлено стран в списке: $count.", "已更新 $count 个国家节点。")
                                    } else {
                                        trRuntime("Country list refresh returned no updates.", "به‌روزرسانی لیست کشورها انجام نشد.", "لم يتم تحديث قائمة الدول.", "No se actualizó la lista de países.", "Не удалось обновить список стран.", "国家列表刷新未完成。")
                                    }
                                    busy = false
                                }
                            },
                            enabled = !busy,
                        ) { Text(tr("Refresh country list", "به‌روزرسانی لیست کشورها", "تحديث قائمة الدول", "Actualizar países", "Обновить список стран", "刷新国家列表")) }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardColor)
                        .clickable(enabled = !busy) { showRestore = !showRestore }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showRestore) {
                            tr("Hide recovery phrase sign-in", "بستن ورود با عبارت بازیابی", "إغلاق الدخول بعبارة الاسترداد", "Ocultar acceso con frase", "Скрыть вход по фразе", "收起助记词登录")
                        } else {
                            tr("Sign in with existing recovery phrase", "ورود با عبارت بازیابی حساب قبلی", "الدخول بعبارة استرداد سابقة", "Entrar con frase de recuperación", "Войти по фразе восстановления", "使用已有恢复助记词登录")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(if (showRestore) "▲" else "▼", fontSize = 12.sp)
                }

                if (showRestore) {
                    OutlinedTextField(
                        value = phrase,
                        onValueChange = { phrase = it },
                        label = { Text(tr("Recovery phrase", "عبارت بازیابی", "عبارة الاسترداد", "Frase de recuperación", "Фраза восстановления", "恢复助记词")) },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (busy || phrase.isBlank()) return@Button
                            busy = true
                            errorMsg = null
                            scope.launch {
                                val err = actions.restoreAccount(phrase)
                                if (err == null) {
                                    hasAccount = true
                                    accountName = actions.accountName()
                                    seed = actions.seedPhrase()
                                    UrnetworkRuntime.setHasAccount(true)
                                    showRestore = false
                                    infoMsg = trRuntime("Signed in with recovery phrase.", "ورود با عبارت بازیابی انجام شد.", "تم تسجيل الدخول بعبارة الاسترداد.", "Sesión iniciada con la frase.", "Вход по фразе выполнен.", "已通过恢复助记词登录。")
                                    launch { runCatching { actions.syncServers() } }
                                    if (prompt.autoConnectAfterAuth) pendingAutoConnect = true
                                } else {
                                    errorMsg = err
                                }
                                busy = false
                            }
                        },
                        enabled = !busy && phrase.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(tr("Verify & Sign In", "تأیید و ورود", "تأكيد ودخول", "Verificar y entrar", "Подтвердить и войти", "验证并登录")) }
                }

                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { if (!busy) onDismiss() }) {
                Text(tr("Close", "بستن", "إغلاق", "Cerrar", "Закрыть", "关闭"))
            }
        },
    )
}

internal fun formatUrnetworkBytes(bytes: Long): String {
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) {
        val tenths = (gb * 10.0).roundToInt()
        return trRuntime(
            "${tenths / 10}.${tenths % 10} GB",
            "${tenths / 10}.${tenths % 10} گیگ",
            "${tenths / 10}.${tenths % 10} غيغابايت",
            "${tenths / 10}.${tenths % 10} GB",
            "${tenths / 10}.${tenths % 10} ГБ",
            "${tenths / 10}.${tenths % 10} GB",
        )
    }
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    if (mb >= 1.0) {
        return trRuntime("${mb.roundToInt()} MB", "${mb.roundToInt()} مگ", "${mb.roundToInt()} ميغابايت", "${mb.roundToInt()} MB", "${mb.roundToInt()} МБ", "${mb.roundToInt()} MB")
    }
    return trRuntime("$bytes B", "$bytes بایت", "$bytes بايت", "$bytes B", "$bytes Б", "$bytes B")
}
