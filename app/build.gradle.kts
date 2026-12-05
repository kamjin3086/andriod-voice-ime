import java.util.Properties

plugins {
    id("com.android.application")
}

val standaloneApk = providers.gradleProperty("standaloneApk").map(String::toBoolean).getOrElse(false)
val keystorePropertiesFile = rootProject.file(
    providers.environmentVariable("VOICE_IME_SIGNING_PROPERTIES").getOrElse("keystore.properties"),
)
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

android {
    namespace = "com.fcitx5sensevoice"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fcitx5sensevoice"
        minSdk = 28
        targetSdk = 36
        versionCode = 12
        versionName = "0.2.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // x86_64 is opt-in for Android emulator verification, not the shipped device APK.
            abiFilters += providers.gradleProperty("voiceImeAbi").getOrElse("arm64-v8a")
        }
    }

    val modelsDir = rootProject.file("sensevoice_models/src/main/assets").path
    sourceSets.named("debug") { assets.directories.add(modelsDir) }
    if (standaloneApk) {
        // GitHub sideloads do not get Google Play's install-time asset pack.
        sourceSets.named("release") { assets.directories.add(modelsDir) }
    } else {
        assetPacks += listOf(":sensevoice_models")
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    androidResources {
        noCompress += "onnx"
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.8")
    implementation("androidx.activity:activity:1.13.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.google.android.material:material:1.14.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
