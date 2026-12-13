plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    // Tests read the bundled assets straight from the app module.
    systemProperty("wardround.assets", rootProject.file("app/src/main/assets").absolutePath)
    maxParallelForks = 1
}

tasks.register<JavaExec>("exportPrompts") {
    description = "Write de-identified SBAR prompts for every bundled patient (used by scripts/gen_sbar.py)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("app.wardround.domain.ExportPromptsKt")
    args(rootProject.file("app/src/main/assets").absolutePath, layout.buildDirectory.dir("prompts").get().asFile.absolutePath)
}
