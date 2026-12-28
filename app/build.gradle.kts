plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "io.github.xirba13.planclicker"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.xirba13.planclicker"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.8.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The libraries bring their few texts in 80 languages, but the app itself is only in English.
    androidResources { localeFilters += "en" }

    buildFeatures { viewBinding = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            // Leaves out what the app doesn't use of its libraries.
            optimization { enable = true }
            // So that it can replace a debug build. A release is signed again with its own key: see DECISIONS.md.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":vision"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    androidTestImplementation(testFixtures(project(":vision")))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
