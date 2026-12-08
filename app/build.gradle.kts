import java.io.FileInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Properties
import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropertiesFile.exists()

val localProperties = Properties().apply {
    val lp = rootProject.file("local.properties")
    if (lp.exists()) FileInputStream(lp).use { load(it) }
}
val includeDefaultSubs = (project.findProperty("narcicgeteway.includeDefaultSubs") as? String) == "true"
val targetNdkVersion = "28.2.13676358"
val targetCmakeVersion = "3.22.1"
val sdkRootDir = (System.getenv("ANDROID_HOME")
    ?: System.getenv("ANDROID_SDK_ROOT")
    ?: localProperties.getProperty("sdk.dir"))
    ?.let(::file)
val hasLocalNdkAndCmake = sdkRootDir != null &&
    sdkRootDir.resolve("ndk/$targetNdkVersion").isDirectory &&
    sdkRootDir.resolve("cmake/$targetCmakeVersion").isDirectory
val isCiEnv = System.getenv("CI") == "true"
val nativeBuildRequested = gradle.startParameter.taskNames.any { name ->
    name.contains("assemble", ignoreCase = true) ||
        name.contains("bundle", ignoreCase = true) ||
        name.contains("cmake", ignoreCase = true) ||
        name.contains("externalNativeBuild", ignoreCase = true) ||
        name.endsWith("Apk", ignoreCase = true)
}
val enableVaultNativeBuild = includeDefaultSubs && (isCiEnv || nativeBuildRequested || hasLocalNdkAndCmake)
val vaultGeneratedIncludeDir = layout.buildDirectory.dir("generated/vaultNative/include")

abstract class GenerateVaultNativeConfigTask : DefaultTask() {
    @get:Input abstract val vaultEnabled: Property<Boolean>
    @get:Input abstract val workerUrl: Property<String>
    @get:Input abstract val appSecret: Property<String>
    @get:Input abstract val extraAllowedSha256s: Property<String>
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val keystoreFile: RegularFileProperty
    @get:Input @get:Optional abstract val keystorePassword: Property<String>
    @get:Input @get:Optional abstract val keystoreAlias: Property<String>
    @get:Input @get:Optional abstract val keystoreType: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val dir = outputDir.get().asFile
        dir.mkdirs()
        val header = dir.resolve("vault_secrets.generated.hpp")

        if (!vaultEnabled.get()) {
            header.writeText(
                """
                #pragma once
                #include <cstddef>
                #include <cstdint>
                #define VAULT_CFG_ENABLED 0
                struct VaultBoundCert { uint8_t tag_salt[16]; uint8_t cert_tag[32]; uint8_t unwrap_salt[16]; uint8_t unwrap[32]; };
                """.trimIndent() + "\n",
            )
            return
        }

        val rawUrl = workerUrl.get().trim()
        if (rawUrl.isEmpty()) {
            throw GradleException("VAULT_WORKER_URL (-Pnarcicgeteway.vaultWorkerUrl or env) must be set when includeDefaultSubs=true")
        }
        val normalizedUrl = rawUrl.trimEnd('/').let {
            if (it.endsWith("/api/app/vault")) it else "$it/api/app/vault"
        }

        val secret = appSecret.get().trim()
        if (secret.isEmpty()) {
            throw GradleException("VAULT_APP_SECRET (-Pnarcicgeteway.vaultAppSecret or env) must be set when includeDefaultSubs=true")
        }

        val allowedHexToBytes = linkedMapOf<String, ByteArray>()
        val ksFile = keystoreFile.orNull?.asFile
        if (ksFile != null && ksFile.isFile) {
            val pw = keystorePassword.orNull.orEmpty().toCharArray()
            val explicitType = keystoreType.orNull?.trim()?.takeIf { it.isNotEmpty() }
            val ks = if (explicitType != null) {
                KeyStore.getInstance(explicitType).apply {
                    FileInputStream(ksFile).use { load(it, pw) }
                }
            } else {
                KeyStore.getInstance(ksFile, pw)
            }
            val alias = keystoreAlias.orNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: ks.aliases().asSequence().firstOrNull()
                ?: throw GradleException("No certificate alias found in keystore ${ksFile.name}")
            val cert = ks.getCertificate(alias)
                ?: throw GradleException("Certificate alias '$alias' not found in keystore ${ksFile.name}")
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            val hex = digest.joinToString("") { "%02x".format(it) }
            allowedHexToBytes[hex] = digest
        }

