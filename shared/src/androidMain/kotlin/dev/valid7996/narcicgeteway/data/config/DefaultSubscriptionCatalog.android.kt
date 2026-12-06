package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.config.Subscription

internal actual object DefaultSubscriptionCatalog {
    actual val ENABLED: Boolean = false
    actual val ids: Set<String> = emptySet()
    actual val obsoleteIds: Set<String> = setOf(
        "default-surfshark-ikev2",
        "default-surfshark-ovpn-tcp",
        "default-surfshark-ovpn-udp",
        "default-surfshark-wireguard",
        "default-windscribe-ikev2",
        "default-windscribe-wg-443",
        "default-windscribe-wg-80",
        "default-windscribe-wg-53",
        "default-windscribe-wg-1194",
        "default-windscribe-wg-65142",
        "default-windscribe-ovpn-udp-443",
        "default-windscribe-ovpn-udp-80",
        "default-windscribe-ovpn-udp-53",
        "default-windscribe-ovpn-udp-1194",
        "default-windscribe-ovpn-udp-54783",
        "default-windscribe-ovpn-tcp-443",
        "default-windscribe-ovpn-tcp-80",
        "default-windscribe-ovpn-tcp-1194",
    )
    actual fun subscriptions(): List<Subscription> = emptyList()
}
