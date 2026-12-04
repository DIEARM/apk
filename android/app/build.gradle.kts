import java.util.Properties

plugins {
    id("com.android.application")
}

val signingProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) propsFile.inputStream().use { load(it) }
}

android {
    namespace = "com.tpv.zoho.manager"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tpv.zoho.manager"
        minSdk = 24
        targetSdk = 34
        multiDexEnabled = true
        versionCode = 121
        versionName = "1.2.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystorePath = signingProps.getProperty("storeFile")
                ?: System.getenv("ANDROID_KEYSTORE")
            if (keystorePath != null) storeFile = file(keystorePath)
            storePassword = signingProps.getProperty("storePassword") ?: System.getenv("ANDROID_STORE_PASSWORD") ?: ""
            keyAlias = signingProps.getProperty("keyAlias") ?: System.getenv("ANDROID_KEY_ALIAS") ?: ""
            keyPassword = signingProps.getProperty("keyPassword") ?: System.getenv("ANDROID_KEY_PASSWORD") ?: ""
            // v1 (JAR) + v2 para que también instale en Android 7/ROMs antiguas.
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.work:work-runtime:2.9.0")

    // Networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.10.1")

    // Security
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
}
