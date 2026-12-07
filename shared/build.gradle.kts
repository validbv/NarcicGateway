import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

abstract class GenerateDefaultSubscriptionCatalogTask : DefaultTask() {
    @get:Input
    abstract val includeDefaultSubs: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val dir = outputDir.get().asFile.resolve("dev/valid7996/narcicgeteway/data/config")
        dir.mkdirs()
        val target = dir.resolve("DefaultSubscriptionCatalog.kt")

        if (!includeDefaultSubs.get()) {
            target.writeText(
                """
                package dev.valid7996.narcicgeteway.data.config

                import dev.valid7996.narcicgeteway.domain.config.Subscription

                internal actual object DefaultSubscriptionCatalog {
                    actual val ENABLED: Boolean = false
                    actual val ids: Set<String> = emptySet()
                    actual val obsoleteIds: Set<String> = emptySet()
                    actual fun subscriptions(): List<Subscription> = emptyList()
                }
                """.trimIndent() + "\n",
                Charsets.UTF_8,
            )
            return
        }

        val mask = byteArrayOf(
            0x5E.toByte(), 0x7A.toByte(), 0x3F.toByte(), 0x91.toByte(),
            0x2B.toByte(), 0x8C.toByte(), 0x4D.toByte(), 0x1E.toByte(),
            0xF3.toByte(), 0x6A.toByte(), 0xA5.toByte(), 0x7B.toByte(),
            0x19.toByte(), 0xC4.toByte(), 0x82.toByte(), 0x5D.toByte(),
        )

        fun encodeLiteral(text: String): String {
            val raw = text.toByteArray(Charsets.UTF_8)
            val encoded = ByteArray(raw.size) { i ->
                val keyByte = mask[i % mask.size].toInt() xor ((i * 37) and 0xFF)
                (raw[i].toInt() xor keyByte).toByte()
            }
            return encoded.joinToString(", ") { b -> "(${b.toInt()}).toByte()" }
        }

