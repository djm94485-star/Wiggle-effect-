plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.wiggle.wall"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.wiggle.wall"
        minSdk = 26
        targetSdk = 34
        versionCode = 6
        versionName = "1.6"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
