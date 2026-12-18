plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.punch.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.punch.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.2.2"
    }

    buildTypes {
        release {
            // Non-debuggable release build: Vivo/Funtouch + Play Protect
            // refuse debuggable debug APKs sideloaded with Accessibility.
            // Signed with the debug key until a stable release keystore
            // secret is added (see README) so the APK is installable.
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
