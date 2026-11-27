import com.diffplug.gradle.spotless.SpotlessExtension
import dev.detekt.gradle.extensions.DetektExtension
import kotlinx.kover.gradle.plugin.dsl.KoverProjectExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.detekt) apply false
}

/** Módulos de núcleo com regra de cobertura ≥ 80% (constituição P4, NFR-11). */
val coverageModules = setOf(":core:model", ":core:transport", ":core:protocol")

subprojects {
    // Formatação: Spotless + ktlint em todo módulo (NFR-11).
    apply(plugin = "com.diffplug.spotless")
    extensions.configure<SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(rootProject.libs.versions.ktlint.get()).setEditorConfigPath(rootProject.file(".editorconfig"))
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint(rootProject.libs.versions.ktlint.get()).setEditorConfigPath(rootProject.file(".editorconfig"))
        }
    }

    // Análise estática: detekt com a configuração do repositório (research.md R3, ADR 0006).
    apply(plugin = "dev.detekt")
    extensions.configure<DetektExtension> {
        buildUponDefaultConfig = true
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        parallel = true
    }
    // O detekt usa o JDK em execução como jvmTarget por padrão; fixamos o mesmo alvo do bytecode.
    tasks.withType<dev.detekt.gradle.Detekt>().configureEach { jvmTarget.set("17") }
    configurations.matching { it.name == "detekt" }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin") {
                useVersion(rootProject.libs.versions.detektKotlin.get())
            }
        }
    }

    // Módulos JVM puros (constituição P3): bytecode 17, JUnit 5, kotlin.test.
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        extensions.configure<KotlinJvmProjectExtension> {
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_17)
                freeCompilerArgs.add("-Xjdk-release=17")
            }
        }
        tasks.withType<JavaCompile>().configureEach { options.release.set(17) }
        tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileTestKotlin") {
            compilerOptions.optIn.add("kotlinx.coroutines.ExperimentalCoroutinesApi")
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging { events("failed") }
        }
        dependencies {
            "testImplementation"(kotlin("test"))
            "testImplementation"(platform(rootProject.libs.junit.bom))
            "testImplementation"(rootProject.libs.junit.jupiter)
            "testImplementation"(rootProject.libs.kotlinx.coroutines.test)
            "testImplementation"(rootProject.libs.turbine)
            "testRuntimeOnly"(rootProject.libs.junit.platform.launcher)
        }

        if (path in coverageModules) {
            apply(plugin = "org.jetbrains.kotlinx.kover")
            extensions.configure<KoverProjectExtension> {
                reports {
                    verify {
                        rule("Cobertura de linhas do núcleo >= 80% (P4)") {
                            minBound(80)
                        }
                    }
                }
            }
        }
    }
}
