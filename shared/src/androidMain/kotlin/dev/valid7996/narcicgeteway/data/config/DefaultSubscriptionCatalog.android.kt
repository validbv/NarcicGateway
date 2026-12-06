package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.config.Subscription
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal actual object DefaultSubscriptionCatalog {
    actual val ENABLED: Boolean = false
    actual val ids: Set<String> = emptySet()

    // Decoded at runtime so -clean APKs never embed retired catalog ID literals in DEX.
    @OptIn(ExperimentalEncodingApi::class)
    actual val obsoleteIds: Set<String> by lazy {
        Base64.decode(OBSOLETE_IDS_B64)
            .decodeToString()
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private const val OBSOLETE_IDS_B64 =
        "ZGVmYXVsdC1zdXJmc2hhcmstaWtldjIKZGVmYXVsdC1zdXJmc2hhcmstb3Zwbi10Y3AKZGVmYXVsdC1zdXJmc2hhcmstb3Zwbi11ZHAK" +
            "ZGVmYXVsdC1zdXJmc2hhcmstd2lyZWd1YXJkCmRlZmF1bHQtd2luZHNjcmliZS1pa2V2MgpkZWZhdWx0LXdpbmRzY3JpYmUtd2ct" +
            "NDQzCmRlZmF1bHQtd2luZHNjcmliZS13Zy04MApkZWZhdWx0LXdpbmRzY3JpYmUtd2ctNTMKZGVmYXVsdC13aW5kc2NyaWJlLXdn" +
            "LTExOTQKZGVmYXVsdC13aW5kc2NyaWJlLXdnLTY1MTQyCmRlZmF1bHQtd2luZHNjcmliZS1vdnBuLXVkcC00NDMKZGVmYXVsdC13" +
            "aW5kc2NyaWJlLW92cG4tdWRwLTgwCmRlZmF1bHQtd2luZHNjcmliZS1vdnBuLXVkcC01MwpkZWZhdWx0LXdpbmRzY3JpYmUtb3Zw" +
            "bi11ZHAtMTE5NApkZWZhdWx0LXdpbmRzY3JpYmUtb3Zwbi11ZHAtNTQ3ODMKZGVmYXVsdC13aW5kc2NyaWJlLW92cG4tdGNwLTQ0" +
            "MwpkZWZhdWx0LXdpbmRzY3JpYmUtb3Zwbi10Y3AtODAKZGVmYXVsdC13aW5kc2NyaWJlLW92cG4tdGNwLTExOTQ="

    actual fun subscriptions(): List<Subscription> = emptyList()
}
