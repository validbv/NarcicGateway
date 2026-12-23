package dev.valid7996.narcicgeteway.domain.tunnelbear

import dev.valid7996.narcicgeteway.domain.config.ProfileSource
import dev.valid7996.narcicgeteway.domain.config.SingBoxJson
import dev.valid7996.narcicgeteway.domain.config.VpnProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Curated built-in TunnelBear OpenVPN servers and root CA (from 47 official .ovpn profiles),
 * pre-converted into Narcic's canonical `sing-box` `openvpn-client` format so no external
 * OpenVPN 3 runtime is required.
 */
object TunnelBearBuiltInServers {
    const val SUBSCRIPTION_ID = "default-tunnelbear"
    const val SUBSCRIPTION_NAME = "TunnelBear"
    const val SIGNUP_URL = "https://www.tunnelbear.com/account/signup"
    const val ACCOUNT_URL = "https://www.tunnelbear.com/account"
    const val HOST_SUFFIX = ".lazerpenguin.com"
    const val TCP_PORT = 7011
    const val UDP_PORT = 443
    const val DATA_CIPHER = "AES-256-CBC"
    const val AUTH_DIGEST = "SHA256"

    val CA_CERT_LINES: List<String> = listOf(
        "-----BEGIN CERTIFICATE-----",
        "MIICPTCCAcOgAwIBAgIQfs/kxYEHK0ojKgXA1FrgFjAKBggqhkjOPQQDAjBgMQsw",
        "CQYDVQQGEwJDQTEUMBIGA1UECgwLTWNBZmVlLCBMTEMxDDAKBgNVBAsMA1ZQTjEt",
        "MCsGA1UEAwwkTWNBZmVlIE9wZW5WUE4gQ2VydGlmaWNhdGUgQXV0aG9yaXR5MB4X",
        "DTI0MDgwNjIwMzM0N1oXDTM0MDgwNjIxMzI0N1owYDELMAkGA1UEBhMCQ0ExFDAS",
        "BgNVBAoMC01jQWZlZSwgTExDMQwwCgYDVQQLDANWUE4xLTArBgNVBAMMJE1jQWZl",
        "ZSBPcGVuVlBOIENlcnRpZmljYXRlIEF1dGhvcml0eTB2MBAGByqGSM49AgEGBSuB",
        "BAAiA2IABNJps+fTiqQfpGzgpq9yAPM0rLzVZ1qscVxqag3ESsclEp/uk+HCAwK1",
        "EiLER8xXXweW9jVcYEHLuUkmBL+0FjocD5lI6zbrwaY8gWOz8vAP0fjolhXQgHfH",
        "TqrYC9unIqNCMEAwDwYDVR0TAQH/BAUwAwEB/zAdBgNVHQ4EFgQUwa+4wbD5vocC",
        "xKeVNouzvsSPLekwDgYDVR0PAQH/BAQDAgGGMAoGCCqGSM49BAMCA2gAMGUCMGIM",
        "dRbutNNzP8GIyGHKtPd+7CSOlpqeBOUBsGLkj4F1y7/yqv7hIchtTIZQymmthAIx",
        "APY7ZiCKYW7L0mLVgowDRSY95Qxrs9NjsyQxlqRdMKcQfrojIH8Dh931M5Sj7EqR",
        "eg==",
        "-----END CERTIFICATE-----",
    )

    val CA_CERT_PEM: String = CA_CERT_LINES.joinToString("\n")

    data class Location(
        val slug: String,
        val countryCode: String,
        val countryName: String,
        val host: String,
    )

