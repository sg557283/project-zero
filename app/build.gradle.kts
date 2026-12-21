import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val zeroKeyStorePath = (System.getenv("ZERO_KEYSTORE_PATH") ?: System.getenv("KEYSTORE_PATH"))?.takeIf(String::isNotBlank)
val zeroKeyStorePassword = (System.getenv("ZERO_KEYSTORE_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD"))?.takeIf(String::isNotBlank)
val zeroKeyAlias = (System.getenv("ZERO_KEY_ALIAS") ?: System.getenv("KEY_ALIAS"))?.takeIf(String::isNotBlank)
val zeroKeyPassword = (System.getenv("ZERO_KEY_PASSWORD") ?: System.getenv("KEY_PASSWORD"))?.takeIf(String::isNotBlank)
val hasAnyReleaseSigningValue = listOf(
    zeroKeyStorePath,
    zeroKeyStorePassword,
    zeroKeyAlias,
    zeroKeyPassword,
).any { it != null }
val hasCompleteReleaseSigning = listOf(
    zeroKeyStorePath,
    zeroKeyStorePassword,
    zeroKeyAlias,
    zeroKeyPassword,
).all { it != null }
require(!hasAnyReleaseSigningValue || hasCompleteReleaseSigning) {
    "Set all ZERO_KEYSTORE_PATH, ZERO_KEYSTORE_PASSWORD, ZERO_KEY_ALIAS, and ZERO_KEY_PASSWORD values, or leave all unset."
}

android {
    namespace = "com.zero.assistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.zero.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 17072007 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "17.07.2007"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += "**/*.so"
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            test.testLogging {
                events("failed")
                showExceptions = true
                showCauses = true
                showStackTraces = true
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
    signingConfigs {
        if (hasCompleteReleaseSigning) {
            create("release") {
                storeFile = file(requireNotNull(zeroKeyStorePath))
                storePassword = requireNotNull(zeroKeyStorePassword)
                keyAlias = requireNotNull(zeroKeyAlias)
                keyPassword = requireNotNull(zeroKeyPassword)
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildTypes {
        debug {
            if (hasCompleteReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (hasCompleteReleaseSigning) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
        disable += setOf("ProtectedPermissions", "MissingTranslation", "UnusedResources")
    }
}

android.applicationVariants.configureEach {
    outputs.configureEach {
        if (this is com.android.build.gradle.api.ApkVariantOutput) {
            outputFileName = when (buildType.name) {
                "debug" -> "Zero-Assist.apk"
                "release" -> "ZERO-Assist-release-signed.apk"
                else -> outputFileName
            }
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.08.00"))
    implementation("androidx.compose.animation:animation")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation("androidx.biometric:biometric:1.4.0-alpha02")
    implementation("androidx.lifecycle:lifecycle-runtime:2.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-android:2.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-android:2.9.3")
    implementation("androidx.savedstate:savedstate:1.3.2")
    implementation("androidx.savedstate:savedstate-android:1.3.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation(files("libs/sherpa-onnx-2.0.1.aar"))
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
}

tasks.register("packageDebugZip") {
    group = "distribution"
    description = "Builds and validates the Zero-Assistant.zip debug download."
    dependsOn("assembleDebug")

    doLast {
        val apk = layout.buildDirectory.file("outputs/apk/debug/Zero-Assist.apk").get().asFile
        check(apk.isFile && apk.length() > 0L) { "Debug APK is missing or empty: $apk" }

        ZipFile(apk).use { apkZip ->
            val requiredEntries = listOf("AndroidManifest.xml", "classes.dex", "resources.arsc")
            requiredEntries.forEach { entry -> check(apkZip.getEntry(entry) != null) { "APK is missing $entry" } }
            val entries = apkZip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                apkZip.getInputStream(entry).use { input -> input.transferTo(OutputStream.nullOutputStream()) }
            }
        }

        val staging = layout.buildDirectory.dir("downloadable").get().asFile
        check(staging.isDirectory || staging.mkdirs()) { "Unable to create package staging directory" }
        val stagedApk = File(staging, "Zero-Assist.apk")
        Files.copy(apk.toPath(), stagedApk.toPath(), StandardCopyOption.REPLACE_EXISTING)
        check(stagedApk.length() == apk.length()) { "Staged APK copy is incomplete" }

        val stagedZip = File(staging, "Zero-Assistant.zip.tmp")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(stagedZip))).use { output ->
            output.putNextEntry(ZipEntry("Zero-Assist.apk"))
            stagedApk.inputStream().use { it.copyTo(output) }
            output.closeEntry()
        }
        ZipFile(stagedZip).use { packageZip ->
            check(packageZip.size() == 1) { "Download ZIP must contain exactly one root-level APK" }
            val entry = packageZip.getEntry("Zero-Assist.apk")
                ?: throw GradleException("Download ZIP is missing root entry Zero-Assist.apk")
            check(entry.size == apk.length()) { "ZIP APK size does not match the built APK" }
            packageZip.getInputStream(entry).use { it.transferTo(OutputStream.nullOutputStream()) }
        }

        val finalZip = File(staging, "Zero-Assistant.zip")
        Files.move(stagedZip.toPath(), finalZip.toPath(), StandardCopyOption.REPLACE_EXISTING)
        check(finalZip.isFile && finalZip.length() > 0L) { "Download ZIP is missing or empty" }
        logger.lifecycle("Validated ${finalZip.absolutePath} (${finalZip.length()} bytes) containing Zero-Assist.apk (${apk.length()} bytes)")
    }
}