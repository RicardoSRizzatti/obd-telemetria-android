plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    api(project(":core:transport"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
}
