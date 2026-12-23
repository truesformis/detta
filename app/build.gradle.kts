import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Chiave di firma propria per la build release (keystore.properties non va condiviso).
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "com.detta.app"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "0.4.0"

        // Tutti i telefoni Android recenti sono arm64-v8a.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // Due canali:
    //  - github: package com.detta.app, aggiornamenti in-app da GitHub Releases (REQUEST_INSTALL_PACKAGES);
    //  - play: package com.detta.app.play, senza aggiornamenti in-app né REQUEST_INSTALL_PACKAGES: aggiorna Google Play.
    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            applicationId = "com.detta.app"
            buildConfigField("boolean", "UPDATER_ENABLED", "true")
        }
        create("play") {
            dimension = "distribution"
            applicationId = "com.detta.app.play"
            buildConfigField("boolean", "UPDATER_ENABLED", "false")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            // I file di licenza delle librerie restano nell'APK; le note complete sono anche in assets/licenses.
            excludes += setOf("META-INF/*.kotlin_module")
        }
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storeType = keystoreProps.getProperty("storeType", "PKCS12")
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
}

dependencies {
    // Motore vocale locale (Whisper, Parakeet, Silero VAD): AAR ufficiale precompilata.
    implementation(files("libs/sherpa-onnx-2.0.4.aar"))

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}
