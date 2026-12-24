plugins {
    alias(libs.plugins.android.application)
}

// An app of its own, like the game, so that Android tells them apart.
android {
    namespace = "io.github.xirba13.planclicker.standin"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.xirba13.planclicker.standin"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(testFixtures(project(":core")))
}
