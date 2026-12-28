import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "dev.bandnav.phone"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "dev.bandnav.phone"
        minSdk = 31
        targetSdk = 36
        versionCode = 28
        versionName = "0.10-test"
    }
    // The key of the releases is not in the repository. BANDNAV_SIGNING names a file with storeFile, storePassword and keyAlias; without it the release stays unsigned.
    val signing = providers.environmentVariable("BANDNAV_SIGNING").orNull?.let(::File)
    if (signing != null) {
        val own = Properties().apply { signing.inputStream().use(::load) }
        signingConfigs.create("release") {
            storeFile = signing.resolveSibling(own.getProperty("storeFile"))
            storePassword = own.getProperty("storePassword")
            keyAlias = own.getProperty("keyAlias")
            keyPassword = own.getProperty("storePassword")
        }
        buildTypes.getByName("release") { signingConfig = signingConfigs.getByName("release") }
    }
    buildFeatures { compose = true; buildConfig = true }
    // Devices that nobody has tried yet are only in debug builds and with -PallDevices.
    buildTypes.forEach { it.buildConfigField("boolean", "ALL_DEVICES", "${it.name == "debug" || providers.gradleProperty("allDevices").isPresent}") }
    testOptions.unitTests.isIncludeAndroidResources = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// The watchface is kept once, in watchface/. The app gets a copy of its scripts and icons.
val faceAssets by tasks.registering(Sync::class) {
    from(rootDir.resolve("watchface/src")) { include("*.lua"); into("face/lua") }
    for (part in listOf("compact", "letters")) from(rootDir.resolve("watchface/src/$part")) { include("*.lua"); into("face/$part") }
    from(rootDir.resolve("watchface/icons")) { into("face/icons") }
    into(layout.buildDirectory.dir("generated/face"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/face"))
tasks.named("preBuild") { dependsOn(faceAssets) }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// The tests compare with the watchface scripts and the reference route in watchface/.
tasks.withType<Test>().configureEach {
    maxHeapSize = "2g"
    systemProperty("bandnav.root", rootDir.path)
    // ./gradlew :app:testDebugUnitTest -Pshots draws every screen without a phone into build/shots.
    systemProperty("bandnav.shots", providers.gradleProperty("shots").isPresent.toString())
    systemProperty("bandnav.net", providers.gradleProperty("net").isPresent.toString())
    testLogging { showStandardStreams = true; events("failed", "skipped") }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.google.zxing:core:3.5.3") // the code of an invitation
    for (part in listOf("camera2", "lifecycle", "view")) implementation("androidx.camera:camera-$part:1.5.0") // to scan it
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
