plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.duetwatch.mobile"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.duetwatch"
        minSdk = 31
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
    buildFeatures.compose = true
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
