plugins {
    id("nunchuk.android.library")
    id("nunchuk.android.nativesdk")
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.parcelize)
}

val virtualSatochip = providers.gradleProperty("virtualSatochip").orNull.toBoolean()

android {
    namespace = "com.nunchuk.android.core"

    buildFeatures {
        buildConfig = true
    }

    // Robolectric Compose UI tests.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // Local test tooling, opt-in with -PvirtualSatochip=true and debug builds only: a software
    // Satochip card behind the scan prompt. Off by default, so distributed debug builds never get it.
    if (virtualSatochip) {
        sourceSets.getByName("debug") {
            java.srcDir("src/virtualSatochip/java")
            kotlin.srcDir("src/virtualSatochip/java")
            res.srcDir("src/virtualSatochip/res")
        }
        sourceSets.getByName("testDebug") {
            java.srcDir("src/testVirtualSatochip/java")
            kotlin.srcDir("src/testVirtualSatochip/java")
        }
    }
}

dependencies {
    implementation(project(":nunchuk-arch"))
    implementation(project(":nunchuk-network"))
    implementation(project(":nunchuk-utils"))
    implementation(project(":nunchuk-widget"))
    implementation(project(":nunchuk-domain"))
    implementation(project(":nunchuk-database"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.security.crypto)
    implementation(libs.matrix.android.sdk2)

    implementation(libs.bundles.androidx)
    implementation(libs.bundles.lifecycle)
    implementation(libs.bundles.network)

    implementation(libs.bundles.zxing)
    implementation(libs.bundles.googleScanner)

    implementation(libs.moshi)
    // Commit, not tag — a tag is mutable and JitPack would serve whatever it points at.
    implementation("com.github.Nunchuk1:LibPortal:97c9ef136ba17e65c773a9fc915cbd89cebccf84@aar") // v5
    implementation("net.java.dev.jna:jna:5.14.0@aar")
    // Satochip-Java satochip-lib, upstream master @ v0.3.7 (pinned by commit, like LibPortal).
    // Its only dependency is bcprov-jdk15to18 (1.86); the newer one declared here wins. Keep a
    // single bcprov artifact on the classpath.
    implementation("com.github.Toporin.Satochip-Java:satochip-lib:60b068eecbd51dee841827298e944fbbe41d2e7e")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.87")
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.firebase.messaging.ktx)

    implementation(libs.androidx.credentials)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.robolectric)
}
