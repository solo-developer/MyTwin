import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// What a release to Google Play needs: the upload key and two web addresses. Never in git.
// docs/play-release.md explains each one.
val playConfig = Properties().apply {
    rootProject.file(providers.gradleProperty("playConfig").getOrElse("play.properties")).takeIf { it.exists() }?.inputStream()?.use(::load)
}
val playNeeds = listOf("storeFile", "storePassword", "keyAlias", "keyPassword", "privacyUrl", "reportUrl")
fun play(name: String): String = playConfig.getProperty(name).orEmpty().trim()

android {
    namespace = "com.mytwin"
    compileSdk = 36

    defaultConfig {
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        create("play") {
            if (play("storeFile").isNotEmpty()) storeFile = rootProject.file(play("storeFile"))
            storePassword = play("storePassword")
            keyAlias = play("keyAlias")
            keyPassword = play("keyPassword")
        }
    }
    flavorDimensions += "edition"
    productFlavors {
        // Everything MyTwin can do, installed by hand from this computer.
        create("personal") {
            dimension = "edition"
            applicationId = "com.mytwin"
            // The same key as debug builds, so either can update the other without losing data.
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "PRIVACY_URL", "\"\"")
            buildConfigField("String", "REPORT_URL", "\"\"")
        }
        // For Google Play, without what it restricts. Another id, so it never replaces the personal edition.
        create("play") {
            dimension = "edition"
            // Can't be changed any more after the first upload.
            applicationId = "com.mytwin.app"
            signingConfig = signingConfigs.getByName("play")
            buildConfigField("String", "PRIVACY_URL", "\"${play("privacyUrl")}\"")
            buildConfigField("String", "REPORT_URL", "\"${play("reportUrl")}\"")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*",
            "META-INF/INDEX.LIST", "META-INF/{AL2.0,LGPL2.1}",
        )
    }
    // Old database versions, for the upgrade test.
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    testOptions.unitTests.isReturnDefaultValues = true
}

// Stops a Play release that Google would refuse, or that has a dead privacy or report button.
val missingForPlay = playNeeds.filter { play(it).isEmpty() } +
    listOf("privacyUrl", "reportUrl").filter { play(it).isNotEmpty() && !play(it).startsWith("https://") }.map { "$it (must start with https://)" }
val checkPlayConfig by tasks.registering {
    val missing = missingForPlay
    doLast { check(missing.isEmpty()) { "play.properties is missing: ${missing.joinToString()}. See docs/play-release.md." } }
}
tasks.matching { it.name == "prePlayReleaseBuild" }.configureEach { dependsOn(checkPlayConfig) }

kotlin { jvmToolchain(17) }

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.anthropic)
    implementation(libs.okhttp)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.compose.icons)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.room.testing)
}
