plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val run = (System.getenv("EMU_RUN") ?: "1").toInt()

android {
    namespace = "pl.mati.caros.emulator"
    compileSdk = 34
    defaultConfig {
        applicationId = "pl.mati.caros.emulator"
        minSdk = 29
        targetSdk = 34
        versionCode = run
        versionName = "${project.property("emuVersion")}.$run"
    }
    signingConfigs {
        create("caros") {
            storeFile = file(System.getenv("EMU_KEYSTORE") ?: "caros.jks")
            storePassword = "caros-2026"; keyAlias = "caros"; keyPassword = "caros-2026"
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("caros"); isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    lint { checkReleaseBuilds = false; abortOnError = false }
    // aplikacje w środku są już skompresowane
    androidResources { noCompress += "apk" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.core:core-ktx:1.12.0")
}
