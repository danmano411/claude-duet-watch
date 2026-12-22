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
        // One version for both apps, in gradle.properties. A release tag must match it.
        versionName = providers.gradleProperty("appVersion").get()
        val parts = versionName!!.split(".").map { it.toIntOrNull() }
        require(parts.size == 3 && parts.all { it != null && it in 0..99 }) { "appVersion must be X.Y.Z, each part 0 to 99" }
        versionCode = parts.fold(0) { code, part -> code * 100 + part!! }
    }
    buildTypes {
        release {
            // ponytail: signed with the debug key of whoever builds (both apps must share a key anyway).
            // The release workflow puts the project's key in that place, so published builds update each other.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), rootProject.file("proguard-rules.pro"))
        }
    }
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
