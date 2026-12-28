plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "fr.migtv.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "fr.migtv.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.7.0"
    }
    // Clé de debug fixe, versionnée : la CI et les builds locaux signent pareil, ce qui permet
    // de mettre à jour l'application sans la désinstaller (et sans perdre les profils).
    // Clé de debug publique (mot de passe « android »), à ne jamais utiliser pour une publication.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-https:8.1.7")
    // Non déclarée dans le POM du fork, mais requise par l'API FFmpegKit à l'exécution
    implementation("com.arthenica:smart-exception-java:0.2.1")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    // Affichage riche : logos des chaînes et affiches (caches mémoire et disque intégrés)
    implementation("io.coil-kt:coil-compose:2.7.0")
}
