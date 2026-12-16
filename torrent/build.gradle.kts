// Dipende solo da :core (ADR 0004).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "it.ron1n.tvos.torrent"
    compileSdk = 36
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":core"))
    implementation(libs.koin.android)
    // Motore torrent di Nuvio (ADR 0022, piano B a libtorrent4j): un AAR locale non si può incorporare
    // in una libreria, quindi qui serve solo per compilare e a includerlo è l'app.
    compileOnly(files("../app/libs/lib-nuvio-engine-android-0.1.7.aar"))
}
