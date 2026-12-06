import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

abstract class GenerateDesktopBuildConfigTask : DefaultTask() {
    @get:Input
    abstract val versionName: Property<String>

    @get:Input
    abstract val versionCode: Property<Int>

    @get:Input
    abstract val includeDefaultSubs: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val dir = outputDir.get().asFile.resolve("dev/valid7996/narcicgeteway/desktop")
        dir.mkdirs()
        dir.resolve("DesktopBuildConfig.kt").writeText(
            """
            package dev.valid7996.narcicgeteway.desktop

            object DesktopBuildConfig {
                const val VERSION_NAME: String = "${versionName.get()}"
                const val VERSION_CODE: Int = ${versionCode.get()}
                const val INCLUDE_DEFAULT_SUBSCRIPTIONS: Boolean = ${includeDefaultSubs.get()}
            }
            """.trimIndent() + "\n",
        )
    }
}

val versionNameProp = project.property("narcicgeteway.versionName") as String
val versionCodeProp = (project.property("narcicgeteway.versionCode") as String).toInt()
val includeDefaultSubsProp = (project.findProperty("narcicgeteway.includeDefaultSubs") as? String) == "true"

val generateDesktopBuildConfig = tasks.register<GenerateDesktopBuildConfigTask>("generateDesktopBuildConfig") {
    versionName.set(versionNameProp)
    versionCode.set(versionCodeProp)
    includeDefaultSubs.set(includeDefaultSubsProp)
    outputDir.set(layout.buildDirectory.dir("generated/source/buildConfig/main/kotlin"))
}

val copyDesktopCommonAssets = tasks.register<Copy>("copyDesktopCommonAssets") {
    val caFile = rootProject.file("app/src/main/assets/nrg-ca.crt")
    val whiteResolvers = rootProject.file("app/src/main/assets/whitedns_default_resolvers.txt")
    val bridges = rootProject.file("app/src/main/assets/tor/bridges-webtunnel.txt")
    from(caFile)
    from(whiteResolvers)
    from(bridges)
    from(project.file("icons/narcicgeteway.png"))
    into(layout.buildDirectory.dir("generated/desktopResources/assets"))
}

sourceSets.named("main") {
    kotlin.srcDir(generateDesktopBuildConfig.flatMap { it.outputDir })
    resources.srcDir(layout.buildDirectory.dir("generated/desktopResources"))
}

tasks.named("processResources") {
    dependsOn(copyDesktopCommonAssets)
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed", "skipped")
        exceptionFormat = TestExceptionFormat.FULL
        showStandardStreams = true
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

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3.mp)
    implementation(libs.compose.components.resources)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.compose.native.tray)
    implementation(libs.bouncycastle)
    implementation(libs.jsch)
    implementation(libs.jna)
    implementation(libs.jna.platform)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

compose.desktop {
    application {
        mainClass = "dev.valid7996.narcicgeteway.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "Narcic Getway"
            packageVersion = versionNameProp
            description = "Narcic Getway — Multi-Core Anti-Censorship Desktop Client"
            vendor = "Narcic Team"
            copyright = "© Narcic Team"

            modules(
                "java.instrument",
                "java.management",
                "java.naming",
                "java.net.http",
                "java.security.jgss",
                "java.sql",
                "jdk.unsupported",
            )

            windows {
                menu = true
                shortcut = true
                menuGroup = "Narcic Getway"
                perUserInstall = false
                upgradeUuid = "c7d41e9a-3f2b-4a8e-91c2-5b6d8e9a1f3c"
                iconFile.set(project.file("icons/narcicgeteway.ico"))
            }

            linux {
                shortcut = true
                menuGroup = "Network"
                iconFile.set(project.file("icons/narcicgeteway.png"))
                packageName = "narcicgeteway"
            }

            macOS {
                bundleID = "dev.valid7996.narcicgeteway"
                setDockNameSameAsPackageName = true
                iconFile.set(project.file("icons/narcicgeteway.icns"))
            }
        }
    }
}
