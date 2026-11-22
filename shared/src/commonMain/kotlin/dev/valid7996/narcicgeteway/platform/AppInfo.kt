package dev.valid7996.narcicgeteway.platform

import kotlin.concurrent.Volatile
import kotlin.random.Random

object AppInfo {
    @Volatile
    var versionName: String = "4.1.13"

    val userAgent: String get() = "NarcissusGateway/$versionName"
}

object DeviceIdentity {
    @Volatile
    var id: String = ""
}

internal fun newId(): String = buildString {
    val hex = "0123456789abcdef"
    repeat(32) { append(hex[Random.nextInt(16)]) }
}