        extraAllowedSha256s.get()
            .split(',', ';', ' ', '\n', '\r', '\t')
            .map { it.replace(":", "").trim().lowercase() }
            .filter { it.matches(Regex("[0-9a-f]{64}")) }
            .forEach { hex ->
                if (!allowedHexToBytes.containsKey(hex)) {
                    val bytes = ByteArray(32) { idx ->
                        hex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
                    }
                    allowedHexToBytes[hex] = bytes
                }
            }

        if (allowedHexToBytes.isEmpty()) {
            throw GradleException("No release signing certificate SHA-256 available for narcic_vault; check keystore.properties or VAULT_ALLOWED_SHA256S")
        }

        val rng = SecureRandom()
        val masterKey = ByteArray(32).also { rng.nextBytes(it) }
        val pkgDigest = MessageDigest.getInstance("SHA-256")
            .digest("com.narcic.getway".toByteArray(Charsets.UTF_8))

        fun encodeBound(plain: ByteArray): Triple<Int, Int, List<IntArray>> {
            val salt = rng.nextInt(256)
            val mul = (rng.nextInt(127) * 2) or 1
            val shareA = IntArray(plain.size)
            val shareB = IntArray(plain.size)
            val shareC = IntArray(plain.size)
            for (i in plain.indices) {
                val p = plain[i].toInt() and 0xFF
                val roll = (salt + i * mul + ((i * i) ushr 1)) and 0xFF
                val mk = masterKey[i and 31].toInt() and 0xFF
                val x = p xor roll xor mk
                val r = (i + salt) and 7
                val rot = if (r == 0) x else ((x shl r) or (x ushr (8 - r))) and 0xFF
                val a = rng.nextInt(256)
                val b = rng.nextInt(256)
                shareA[i] = a
                shareB[i] = b
                shareC[i] = rot xor a xor b
            }
            return Triple(salt, mul, listOf(shareA, shareB, shareC))
        }

        fun formatArray(arr: IntArray): String =
            arr.joinToString(", ") { "0x%02Xu".format(it) }

        fun formatBytes(arr: ByteArray): String =
            arr.joinToString(", ") { "0x%02Xu".format(it.toInt() and 0xFF) }

        val (secSalt, secMul, secShares) = encodeBound(secret.toByteArray(Charsets.UTF_8))
        val (urlSalt, urlMul, urlShares) = encodeBound(normalizedUrl.toByteArray(Charsets.UTF_8))

        val certEntries = allowedHexToBytes.values.map { certDigest ->
            val tagSalt = ByteArray(16).also { rng.nextBytes(it) }
            val hTag = MessageDigest.getInstance("SHA-256").apply {
                update(tagSalt)
                update(certDigest)
                update(pkgDigest)
            }.digest()

            val unwrapSalt = ByteArray(16).also { rng.nextBytes(it) }
            val unwrapMask = MessageDigest.getInstance("SHA-256").apply {
                update(unwrapSalt)
                update(certDigest)
                update(pkgDigest)
            }.digest()
            val unwrap = ByteArray(32) { idx ->
                (masterKey[idx].toInt() xor unwrapMask[idx].toInt()).toByte()
            }
            listOf(tagSalt, hTag, unwrapSalt, unwrap)
        }

        val certsLiteral = certEntries.joinToString(",\n") { (ts, ct, us, uw) ->
            "    { { ${formatBytes(ts)} }, { ${formatBytes(ct)} }, { ${formatBytes(us)} }, { ${formatBytes(uw)} } }"
        }

        header.writeText(
            buildString {
                appendLine("#pragma once")
                appendLine("#include <cstddef>")
                appendLine("#include <cstdint>")
                appendLine("#define VAULT_CFG_ENABLED 1")
                appendLine("struct VaultBoundCert { uint8_t tag_salt[16]; uint8_t cert_tag[32]; uint8_t unwrap_salt[16]; uint8_t unwrap[32]; };")
                appendLine("static constexpr uint8_t VAULT_SECRET_SALT = 0x%02Xu;".format(secSalt))
                appendLine("static constexpr uint8_t VAULT_SECRET_MUL = 0x%02Xu;".format(secMul))
                appendLine("static constexpr uint8_t VAULT_SECRET_SHARE_A[${secShares[0].size}] = { ${formatArray(secShares[0])} };")
                appendLine("static constexpr uint8_t VAULT_SECRET_SHARE_B[${secShares[1].size}] = { ${formatArray(secShares[1])} };")
                appendLine("static constexpr uint8_t VAULT_SECRET_SHARE_C[${secShares[2].size}] = { ${formatArray(secShares[2])} };")
                appendLine("static constexpr uint8_t VAULT_URL_SALT = 0x%02Xu;".format(urlSalt))
                appendLine("static constexpr uint8_t VAULT_URL_MUL = 0x%02Xu;".format(urlMul))
                appendLine("static constexpr uint8_t VAULT_URL_SHARE_A[${urlShares[0].size}] = { ${formatArray(urlShares[0])} };")
                appendLine("static constexpr uint8_t VAULT_URL_SHARE_B[${urlShares[1].size}] = { ${formatArray(urlShares[1])} };")
                appendLine("static constexpr uint8_t VAULT_URL_SHARE_C[${urlShares[2].size}] = { ${formatArray(urlShares[2])} };")
                appendLine("static constexpr size_t VAULT_ALLOWED_CERT_COUNT = ${certEntries.size}u;")
                appendLine("static constexpr VaultBoundCert VAULT_ALLOWED_CERTS[${certEntries.size}] = {")
                appendLine(certsLiteral)
                appendLine("};")
            },
        )
    }
}

