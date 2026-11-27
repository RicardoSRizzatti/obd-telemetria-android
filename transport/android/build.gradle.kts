plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.ricardosrizzatti.obdtelemetria.transport.android"
    // API 37, versão menor 2: exigida pelo Compose 1.13/AndroidX (research.md R1).
    compileSdk {
        version =
            release(37) {
                minorApiLevel = 2
            }
    }

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
    }
}

dependencies {
    api(project(":core:transport"))
    implementation(libs.kable.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kermit)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