    val LOCATIONS: List<Location> = listOf(
        Location("us-east", "US", "United States East", "us-east.lazerpenguin.com"),
        Location("us-central", "US", "United States Central", "us-central.lazerpenguin.com"),
        Location("us-west", "US", "United States West", "us-west.lazerpenguin.com"),
        Location("de", "DE", "Germany", "de.lazerpenguin.com"),
        Location("nl", "NL", "Netherlands", "nl.lazerpenguin.com"),
        Location("gb", "GB", "United Kingdom", "uk.lazerpenguin.com"),
        Location("ca", "CA", "Canada", "ca.lazerpenguin.com"),
        Location("fr", "FR", "France", "fr.lazerpenguin.com"),
        Location("ch", "CH", "Switzerland", "ch.lazerpenguin.com"),
        Location("se", "SE", "Sweden", "se.lazerpenguin.com"),
        Location("sg", "SG", "Singapore", "sg.lazerpenguin.com"),
        Location("jp", "JP", "Japan", "jp.lazerpenguin.com"),
        Location("ar", "AR", "Argentina", "ar.lazerpenguin.com"),
        Location("au", "AU", "Australia", "au.lazerpenguin.com"),
        Location("at", "AT", "Austria", "at.lazerpenguin.com"),
        Location("be", "BE", "Belgium", "be.lazerpenguin.com"),
        Location("br", "BR", "Brazil", "br.lazerpenguin.com"),
        Location("bg", "BG", "Bulgaria", "bg.lazerpenguin.com"),
        Location("cl", "CL", "Chile", "cl.lazerpenguin.com"),
        Location("co", "CO", "Colombia", "co.lazerpenguin.com"),
        Location("cy", "CY", "Cyprus", "cy.lazerpenguin.com"),
        Location("cz", "CZ", "Czech Republic", "cz.lazerpenguin.com"),
        Location("dk", "DK", "Denmark", "dk.lazerpenguin.com"),
        Location("fi", "FI", "Finland", "fi.lazerpenguin.com"),
        Location("gr", "GR", "Greece", "gr.lazerpenguin.com"),
        Location("hu", "HU", "Hungary", "hu.lazerpenguin.com"),
        Location("ie", "IE", "Ireland", "ie.lazerpenguin.com"),
        Location("it", "IT", "Italy", "it.lazerpenguin.com"),
        Location("ke", "KE", "Kenya", "ke.lazerpenguin.com"),
        Location("lv", "LV", "Latvia", "lv.lazerpenguin.com"),
        Location("lt", "LT", "Lithuania", "lt.lazerpenguin.com"),
        Location("my", "MY", "Malaysia", "my.lazerpenguin.com"),
        Location("mx", "MX", "Mexico", "mx.lazerpenguin.com"),
        Location("md", "MD", "Moldova", "md.lazerpenguin.com"),
        Location("nz", "NZ", "New Zealand", "nz.lazerpenguin.com"),
        Location("ng", "NG", "Nigeria", "ng.lazerpenguin.com"),
        Location("no", "NO", "Norway", "no.lazerpenguin.com"),
        Location("pe", "PE", "Peru", "pe.lazerpenguin.com"),
        Location("pl", "PL", "Poland", "pl.lazerpenguin.com"),
        Location("pt", "PT", "Portugal", "pt.lazerpenguin.com"),
        Location("ro", "RO", "Romania", "ro.lazerpenguin.com"),
        Location("rs", "RS", "Serbia", "rs.lazerpenguin.com"),
        Location("si", "SI", "Slovenia", "si.lazerpenguin.com"),
        Location("za", "ZA", "South Africa", "za.lazerpenguin.com"),
        Location("kr", "KR", "South Korea", "kr.lazerpenguin.com"),
        Location("es", "ES", "Spain", "es.lazerpenguin.com"),
        Location("tw", "TW", "Taiwan", "tw.lazerpenguin.com"),
    )

    private val prettyJson = Json { prettyPrint = true }

    fun profileIdFor(slug: String): String = "tunnelbear-$slug"

    fun isTunnelBearHost(host: String): Boolean {
        val clean = host.trim().trimEnd('.').lowercase()
        return clean.endsWith(HOST_SUFFIX)
    }

    fun countryCodeForHost(host: String): String? {
        val clean = host.trim().trimEnd('.').lowercase()
        if (!clean.endsWith(HOST_SUFFIX)) return null
        return LOCATIONS.firstOrNull { it.host.equals(clean, ignoreCase = true) }?.countryCode
    }

    fun isTunnelBearProfile(profile: VpnProfile): Boolean {
        val effective = profile.resolveUnsealed() ?: profile
        if (effective.id.startsWith("tunnelbear-") || effective.subscriptionId == SUBSCRIPTION_ID) return true
        if (isTunnelBearHost(effective.address)) return true
        val rawSingBox = (effective.source as? ProfileSource.SingBox)?.json
            ?: (effective.source as? ProfileSource.SingBoxConfig)?.json
            ?: return false
        return rawSingBox.contains(HOST_SUFFIX, ignoreCase = true)
    }

    fun toSingBoxFragment(
        location: Location,
        splitTcp: Boolean = true,
        username: String? = null,
        password: String? = null,
    ): String {
        val tag = "${location.countryName} · TunnelBear"
        val endpoint = buildJsonObject {
            put("type", SingBoxJson.OPENVPN_TYPE)
            put("tag", tag)
            put("domain_resolver", "dns-direct")
            put("server", location.host)
            put("server_port", if (splitTcp) TCP_PORT else UDP_PORT)
            put("network", if (splitTcp) "tcp" else "udp")
            putJsonObject("tls") {
                putJsonArray("certificate") {
                    CA_CERT_LINES.forEach { add(it) }
                }
                put("remote_certificate_tls", "server")
            }
            username?.takeIf { it.isNotBlank() }?.let { put("username", it) }
            password?.takeIf { it.isNotBlank() }?.let { put("password", it) }
            putJsonArray("data_ciphers") { add(DATA_CIPHER) }
            put("data_ciphers_fallback", DATA_CIPHER)
            put("auth", AUTH_DIGEST)
            put("allow_compression", "asym")
            put("renegotiate_disabled", true)
            put("redirect_gateway", true)
        }
        return prettyJson.encodeToString(
            JsonObject.serializer(),
            buildJsonObject { putJsonArray("endpoints") { add(endpoint) } },
        )
    }

    fun buildProfiles(
        addedAt: Long,
        subscriptionId: String = SUBSCRIPTION_ID,
        splitTcp: Boolean = true,
    ): List<VpnProfile> = LOCATIONS.mapNotNull { loc ->
        val fragment = toSingBoxFragment(loc, splitTcp = splitTcp)
        val server = SingBoxJson.servers(fragment).firstOrNull() ?: return@mapNotNull null
        VpnProfile.fromSingBox(
            server = server,
            id = profileIdFor(loc.slug),
            addedAt = addedAt,
            subscriptionId = subscriptionId,
            name = "${loc.countryName} · TunnelBear",
            countryCode = loc.countryCode.lowercase(),
        ).copy(
            transportLabel = "TunnelBear · OpenVPN",
        )
    }
}