val generateVaultNativeConfig = tasks.register<GenerateVaultNativeConfigTask>("generateVaultNativeConfig") {
    vaultEnabled.set(includeDefaultSubs)
    workerUrl.set(
        (project.findProperty("narcicgeteway.vaultWorkerUrl") as? String)
            ?: System.getenv("VAULT_WORKER_URL")
            ?: localProperties.getProperty("vault.worker.url")
            ?: "",
    )
    appSecret.set(
        (project.findProperty("narcicgeteway.vaultAppSecret") as? String)
            ?: System.getenv("VAULT_APP_SECRET")
            ?: localProperties.getProperty("vault.app.secret")
            ?: "",
    )
    extraAllowedSha256s.set(
        (project.findProperty("narcicgeteway.vaultAllowedSha256s") as? String)
            ?: System.getenv("VAULT_ALLOWED_SHA256S")
            ?: localProperties.getProperty("vault.allowed.sha256s")
            ?: "",
    )
    val storePath = (keystoreProperties["storeFile"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
    if (storePath != null) {
        keystoreFile.set(rootProject.file(storePath))
    }
    keystorePassword.set((keystoreProperties["storePassword"] as? String) ?: "")
    keystoreAlias.set((keystoreProperties["keyAlias"] as? String) ?: "")
    keystoreType.set((keystoreProperties["storeType"] as? String) ?: "")
    outputDir.set(vaultGeneratedIncludeDir)
}

android {
    namespace = "dev.valid7996.narcicgeteway"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.narcic.getway"
        minSdk = 24
        targetSdk = 36
        versionCode = (project.property("narcicgeteway.versionCode") as String).toInt()
        versionName = project.property("narcicgeteway.versionName") as String

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }

        buildConfigField("boolean", "INCLUDE_DEFAULT_SUBSCRIPTIONS", includeDefaultSubs.toString())

        if (enableVaultNativeBuild) {
            externalNativeBuild {
                cmake {
                    arguments(
                        "-DVAULT_GEN_DIR=${vaultGeneratedIncludeDir.get().asFile.absolutePath.replace('\\', '/')}",
                    )
                    abiFilters("arm64-v8a", "armeabi-v7a", "x86_64")
                }
            }
        }
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
                (keystoreProperties["storeType"] as String?)?.let { storeType = it }
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.getByName("main").assets.srcDir(
        rootProject.file("shared/build/composeResForAndroid"),
    )

    val buildingBundle = gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }
    splits {
        abi {
            isEnable = !buildingBundle
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Point Robolectric at Google's Maven Central mirror so runtime android-all
                // artifact resolution does not trip Maven Central rate limits in CI.
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
                it.systemProperty("robolectric.dependency.repo.id", "google-mirror")
            }
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = true

            excludes += "**/x86/*.so"
        }
    }

    if (enableVaultNativeBuild) {
        ndkVersion = targetNdkVersion
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = targetCmakeVersion
            }
        }
    }
}

if (enableVaultNativeBuild) {
    tasks.matching {
        it.name.startsWith("configureCMake") ||
            it.name.startsWith("buildCMake") ||
            it.name.startsWith("externalNativeBuild")
    }.configureEach {
        dependsOn(generateVaultNativeConfig)
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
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

tasks.matching {
    it.name.matches(Regex("merge.*Assets")) || it.name.contains("lint", ignoreCase = true)
}.configureEach {
    dependsOn(":shared:copyComposeResForAndroid")
}

dependencies {
    implementation(project(":shared"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)

    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.bouncycastle)

    implementation(files("libs/nrgcore.aar"))

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
}
