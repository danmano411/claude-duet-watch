plugins {
    alias(libs.plugins.android.application)
}

// Reads the sleep and energy score from Samsung Health for the phone app. An app of its own, built only
// by you: Samsung's kit in libs/ may not be passed on, so neither this nor the kit is in a release.
android {
    namespace = "app.duetwatch.scores"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.duetwatch.scores"
        minSdk = 31
        targetSdk = 36
        versionName = "1"
        versionCode = 1
    }
    sourceSets["main"].res.directories.add("../shared/src/main/res")
    buildTypes.named("release") { signingConfig = signingConfigs.getByName("debug") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(fileTree("libs") { include("*.aar") })
    // The kit needs these two and does not say so.
    implementation(libs.gson)
    implementation(libs.parcelize.runtime)
    implementation(libs.coroutines.play.services)
}
