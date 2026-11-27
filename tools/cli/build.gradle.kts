plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

application {
    mainClass.set("io.github.ricardosrizzatti.obdtelemetria.tools.cli.MainKt")
    applicationName = "obd-commlab"
    applicationDefaultJvmArgs =
        listOf(
            "-Dobd.version=${providers.gradleProperty("obd.versionName").get()}",
            "-Dstdout.encoding=UTF-8",
            "-Dstderr.encoding=UTF-8",
        )
}

dependencies {
    implementation(project(":core:protocol"))
    implementation(libs.kotlinx.coroutines.core)
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
    standardInput = System.`in`
    jvmArgs("-Dobd.version=${providers.gradleProperty("obd.versionName").get()}", "-Dstdout.encoding=UTF-8")
}
