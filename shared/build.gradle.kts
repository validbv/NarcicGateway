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

        // Built-in GitHub subscription URLs are intentionally removed from source and binaries;
        // locked subscriptions are redeemed only on demand via user-supplied secret code.
        val specs = emptyList<Triple<String, String, String>>()

        val obsolete = listOf(
            "default-narcic-irancell",
            "default-mci",
            "default-wireguard",
            "default-windscribe-wg",
            "default-windscribe-openvpn",
            "default-spoof",
            "default-hamedvpns",
            "default-windscribe",
            "default-surfshark-ikev2",
            "default-surfshark-ovpn-tcp",
            "default-surfshark-ovpn-udp",
            "default-surfshark-wireguard",
            "surfshark-ikev2",
            "surfshark-ovpn-tcp",
            "surfshark-ovpn-udp",
            "surfshark-wireguard",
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

        val entriesBlock = if (specs.isEmpty()) {
            ""
        } else {
            specs.mapIndexed { _, (id, name, url) ->
                """
                Subscription(
                    id = decode(byteArrayOf(${encodeLiteral(id)})),
                    name = decode(byteArrayOf(${encodeLiteral(name)})),
                    url = decode(byteArrayOf(${encodeLiteral(url)})),
                )
                """.trimIndent().prependIndent("        ")
            }.joinToString(",\n")
        }

        val idsBlock = if (specs.isEmpty()) {
            ""
        } else {
            specs.joinToString(",\n") { (id, _, _) ->
                "        decode(byteArrayOf(${encodeLiteral(id)}))"
            }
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
    // Keep clean and withSubs generated catalogs in separate directories and
    // never restore them from the build cache: a stale withSubs catalog must
    // not leak default-subscription markers into the clean variant.
    val variant = if (includeDefaultSubsProp) "withSubs" else "clean"
    outputDir.set(layout.buildDirectory.dir("generated/source/defaultSubs/$variant/jvmMain/kotlin"))
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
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
