plugins {
    id("com.android.application")
}

android {
    namespace = "com.xpbrowser.app"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.xpbrowser.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 49
        versionName = "0.9.13"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.16.0")
}
