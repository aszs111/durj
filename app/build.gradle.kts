plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.aszs111.durj"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.aszs111.durj"
        minSdk = 26
        targetSdk = 34
        versionCode = 22
        versionName = "1.10.0"
        // phones and tablets only: drops x86 emulator libraries and halves the APK size
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    val ks = file("durj.keystore")
    signingConfigs {
        create("durj") {
            if (ks.exists()) {
                storeFile = ks
                storePassword = System.getenv("DURJ_KS_PASS")
                keyAlias = "durj"
                keyPassword = System.getenv("DURJ_KS_PASS")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // fixed key (from the DURJ_KEYSTORE secret) so updates install over each other and Google sign-in works
            signingConfig = if (ks.exists()) signingConfigs.getByName("durj") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.google.android.gms:play-services-auth:21.2.0")
}
