package dev.valid7996.narcicgeteway.data.config

import dev.valid7996.narcicgeteway.domain.config.Subscription

internal expect object DefaultSubscriptionCatalog {
    val ENABLED: Boolean
    val ids: Set<String>
    val obsoleteIds: Set<String>
    fun subscriptions(): List<Subscription>
}
