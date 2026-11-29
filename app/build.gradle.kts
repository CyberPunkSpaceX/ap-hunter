plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.wirelesstools.aphunter"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.wirelesstools.aphunter"
        minSdk = 26
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key so `assembleRelease` gives an installable APK.
            // Swap in your own signingConfig for distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // the gzipped OUI DB is already compressed
    androidResources { noCompress += "gz" }
}

// No dependencies on purpose: pure Android framework + Kotlin stdlib.
