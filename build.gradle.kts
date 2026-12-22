plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
}

buildscript {
    dependencies {
        // AGP ships with its own (older) Kotlin; pin the one that matches the Compose compiler plugin.
        classpath(libs.kotlin.gradle.plugin)
    }
}
