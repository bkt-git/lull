plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Android installs an update only if it is signed with the same key as before. The key file itself is
// the secret; its password is not.
val key = System.getenv("LULL_KEY_FILE")?.let(::file)?.takeIf { it.exists() }

android {
    namespace = "app.lull.android"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.lull.android"
        minSdk = 26
        targetSdk = 36
        versionName = rootDir.resolve("../VERSION").readText().trim()
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1
        // The engine is built for these, so nothing else may install the app.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    signingConfigs {
        if (key != null) create("lull") {
            storeFile = key
            storeType = "pkcs12"
            storePassword = "lull-android"
            keyAlias = "lull"
            keyPassword = "lull-android"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (key != null) "lull" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.webkit:webkit:1.14.0")
}
