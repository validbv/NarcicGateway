package dev.valid7996.narcicgeteway.domain.cloud

import dev.valid7996.narcicgeteway.core.VpnManager
import dev.valid7996.narcicgeteway.domain.i18n.trRuntime
import dev.valid7996.narcicgeteway.domain.model.ConnectionState
import dev.valid7996.narcicgeteway.platform.httpJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * Verifies Cloudflare API credentials (API Token or Global API Key + Email) and manages saved accounts.
 * Routes via the active tunnel SOCKS port when a tunnel is connected so censored lines reach Cloudflare API.
 */
class JvmCloudActions(
    private val socksPortProvider: () -> Int?,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun installHooks() {
        CloudRuntime.verifyAndSaveAction = { token, email, label ->
            verifyAndSave(token = token, email = email, customLabel = label)
        }
    }

    suspend fun verifyAndSave(
        token: String,
        email: String,
        customLabel: String? = null,
    ): Result<CloudAccount> = runCatching {
        val cleanToken = token.trim()
        val cleanEmail = email.trim()
        require(cleanToken.isNotBlank()) {
            trRuntime(
                en = "Enter Cloudflare API token or key",
                fa = "توکن یا کلید API کلادفلر را وارد کنید",
                ar = "أدخل رمز Cloudflare API أو المفتاح",
                es = "Ingresa el token o clave API de Cloudflare",
                ru = "Введите API-токен или ключ Cloudflare",
                zh = "请输入 Cloudflare API Token 或密钥",
            )
        }

        val socksPort = activeProxyPort()
        val schemesToTry = if (cleanEmail.isBlank()) {
            listOf("bearer")
        } else if (CloudAuth.isGlobalKey(cleanToken, cleanEmail)) {
            listOf("global", "bearer")
        } else {
            listOf("bearer", "global")
        }

        var workingScheme: String? = null
        var firstAccountId = ""
        var firstAccountName = ""
        var lastErr: Throwable? = null

        for (scheme in schemesToTry) {
            val headers = CloudAuth.authHeaders(cleanToken, cleanEmail, scheme)
            val reply = runCatching {
                httpJson(
                    method = "GET",
                    url = "$CF_API/accounts?per_page=20",
                    headers = headers,
                    body = null,
                    socksPort = socksPort,
                )
            }
            if (reply.isSuccess) {
                val obj = runCatching { json.parseToJsonElement(reply.getOrThrow().body).jsonObject }.getOrNull()
                val ok = obj?.get("success")?.jsonPrimitive?.content == "true"
                val first = (obj?.get("result") as? JsonArray)?.firstOrNull()?.jsonObject
                if (ok && first != null) {
                    workingScheme = scheme
                    firstAccountId = first["id"]?.jsonPrimitive?.content.orEmpty()
                    firstAccountName = first["name"]?.jsonPrimitive?.content.orEmpty()
                    break
                }
            } else {
                lastErr = reply.exceptionOrNull()
            }
        }

        if (workingScheme == null || firstAccountId.isBlank()) {
            throw IllegalStateException(
                lastErr?.message?.let {
                    trRuntime(
                        en = "Cloudflare authentication failed: $it",
                        fa = "احراز هویت Cloudflare ناموفق بود: $it",
                        ar = "فشلت مصادقة Cloudflare: $it",
                        es = "Falló la autenticación de Cloudflare: $it",
                        ru = "Ошибка аутентификации Cloudflare: $it",
                        zh = "Cloudflare 认证失败：$it",
                    )
                } ?: trRuntime(
                    en = "Cloudflare account or permissions not verified; check token or email",
                    fa = "حساب Cloudflare یا دسترسی آن تایید نشد؛ توکن یا ایمیل را بررسی کنید",
                    ar = "تعذر التحقق من حساب Cloudflare أو صلاحياته؛ راجع الرمز أو البريد",
                    es = "No se pudo verificar la cuenta de Cloudflare o sus permisos; revisa el token o correo",
                    ru = "Не удалось подтвердить аккаунт Cloudflare или права доступа; проверьте токен или email",
                    zh = "未能验证 Cloudflare 账号或权限；请检查 Token 或邮箱",
                ),
            )
        }

        val workersSub = runCatching {
            val res = httpJson(
                method = "GET",
                url = "$CF_API/accounts/$firstAccountId/workers/subdomain",
                headers = CloudAuth.authHeaders(cleanToken, cleanEmail, workingScheme),
                body = null,
                socksPort = socksPort,
            )
            val o = json.parseToJsonElement(res.body).jsonObject
            (o["result"] as? JsonObject)?.get("subdomain")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
        }.getOrNull()

        val saved = CloudAccount(
            id = UUID.randomUUID().toString().replace("-", "").take(12),
            name = customLabel?.trim()?.takeIf { it.isNotBlank() }
                ?: firstAccountName.ifBlank { cleanEmail.ifBlank { "Cloudflare" } },
            email = cleanEmail,
            token = cleanToken,
            accountId = firstAccountId,
            authScheme = workingScheme,
            workersSubdomain = workersSub,
            addedAt = System.currentTimeMillis(),
        )
        CloudRuntime.upsertAccount(saved)
        saved
    }

    private fun activeProxyPort(): Int? =
        if (VpnManager.deviceVpnActive() || VpnManager.status.value.state == ConnectionState.Connected) {
            socksPortProvider()
        } else {
            null
        }

    companion object {
        private const val CF_API = "https://api.cloudflare.com/client/v4"
    }
}
