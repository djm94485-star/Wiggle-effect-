plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Single source of truth for the version: ../version.json (also drives the automatic GitHub release)
val versionText = rootProject.file("version.json").readText()
fun jsonValue(key: String): String =
    Regex("\"$key\"\\s*:\\s*\"?([^\",\\s}]+)").find(versionText)?.groupValues?.get(1)
        ?: error("version.json is missing \"$key\"")

android {
    namespace = "com.wiggle.wall"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.wiggle.wall"
        minSdk = 26
        targetSdk = 34
        versionCode = jsonValue("versionCode").toInt()
        versionName = jsonValue("versionName")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
