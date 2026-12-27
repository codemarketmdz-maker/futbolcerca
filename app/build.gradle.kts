plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}
android {
    namespace = "com.futbolcerca.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.futbolcerca.app"
        minSdk = 24
        targetSdk = 35
        // Cada compilación en GitHub sube sola el número de versión (así la app detecta que hay una nueva).
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 100 + run
        versionName = "4.4.$run"
    }
    // Firma fija: sin ella cada compilación de GitHub sale con una firma distinta y Android no deja instalar la actualización encima.
    signingConfigs {
        create("fijo") {
            storeFile = file("futbolcerca.keystore")
            storePassword = "futbolcerca"
            keyAlias = "futbolcerca"
            keyPassword = "futbolcerca"
        }
    }
    buildTypes {
        getByName("debug") {
            if (file("futbolcerca.keystore").exists()) signingConfig = signingConfigs.getByName("fijo")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fijo")
        }
    }
    lint { checkReleaseBuilds = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation(platform("com.google.firebase:firebase-bom:34.11.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
