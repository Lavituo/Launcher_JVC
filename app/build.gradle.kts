plugins {
    id("com.android.application")
}

android {
    namespace = "com.jvccleantv.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jvccleantv.launcher"
        // Android 11 (API 30) - Hardware objetivo: JVC 2K ISDB TV (RTD2841A)
        minSdk = 30
        targetSdk = 34
        versionCode = 6
        versionName = "0.5.0"

        // Restringir binarios nativos (si existieran) exclusivamente a ARMv7 32-bit
        // para garantizar compatibilidad con RTD2841A y minimizar consumo de almacenamiento (4 GB).
        ndk {
            abiFilters += "armeabi-v7a"
        }

        // Conservar únicamente idiomas útiles para ahorrar almacenamiento interno (4 GB)
        androidResources {
            localeFilters += listOf("es", "en")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
            applicationIdSuffix = ""
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*"
            )
        }
    }
}

dependencies {
    // Dependencias mínimas para Android Views + XML + Kotlin (sin Compose, sin bloatware)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")
    implementation("androidx.recyclerview:recyclerview:1.3.0")
}
