// Imported rather than fully qualified: inside the Kotlin DSL, `java` is Gradle's own extension.
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.mytvs.dashcam"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mytvs.dashcam"
        minSdk = 24
        targetSdk = 36
        versionCode = 4
        versionName = "2.2"
        vectorDrawables { useSupportLibrary = true }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // RTSP live view + HTTP progressive playback of recordings
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

/**
 * Drops the built APK in <root>/apk so it can be sideloaded without digging through build dirs.
 *
 * The version goes in the filename, and older exports are cleared out, so the folder always answers
 * "which build is this?" without anyone having to check a timestamp.
 */
val exportedVersion = "${android.defaultConfig.versionName}"
val exportedVersionCode = android.defaultConfig.versionCode
val exportedApkName = "MyTvsDashcam-v$exportedVersion-debug.apk"

tasks.register<Copy>("exportDebugApk") {
    group = "distribution"
    description = "Builds the debug APK and copies it to apk/ with its version in the filename."
    dependsOn("assembleDebug")

    val apkDir = rootProject.layout.projectDirectory.dir("apk").asFile
    val name = exportedApkName
    val version = exportedVersion
    val versionCode = exportedVersionCode

    from(layout.buildDirectory.dir("outputs/apk/debug")) { include("*.apk") }
    into(apkDir)
    rename { name }

    doFirst {
        apkDir.listFiles()
            ?.filter { it.isFile && it.extension == "apk" && it.name != name }
            ?.forEach { it.delete() }
    }
    doLast {
        val apk = File(apkDir, name)
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        File(apkDir, "BUILD-INFO.txt").writeText(
            """
            myTVS Dashcam - debug build
            file          : $name
            versionName   : $version
            versionCode   : $versionCode
            size          : ${"%.1f".format(apk.length() / 1024.0 / 1024.0)} MB
            built         : $stamp
            applicationId : ${android.defaultConfig.applicationId}
            minSdk        : ${android.defaultConfig.minSdk}  (Android 7.0)
            targetSdk     : ${android.defaultConfig.targetSdk}
            """.trimIndent() + System.lineSeparator()
        )
    }
}
