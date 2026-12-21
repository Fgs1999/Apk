import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction

// Microdroid Linux Lab - host application (package com.microlinux.avflab).
// This is the HOST APK. The Microdroid payload APK is built separately by
// scripts/build-payload.sh and embedded here as an asset.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val labVersionName = "0.2.0-probe"
val distDir: File = rootProject.projectDir.parentFile.resolve("dist")
val scriptsDir: File = rootProject.projectDir.parentFile.resolve("scripts")

/**
 * Copies the payload APK, vm_config.json and ADB helper scripts into the
 * generated assets of the host APK. Fails the build if the payload APK has
 * not been built yet.
 */
abstract class CopyLabAssets : DefaultTask() {
    @get:InputFiles
    abstract val sourceFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copyAssets() {
        val files = sourceFiles.files
        val payload = files.firstOrNull { it.name == "Microdroid-Payload.apk" }
        if (payload == null || !payload.isFile) {
            throw GradleException("Missing dist/Microdroid-Payload.apk. Run scripts/build-payload.sh first.")
        }
        val config = files.firstOrNull { it.name == "vm_config.json" }
        if (config == null || !config.isFile) {
            throw GradleException("Missing dist/vm_config.json. Run scripts/build-payload.sh first.")
        }
        val client = files.firstOrNull { it.name == "microlab-client" }
        if (client == null || !client.isFile) {
            throw GradleException("Missing dist/microlab-client. Run scripts/build-client.sh first.")
        }
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        files.filter { it.isFile }.forEach { file ->
            file.copyTo(File(out, file.name), overwrite = true)
        }
    }
}

val copyLabAssets = tasks.register<CopyLabAssets>("copyLabAssets") {
    sourceFiles.from(
        File(distDir, "Microdroid-Payload.apk"),
        File(distDir, "vm_config.json"),
        File(distDir, "microlab-client"),
    )
    sourceFiles.from(
        listOf("adb-preflight.sh", "adb-install.sh", "adb-prepare.sh", "adb-run.sh", "adb-stop.sh", "adb-logs.sh")
            .map { File(scriptsDir, it) }
    )
}

android {
    namespace = "com.microlinux.avflab"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.microlinux.avflab"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = labVersionName
    }

    signingConfigs {
        create("lab") {
            // Experimental public test key (see keystore/README.md).
            storeFile = rootProject.projectDir.parentFile.resolve("keystore/microlab-test.jks")
            storePassword = "microlab"
            keyAlias = "microlab"
            keyPassword = "microlab"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("lab")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            signingConfig = signingConfigs.getByName("lab")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    androidResources {
        // Keep the embedded payload APK uncompressed so extraction is fast.
        noCompress += "apk"
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/*.version")
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyLabAssets, CopyLabAssets::outputDir)
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
}
