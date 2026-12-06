import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

// Release signing: values live outside the repo, in ~/.gradle/gradle.properties
// (KANAKKU_STORE_FILE, KANAKKU_STORE_PASSWORD, KANAKKU_KEY_ALIAS, KANAKKU_KEY_PASSWORD).
val storeFilePath = providers.gradleProperty("KANAKKU_STORE_FILE").orNull

android {
    namespace = "dev.sandeep.kanakku"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.sandeep.kanakku"
        minSdk = 29
        targetSdk = 37
        versionCode = 20
        versionName = "1.0.1"
    }
    signingConfigs {
        if (storeFilePath != null) {
            create("release") {
                storeFile = file(storeFilePath)
                storePassword = providers.gradleProperty("KANAKKU_STORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("KANAKKU_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("KANAKKU_KEY_PASSWORD").get()
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Releases so far are signed with this PC's debug key (its SHA-1 is the one registered for Drive
            // sign-in). Keep that key safe: losing it means users can't update without uninstalling.
            if (storeFilePath == null) logger.warn("Kanakku: no KANAKKU_STORE_FILE, signing the release with the debug key")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.navigation:navigation-compose:2.10.2")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("androidx.glance:glance-material3:1.2.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    // On-device text reading for bill photos when Gemini isn't available. The Play-services build keeps the
    // model out of the APK (the bundled one adds ~40 MB of native code); Play services downloads it once.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    // Google sign-in for Drive backups (drive.file scope); the Drive calls themselves go through OkHttp.
    implementation("com.google.android.gms:play-services-auth:21.6.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    testImplementation("junit:junit:4.13.2")
}
