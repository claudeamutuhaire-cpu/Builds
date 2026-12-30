plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.boss.whistlepoc"
    compileSdk = 35
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.boss.whistlepoc"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1-poc"
        ndk { abiFilters += listOf("armeabi-v7a") }
        externalNativeBuild {
            cmake { cppFlags += listOf("-std=c++17", "-O2") }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release { isMinifyEnabled = false }
        debug { applicationIdSuffix = ".debug" }
    }
}
