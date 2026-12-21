plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.duetwatch.wear"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.duetwatch"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    // ponytail: a sideloaded project, so the release build is signed with this machine's debug key
    // (both apps must share a key anyway). Use a real keystore before handing APKs to anyone else.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    // An old androidx.fragment comes in through a library. The check is about FragmentActivity,
    // which this app does not use (MainActivity is a ComponentActivity), so it must not stop the release build.
    lint.disable += "InvalidFragmentVersionForActivityResult"
    buildFeatures.compose = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.navigation)
    implementation(libs.wear.input)
    implementation(libs.wear.remote.interactions)
    implementation(libs.wear.tiles)
    implementation(libs.protolayout)
    implementation(libs.protolayout.material3)
    implementation(libs.complications.data.source.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
