import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
}

// Versione dal tag (CI: -PversionName=1.2.3), altrimenti quella di sviluppo.
val appVersionName = (findProperty("versionName") as String?)?.removePrefix("v") ?: "0.0.1"
val appVersionCode = appVersionName.split(".").map { it.toIntOrNull() ?: 0 }
    .let { (it + listOf(0, 0, 0)).take(3) }
    .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }

val introDbUrl: String = System.getenv("INTRODB_API_URL")
    ?: Properties().also { p -> rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { p.load(it) } }
        .getProperty("INTRODB_API_URL", "")

val tmdbKey: String = System.getenv("TMDB_API_KEY")
    ?: Properties().also { p -> rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { p.load(it) } }
        .getProperty("TMDB_API_KEY", "")

/** Un valore di configurazione: variabile d'ambiente (CI) oppure local.properties; mai in git. */
fun config(name: String, vararg alt: String): String =
    System.getenv(name) ?: Properties().also { p -> rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { p.load(it) } }
        .let { p -> (listOf(name) + alt).firstNotNullOfOrNull { p.getProperty(it) } ?: "" }

android {
    namespace = "it.ron1n.tvos"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.ron1n.tvos"
        // Per provare una build accanto all'app installata, senza toccarne i dati: -PidSuffix=.prova.
        (findProperty("idSuffix") as String?)?.let { applicationIdSuffix = it }
        minSdk = 24
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        // Solo 32 bit (ADR 0001): la TV di riferimento non ha ABI a 64 bit.
        // Per provare sull'emulatore x86: -PemuAbi=x86 aggiunge quella ABI (la release resta a 32 bit ARM).
        ndk { abiFilters += listOfNotNull("armeabi-v7a", findProperty("emuAbi") as String?) }
        // Chiave TMDB (ADR 0016): da local.properties o dalla variabile TMDB_API_KEY (CI); mai in git.
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbKey\"")
        buildConfigField("String", "INTRODB_API_URL", "\"$introDbUrl\"")
        // Account Nuvio (ADR 0033): backend pubblico di Nuvio. Senza questi valori il collegamento non compare.
        buildConfigField("String", "NUVIO_SUPABASE_URL", "\"${config("NUVIO_SUPABASE_URL", "SUPABASE_URL")}\"")
        buildConfigField("String", "NUVIO_SUPABASE_ANON_KEY", "\"${config("NUVIO_SUPABASE_ANON_KEY", "SUPABASE_ANON_KEY")}\"")
    }

    // Una sola chiave per sempre (ADR 0011): file e password arrivano da variabili d'ambiente.
    val storeFile = System.getenv("RON1N_STORE_FILE")
    signingConfigs {
        if (storeFile != null) {
            create("release") {
                this.storeFile = file(storeFile)
                storePassword = System.getenv("RON1N_STORE_PASSWORD")
                keyAlias = System.getenv("RON1N_KEY_ALIAS")
                keyPassword = System.getenv("RON1N_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 toglie il codice e le risorse che non servono (regole e motivi in proguard-rules.pro).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    androidResources { localeFilters += listOf("it", "en") }
}

kotlin { jvmToolchain(17) }

base { archivesName.set("ron1n-tvos") }

dependencies {
    implementation(project(":core"))
    implementation(project(":plugins"))
    implementation(project(":torrent"))
    implementation(project(":iptv"))
    implementation(libs.recyclerview)
    implementation(libs.datastore.preferences)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.zxing.core)
    implementation(files("libs/quickjs-kt-android-1.0.5-nuvio.aar"))
    // Motore torrent (ADR 0022): l'AAR lo incorpora l'app, il modulo `torrent` lo usa solo per compilare.
    implementation(files("libs/lib-nuvio-engine-android-0.1.7.aar"))
    implementation(libs.media3.exoplayer)
    implementation(libs.gson)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.decoder)
    implementation(libs.media3.ui)
    // Decoder audio ffmpeg già compilato (ADR 0019): DTS, TrueHD, AC3, E-AC3.
    implementation(files("libs/lib-decoder-ffmpeg-release.aar"))
    testImplementation(libs.junit)
    testImplementation(libs.koin.test)
    testImplementation(libs.koin.test.junit4)
}
