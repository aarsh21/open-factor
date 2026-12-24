plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
}

/**
 * Journeys through a release build of the app, driven from outside it the way a person would.
 * Nothing in the app depends on this module. tooling/performance/measure.py prepares the emulator and runs it.
 */
android {
    namespace = "org.openfactor.benchmark"
    compileSdk = 36
    defaultConfig {
        minSdk = 28
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    targetProjectPath = ":app"
    // The journeys measure whichever release APK is installed, so two builds are compared by the same test APK.
    experimentalProperties["android.experimental.self-instrumenting"] = true
    buildTypes { getByName("debug") { matchingFallbacks += "release" } }
}

dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.4.1")
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test:runner:1.7.0")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
