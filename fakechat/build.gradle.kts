plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    // WhatsApp's package name, so MyTwin's screen reader sees the package and view ids it expects.
    namespace = "com.whatsapp"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.whatsapp"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "stand-in"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }
