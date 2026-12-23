package dev.valid7996.narcicgeteway.ui.tunnelbear

import dev.valid7996.narcicgeteway.data.config.ConfigRepository
import dev.valid7996.narcicgeteway.domain.config.OvpnConfig
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearBuiltInServers
import dev.valid7996.narcicgeteway.domain.tunnelbear.TunnelBearRuntime

internal sealed interface OvpnFileImportOutcome {
    data object NotOvpn : OvpnFileImportOutcome
    data class InspectFailed(val error: Throwable, val abort: Boolean) : OvpnFileImportOutcome
    data class PromptCredentials(val text: String, val name: String) : OvpnFileImportOutcome
    data class Imported(val profile: VpnProfile, val needsTunnelBearAuth: Boolean) : OvpnFileImportOutcome
    data class AddFailed(val error: Throwable) : OvpnFileImportOutcome
}

internal fun tryImportOvpnOrTunnelBearFile(
    repository: ConfigRepository,
    fileName: String,
    text: String,
): OvpnFileImportOutcome {
    val namedOvpn = OvpnConfig.isOvpnFileName(fileName)
    val cleanName = OvpnConfig.stripOvpnExtension(fileName)
    val inspectResult = runCatching {
        OvpnConfig.takeIf { namedOvpn || it.looksLikeOvpn(text) }?.inspect(text)
    }
    inspectResult.onFailure { err ->
        return OvpnFileImportOutcome.InspectFailed(error = err, abort = namedOvpn)
    }
    val ovpn = inspectResult.getOrNull() ?: return OvpnFileImportOutcome.NotOvpn
    val targetName = cleanName ?: ovpn.name
    val isTunnelBear = TunnelBearBuiltInServers.isTunnelBearHost(ovpn.host)

    if (ovpn.needsCredentials && !ovpn.hasInlineCredentials && !isTunnelBear) {
        return OvpnFileImportOutcome.PromptCredentials(text = text, name = targetName)
    }

    val added = repository.addOvpn(text, name = targetName).getOrElse { err ->
        return OvpnFileImportOutcome.AddFailed(err)
    }
    val needsTbAuth = isTunnelBear && !ovpn.hasInlineCredentials && !TunnelBearRuntime.hasUsableAccount()
    if (needsTbAuth) {
        TunnelBearRuntime.requestAuth(
            profileId = added.id,
            serverName = added.name,
            autoConnectAfterAuth = false,
            reason = trRuntime(
                en = "Profile added. Enter your TunnelBear email and password to connect.",
                fa = "پروفایل اضافه شد. برای اتصال، نام کاربری و رمز حساب TunnelBear را وارد کنید.",
                ar = "تمت إضافة الملف الشخصي. أدخل بريد TunnelBear وكلمة المرور للاتصال.",
                es = "Perfil añadido. Ingresa tu correo y contraseña de TunnelBear para conectar.",
                ru = "Профиль добавлен. Введите email и пароль TunnelBear для подключения.",
                zh = "配置已添加。请输入 TunnelBear 账号邮箱和密码以连接。",
            ),
        )
    }
    return OvpnFileImportOutcome.Imported(profile = added, needsTunnelBearAuth = needsTbAuth)
}
