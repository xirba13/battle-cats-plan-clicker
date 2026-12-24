import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    // The check of the screenshots, which also runs on a phone.
    `java-test-fixtures`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// The reader's pictures travel inside its jar, so the app and the tests use the same ones.
tasks.processResources {
    from(rootDir.resolve("reference")) {
        include("buttons/*.png", "digits/*.png", "names/*.png")
        into("reference")
    }
}

// With other pictures, the last results don't count any more.
tasks.test {
    for (name in listOf("BC_SCREENSHOTS", "BC_RECORDING")) inputs.property(name, providers.environmentVariable(name)).optional(true)
}

dependencies {
    api(project(":core"))
    testFixturesApi(testFixtures(project(":core")))
    // Opens the screenshots and the recording, and checks the reader's own way to compare pictures.
    testImplementation(libs.opencv.desktop)
    testImplementation(libs.junit)
}
