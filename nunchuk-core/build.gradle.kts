plugins {
    id("nunchuk.android.library")
    id("nunchuk.android.nativesdk")
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.parcelize)
}

android {
    namespace = "com.nunchuk.android.core"

    buildFeatures {
        buildConfig = true
    }

    // Robolectric Compose UI tests.
    testOptions {
        unitTests.isIncludeAndroidResources = true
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
    // Satochip-Java satochip-lib, nunchuk-integration @ 04f6a9aa0c, built locally (JitPack does not
    // publish this module): see libs/README.md. Its own dependencies are declared here instead:
    // bitcoinj-core is the version it was built against, and brings bcprov-jdk15to18, which replaces
    // the bcprov-jdk15on it declares (both ship org.bouncycastle.*, so only one may be on the classpath).
    implementation(files("libs/satochip-lib-04f6a9aa0c.jar"))
    implementation("org.bitcoinj:bitcoinj-core:0.16.2")
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.firebase.messaging.ktx)

    implementation(libs.androidx.credentials)
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.robolectric)
}
