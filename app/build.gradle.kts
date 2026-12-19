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
    compileSdk = 36

    defaultConfig {
        applicationId = "app.rustmaker.browser"
        minSdk = 24
        targetSdk = 36
        versionCode = 8
        versionName = "1.2.0"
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
    // AndroidX minimal: ComponentActivity/ActivityResultContracts untuk file
    // chooser, core untuk FileProvider & insets, webkit untuk
    // WebViewAssetLoader & algorithmic darkening.
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    testImplementation("junit:junit:4.13.2")
}
