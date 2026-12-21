plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.duetwatch.shared"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig.minSdk = 30
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(libs.play.services.wearable)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
