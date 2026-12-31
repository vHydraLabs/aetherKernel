import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.aether.settings"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "dev.aether.settings"
        // SM-G780G launched on Android 10 (API 29); the supported firmware is Android 13.
        minSdk = 29
        targetSdk = 36
        versionCode = 2700
        versionName = "27.0"
        // The phone is arm64; ONNX Runtime ships native code for four ABIs.
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        // Release signing comes from keystore.properties (not in git).
        // Without it, the release APK is signed with the debug key so it installs.
        val props = rootProject.file("keystore.properties")
        if (props.exists()) {
            val p = Properties().apply { props.inputStream().use { load(it) } }
            create("release") {
                storeFile = rootProject.file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // UI components, theme and root shell, shared with Aether Kernel Manager (../app).
    androidResources { noCompress += "onnx" }
    sourceSets["main"].kotlin.directories += "../common/src/main/java"
    sourceSets["main"].res.directories += "../common/src/main/res"
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
        implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.haze)
    implementation(libs.onnxruntime.android)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
}
