plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Numer builda z GitHub Actions (github.run_number). Lokalnie = 1.
val buildNumber = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
// Wersja stabilna (stableVersion) albo testowa (BETA=1). versionCode rośnie razem z numerem builda w obu,
// więc z bety można przejść na stabilną i odwrotnie bez odinstalowania.
val beta = System.getenv("BETA") == "1"
val betaBase = (project.findProperty("betaBase") as String?)?.toIntOrNull() ?: 0

val stableVersion = (project.findProperty("stableVersion") as String?) ?: "2.0"
val playVersion = (project.findProperty("playVersion") as String?) ?: stableVersion
val betaVersion = (project.findProperty("betaVersion") as String?) ?: stableVersion

// Wersja do Google Play: ./gradlew bundleRelease -Pplay (workflow „Google Play”)
val play = project.hasProperty("play")
// próba na emulatorze w GitHub Actions (workflow „Emulator”): -Pplay -Pemu
val emu = project.hasProperty("emu")

android {
    namespace = "pl.mati.carlauncher"
    compileSdk = 34

    defaultConfig {
        // w Google Play aplikacja ma własną nazwę pakietu
        applicationId = if (play) "com.caros.launcher" else "pl.mati.carlauncher"
        minSdk = 29
        targetSdk = if (play) 36 else 34
        // Play ma własną numerację (200 000 + numer wysyłki)
        versionCode = (if (play) 200_000 else 100_000) + buildNumber
        versionName = if (play) playVersion else if (beta) "$betaVersion-beta.${buildNumber - betaBase}" else stableVersion
        // tylko ARM (radio i telefony) – mniejszy plik aktualizacji
        ndk { abiFilters += if (emu) listOf("x86_64") else listOf("arm64-v8a", "armeabi-v7a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "UPDATE_REPO", "\"matixpompayt/Car-lanchuer\"")
        buildConfigField("boolean", "BETA", beta.toString())
        buildConfigField("boolean", "PLAY", play.toString())
    }

    signingConfigs {
        create("caros") {
            // Stały klucz – wymagany, żeby aktualizacje online instalowały się na starą wersję.
            storeFile = rootProject.file("keystore/caros.jks")
            storePassword = "caros-2026"
            keyAlias = "caros"
            keyPassword = "caros-2026"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("caros")
        }
        release {
            // Google Play wymaga zoptymalizowanego kodu: R8 usuwa nieużywany kod, przyspiesza go i skraca nazwy
            isMinifyEnabled = play
            isShrinkResources = play
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // paczkę do Play podpisuje osobny klucz wysyłania, nigdy ten z repo
            signingConfig = if (play && !emu) null else signingConfigs.getByName("caros")
        }
    }

    // aktualizator i sklep z aplikacjami są tylko w wersji z GitHuba
    sourceSets.getByName("main").java.srcDir(if (play) "src/play/java" else "src/github/java")
    if (play) sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    if (play && emu) sourceSets.getByName("debug").manifest.srcFile("src/play/AndroidManifest.xml")

    // historia zmian i „Co nowego” dla wersji z Google Play zastępuje listę z GitHuba
    if (play) listOf("release", "debug").forEach { sourceSets.getByName(it).assets.srcDir("src/play/assets") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    packaging {
        // biblioteki natywne (mapa) skompresowane w APK – szybsze pobieranie aktualizacji
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation(project(":core"))

    implementation("org.osmdroid:osmdroid-android:6.1.18")
    // mapa wektorowa 3D (OpenFreeMap, bez klucza)
    // na emulatorze przez Vulkan: jego sterownik OpenGL wysypuje się przy rysowaniu mapy
    implementation((if (emu) "org.maplibre.gl:android-sdk-vulkan:" else "org.maplibre.gl:android-sdk:") + if (play) project.property("maplibrePlay") else "11.5.2")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("com.google.zxing:core:3.5.3")
}

// zrzuty ekranów: ./gradlew :app:recordPaparazziDebug -Pscreens (workflow „Zrzuty ekranu”)
if (project.hasProperty("screens")) {
    apply(plugin = "app.cash.paparazzi")
    android.sourceSets.getByName("test").java.srcDir("src/screens/java")
    dependencies { add("testImplementation", "junit:junit:4.13.2") }
}

// aplikacja na emulatorze: zrzuty do sklepu i próba wersji z Google Play
if (emu) {
    android.sourceSets.getByName("androidTest").java.srcDir("src/emu/java")
    dependencies {
        add("androidTestImplementation", "androidx.test:runner:1.5.2")
        add("androidTestImplementation", "junit:junit:4.13.2")
    }
}
