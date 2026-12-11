plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.umbra.launcher"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.umbra.launcher"
        minSdk = 29
        targetSdk = 37
        versionCode = 11
        versionName = "0.9.2"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            // Signed with the debug key so the APK installs straight away.
            // Swap for a real key before publishing anywhere.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        buildConfig = false
    }
}

dependencies {
    // Shizuku: runs shell commands (settings, pm, cmd) without root.
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
}
