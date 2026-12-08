package dev.valid7996.narcicgeteway.ui.engines

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.i18n.tr
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.ui.theme.NaturalPalette
import kotlinx.coroutines.launch

@Composable
internal fun SubscriptionCodeDialog(
    repository: ConfigRepository,
    palette: NaturalPalette,
    onDismiss: () -> Unit,
    onToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val subscriptions by repository.subscriptions.collectAsStateWithLifecycle()
    val hasActiveCode = repository.hasRedeemedVaultSecret()
    val lockedSubCount = subscriptions.count { ConfigRepository.isVaultSubscription(it.id) }

    var codeInput by remember { mutableStateOf(repository.savedVaultSecret().orEmpty()) }
    var revealCode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = RoundedCornerShape(16.dp),
        containerColor = palette.cardSurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = EngineIcons.VpnKey,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = tr(
                        "Redeem subscription code",
                        "دریافت کد اشتراک",
                        "استرداد رمز الاشتراك",
                        "Canjear código de suscripción",
                        "Активировать код подписки",
                        "兑换订阅代码",
                    ),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = tr(
                        "Enter the subscription code to sync your subscriptions. Fetched items are locked and cannot be viewed or exported.",
                        "کد اشتراک را برای دریافت اشتراک‌ها وارد کنید. موارد دریافت‌شده به‌صورت قفل‌شده اضافه می‌شوند و قابل مشاهده یا خروجی گرفتن نیستند.",
                        "أدخل رمز الاشتراك لمزامنة اشتراكاتك. العناصر المستلمة تكون مقفلة ولا يمكن عرضها أو تصديرها.",
                        "Ingresa el código para sincronizar tus suscripciones. Los elementos recibidos quedan bloqueados y no se pueden ver ni exportar.",
                        "Введите код для загрузки подписок. Полученные профили заблокированы и недоступны для просмотра и экспорта.",
                        "输入订阅代码以同步订阅。获取的订阅将处于锁定状态，无法查看或导出。",
                    ),
                    fontSize = 13.sp,
                    color = palette.textSecondary,
                )

                if (hasActiveCode) {
                    Text(
                        text = tr(
                            "Active code ($lockedSubCount locked subscriptions)",
                            "کد فعال است ($lockedSubCount اشتراک قفل‌شده)",
                            "الرمز نشط ($lockedSubCount اشتراكات مقفلة)",
                            "Código activo ($lockedSubCount suscripciones bloqueadas)",
                            "Код активен ($lockedSubCount закрытых подписок)",
                            "代码已激活（$lockedSubCount 个锁定订阅）",
                        ),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accent,
                    )
                }

                OutlinedTextField(
                    value = codeInput,
                    onValueChange = {
                        codeInput = it
                        errorMessage = null
                    },
                    enabled = !busy,
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            tr(
                                "Subscription code",
                                "کد اشتراک",
                                "رمز الاشتراك",
                                "Código de suscripción",
                                "Код подписки",
                                "订阅代码",
                            ),
                        )
                    },
                    visualTransformation = if (revealCode) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    trailingIcon = {
                        TextButton(
                            onClick = { revealCode = !revealCode },
                            enabled = !busy,
                        ) {
                            Text(
                                text = if (revealCode) {
                                    tr("Hide", "مخفی", "إخفاء", "Ocultar", "Скрыть", "隐藏")
                                } else {
                                    tr("Show", "نمایش", "إظهار", "Mostrar", "Показать", "显示")
                                },
                                fontSize = 12.sp,
                                color = palette.accent,
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.hairline,
                        focusedLabelColor = palette.accent,
                        unfocusedLabelColor = palette.textSecondary,
                        cursorColor = palette.accent,
                    ),
                )

                val err = errorMessage
                if (!err.isNullOrBlank()) {
                    Text(
                        text = err,
                        fontSize = 12.sp,
                        color = palette.danger,
                    )
                }

                if (hasActiveCode) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            val removed = repository.clearVaultSecret(removeVaultSubscriptions = true)
                            codeInput = ""
                            errorMessage = null
                            onToast(
                                trRuntime(
                                    "Cleared active code ($removed subscriptions removed).",
                                    "کد فعال حذف شد ($removed اشتراک پاک شد).",
                                    "تمت إزالة الرمز النشط ($removed اشتراكات).",
                                    "Código eliminado ($removed suscripciones).",
                                    "Активный код удалён ($removed подписок).",
                                    "已清除有效代码（移除 $removed 个订阅）。",
                                ),
                            )
                            onDismiss()
                        },
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        Text(
                            text = tr(
                                "Clear active code",
                                "حذف کد فعال",
                                "إزالة الرمز النشط",
                                "Eliminar código activo",
                                "Удалить активный код",
                                "清除当前代码",
                            ),
                            color = palette.danger,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && codeInput.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = Color.White,
                ),
                onClick = {
                    if (busy) return@Button
                    busy = true
                    errorMessage = null
                    scope.launch {
                        repository.redeemVaultSecret(codeInput)
                            .onSuccess { count ->
                                busy = false
                                onToast(
                                    trRuntime(
                                        "Synced $count locked servers.",
                                        "$count سرور قفل‌شده دریافت شد.",
                                        "تمت مزامنة $count خادماً مقفلاً.",
                                        "Se sincronizaron $count servidores bloqueados.",
                                        "Синхронизировано серверов: $count.",
                                        "已同步 $count 个锁定服务器。",
                                    ),
                                )
                                onDismiss()
                            }
                            .onFailure {
                                busy = false
                                errorMessage = trRuntime(
                                    "Invalid code or unable to connect.",
                                    "کد اشتراک نامعتبر است یا ارتباط برقرار نشد.",
                                    "الرمز غير صالح أو تعذر الاتصال.",
                                    "Código no válido o sin conexión.",
                                    "Неверный код или ошибка соединения.",
                                    "代码无效或无法连接服务器。",
                                )
                            }
                    }
                },
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    tr("Redeem", "دریافت", "استرداد", "Canjear", "Получить", "兑换"),
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !busy,
                onClick = onDismiss,
            ) {
                Text(
                    text = tr("Cancel", "انصراف", "إلغاء", "Cancelar", "Отмена", "取消"),
                    color = palette.textSecondary,
                )
            }
        },
    )
}
