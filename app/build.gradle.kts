import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version au format année.mois.n (ex. 2026.12.1)
val appVersion = (findProperty("appVersion") as String?) ?: "2026.12.1"
// Pour tester les mises à jour : -PupdateApi=http://… -PappIdSuffix=.test
val updateApi = (findProperty("updateApi") as String?) ?: "https://api.github.com"
val appIdSuffix = (findProperty("appIdSuffix") as String?) ?: ""

/** 2026.12.1 → 20261201 (n de 1 à 99) */
fun versionCodeOf(v: String): Int {
    val (y, m, n) = v.split(".").map { it.toInt() }
    require(m in 1..12 && n in 1..99) { "Version invalide : $v" }
    return y * 10000 + m * 100 + n
}

// Signature de publication : keystore.properties (non versionné), sinon clé de débogage
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "io.github.gharl77.leveilleur"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.gharl77.leveilleur$appIdSuffix"
        minSdk = 28
        // Cible Android 11 (LineageOS 18.1 sur l'Echo Show 5)
        targetSdk = 30
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
        // Dépôt GitHub où chercher les mises à jour
        buildConfigField("String", "UPDATE_REPO", "\"gharl77/le-veilleur\"")
        buildConfigField("String", "UPDATE_API", "\"$updateApi\"")
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        // targetSdk 30 est volontaire : l'appareil tourne sous Android 11
        disable += "ExpiredTargetSdkVersion"
        abortOnError = false
    }
}

base {
    archivesName.set("le-veilleur-$appVersion")
}

dependencies {
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
