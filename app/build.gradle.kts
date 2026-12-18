import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Signing release bersifat opsional. Isi file keystore.properties di root
// project (tidak ikut ter-commit) atau secret GitHub Actions — lihat README.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val releaseKeystoreProps = Properties()
if (keystorePropertiesFile.exists()) {
    releaseKeystoreProps.load(FileInputStream(keystorePropertiesFile))
}
val hasReleaseSigning = releaseKeystoreProps.getProperty("storeFile") != null

android {
    namespace = "app.rustmaker.browser"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.rustmaker.browser"
        minSdk = 24
        targetSdk = 35
        versionCode = 6
        versionName = "1.1.4"
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseKeystoreProps.getProperty("storeFile"))
                storePassword = releaseKeystoreProps.getProperty("storePassword")
                keyAlias = releaseKeystoreProps.getProperty("keyAlias")
                keyPassword = releaseKeystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    // Sengaja tanpa dependensi eksternal: hanya framework Android + Kotlin stdlib.
}