        val specs = listOf(
            Triple("surfshark-ikev2", "Surfshark IKEv2", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_ikev2_locked.txt"),
            Triple("surfshark-ovpn-tcp", "Surfshark OpenVPN TCP", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_openvpn_tcp_locked.json"),
            Triple("surfshark-ovpn-udp", "Surfshark OpenVPN UDP", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_openvpn_udp_locked.json"),
            Triple("surfshark-wireguard", "Surfshark WireGuard", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/surfshark_wireguard_locked.json"),
            Triple("default-windscribe-ikev2", "Windscribe IKEv2", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_ikev2_locked.txt"),
            Triple("default-windscribe-wg-443", "Windscribe WG (443)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_443_locked.txt"),
            Triple("default-windscribe-wg-80", "Windscribe WG (80)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_80_locked.txt"),
            Triple("default-windscribe-wg-53", "Windscribe WG (53)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_53_locked.txt"),
            Triple("default-windscribe-wg-1194", "Windscribe WG (1194)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_1194_locked.txt"),
            Triple("default-windscribe-wg-65142", "Windscribe WG (65142)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribewg_65142_locked.txt"),
            Triple("default-windscribe-ovpn-udp-443", "Windscribe OpenVPN UDP (443)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_443_locked.json"),
            Triple("default-windscribe-ovpn-udp-80", "Windscribe OpenVPN UDP (80)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_80_locked.json"),
            Triple("default-windscribe-ovpn-udp-53", "Windscribe OpenVPN UDP (53)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_53_locked.json"),
            Triple("default-windscribe-ovpn-udp-1194", "Windscribe OpenVPN UDP (1194)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_1194_locked.json"),
            Triple("default-windscribe-ovpn-udp-54783", "Windscribe OpenVPN UDP (54783)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_udp_54783_locked.json"),
            Triple("default-windscribe-ovpn-tcp-443", "Windscribe OpenVPN TCP (443)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_tcp_443_locked.json"),
            Triple("default-windscribe-ovpn-tcp-80", "Windscribe OpenVPN TCP (80)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_tcp_80_locked.json"),
            Triple("default-windscribe-ovpn-tcp-1194", "Windscribe OpenVPN TCP (1194)", "https://raw.githubusercontent.com/nargesbv/hew/refs/heads/main/windscribe_openvpn_tcp_1194_locked.json"),
        )

        val obsolete = listOf(
            "default-narcic-irancell",
            "default-mci",
            "default-wireguard",
            "default-windscribe-wg",
            "default-windscribe-openvpn",
            "default-spoof",
            "default-hamedvpns",
            "default-windscribe",
            // Rotated to a fresh Surfshark account; the old entries shipped dead credentials.
            "default-surfshark-ikev2",
            "default-surfshark-ovpn-tcp",
            "default-surfshark-ovpn-udp",
            "default-surfshark-wireguard",
        )

        val entriesBlock = specs.mapIndexed { idx, (id, name, url) ->
            """
            Subscription(
                id = decode(byteArrayOf(${encodeLiteral(id)})),
                name = decode(byteArrayOf(${encodeLiteral(name)})),
                url = decode(byteArrayOf(${encodeLiteral(url)})),
            )
            """.trimIndent().prependIndent("        ")
        }.joinToString(",\n")

        val idsBlock = specs.joinToString(",\n") { (id, _, _) ->
            "        decode(byteArrayOf(${encodeLiteral(id)}))"
        }

        val obsoleteBlock = obsolete.joinToString(",\n") { id ->
            "        decode(byteArrayOf(${encodeLiteral(id)}))"
        }

        val maskLiteral = mask.joinToString(", ") { b -> "(${b.toInt()}).toByte()" }

        target.writeText(
            """
            package dev.valid7996.narcicgeteway.data.config

            import dev.valid7996.narcicgeteway.domain.config.Subscription

            internal actual object DefaultSubscriptionCatalog {
                actual val ENABLED: Boolean = true

                private val MASK: ByteArray = byteArrayOf($maskLiteral)

                private fun decode(encrypted: ByteArray): String {
                    val out = ByteArray(encrypted.size)
                    for (i in encrypted.indices) {
                        val keyByte = MASK[i % MASK.size].toInt() xor ((i * 37) and 0xFF)
                        out[i] = (encrypted[i].toInt() xor keyByte).toByte()
                    }
                    return out.decodeToString()
                }

                actual val ids: Set<String> by lazy {
                    setOf(
            $idsBlock
                    )
                }

                actual val obsoleteIds: Set<String> by lazy {
                    setOf(
            $obsoleteBlock
                    )
                }

                actual fun subscriptions(): List<Subscription> = listOf(
            $entriesBlock
                )
            }
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
    }
}

val includeDefaultSubsProp = (project.findProperty("narcicgeteway.includeDefaultSubs") as? String) == "true"

val generateDefaultSubscriptionCatalog = tasks.register<GenerateDefaultSubscriptionCatalogTask>(
    "generateDefaultSubscriptionCatalog",
) {
    includeDefaultSubs.set(includeDefaultSubsProp)
    outputDir.set(layout.buildDirectory.dir("generated/source/defaultSubs/jvmMain/kotlin"))
}

kotlin {
    jvmToolchain(17)

    compilerOptions {
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }

    android {
        namespace = "dev.valid7996.narcicgeteway.shared"
        compileSdk = 37
        minSdk = 24
    }
    jvm("desktop")
    sourceSets {
        val jvmMain = create("jvmMain") {
            dependsOn(getByName("commonMain"))
            kotlin.srcDir(generateDefaultSubscriptionCatalog.flatMap { it.outputDir })
            dependencies {
                implementation(libs.bouncycastle)

                api(libs.jsch)

                implementation(libs.zxing.core)
            }
        }
        getByName("commonMain") {
            dependencies {
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.compose.animation)
                implementation(libs.compose.components.resources)

                implementation(libs.compose.material3.mp)
                implementation(libs.lifecycle.viewmodel.compose.mp)
                implementation(libs.lifecycle.runtime.compose.mp)
                implementation(libs.coil.compose)
                implementation(libs.coil.svg)
                implementation(libs.androidx.graphics.shapes)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.reorderable)
            }
        }
        getByName("androidMain") {
            dependsOn(jvmMain)
            dependencies {
                implementation(libs.kotlinx.coroutines.android)

                implementation(libs.androidx.activity.compose)
            }
        }
        getByName("desktopMain") {
            dependsOn(jvmMain)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.kotlinx.coroutines.swing)
            }
        }
    }
}

configurations.configureEach {
    resolutionStrategy {
        force(
            "org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}",
            "org.jetbrains.kotlin:kotlin-stdlib-jdk7:${libs.versions.kotlin.get()}",
            "org.jetbrains.kotlin:kotlin-stdlib-jdk8:${libs.versions.kotlin.get()}",
        )
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "dev.valid7996.narcicgeteway.shared.resources"
    generateResClass = always
}

tasks.register<Sync>("copyComposeResForAndroid") {
    dependsOn("prepareComposeResourcesTaskForCommonMain")
    from(layout.buildDirectory.dir("generated/compose/resourceGenerator/preparedResources/commonMain/composeResources"))
    into(layout.buildDirectory.dir("composeResForAndroid/composeResources/dev.valid7996.narcicgeteway.shared.resources"))
}
