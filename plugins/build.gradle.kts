// Dipende solo da :core (ADR 0004).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "it.ron1n.tvos.plugins"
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
    implementation(libs.jsoup)
    implementation(libs.gson)
    // Libreria JS caricata nei plugin (come `require("crypto-js")`); la legge il runtime dal classpath.
    implementation(libs.crypto.js)
    // Motore QuickJS (fork Nuvio): un AAR locale non si può incorporare in una libreria, quindi qui
    // serve solo per compilare e a includerlo è l'app.
    compileOnly(files("../app/libs/quickjs-kt-android-1.0.5-nuvio.aar"))
    testImplementation(libs.junit)
}
