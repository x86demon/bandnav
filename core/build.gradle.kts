import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("ru.vyarus.animalsniffer")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // Without this a call like list.removeLast() binds to a Java 21 method that phones do not have.
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

// Fails the build when the code calls something missing on Android 12.
animalsniffer { sourceSets = listOf(project.sourceSets.main.get()) }

dependencies {
    signature("com.toasttab.android:gummy-bears-api-31:0.12.0@signature")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}

tasks.test {
    dependsOn("animalsnifferMain")
    // The limit for preparing a region; the phone gives a large app 512 MB. Try another one with -Pheap=200m.
    maxHeapSize = providers.gradleProperty("heap").getOrElse("400m")
    systemProperty("bandnav.root", rootDir.path)
    systemProperty("bandnav.build", rootProject.layout.buildDirectory.get().asFile.path)
    testLogging { showStandardStreams = true; events("failed", "skipped") }
}
