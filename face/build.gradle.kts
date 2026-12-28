plugins {
    alias(libs.plugins.android.application)
}

// A watch face in the Watch Face Format: only resources, no code. The watch draws it.
android {
    enableKotlin = false
    namespace = "app.duetwatch.face"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.duetwatch.face"
        minSdk = 33 // the first Wear OS that knows the format
        targetSdk = 36
        // The version of both apps, in gradle.properties.
        versionName = providers.gradleProperty("appVersion").get()
        val parts = versionName!!.split(".").map { it.toIntOrNull() }
        require(parts.size == 3 && parts.all { it != null && it in 0..99 }) { "appVersion must be X.Y.Z, each part 0 to 99" }
        versionCode = parts.fold(0) { code, part -> code * 100 + part!! }
    }
    // The icon and the two rings are the watch app's.
    sourceSets["main"].res.directories.add("../shared/src/main/res")
    buildTypes {
        // Shrinking the code leaves no dex file, and a face may not have one. Resources stay: the watch finds them by name.
        release {
            // ponytail: signed with the debug key of whoever builds, as the two apps are.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = false
        }
    }
}
