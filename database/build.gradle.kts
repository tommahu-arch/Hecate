plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.parcelize)
}

android {
    namespace = "io.hecate.auth.database"
    compileSdk = 36

    defaultConfig {
        minSdk = 19

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Native AES logs through android.util.Log, also in tests without Robolectric
            isReturnDefaultValues = true
        }
    }

    packaging {
        resources {
            // Bouncy castle bug https://github.com/bcgit/bc-java/issues/1685
            pickFirsts.add("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
    }
}

dependencies {
    // Time
    implementation(libs.joda.time)
    // Apache Commons
    implementation(libs.commons.io)

    api(project(":crypto"))

    // Tests
    androidTestImplementation(libs.androidx.test.runner)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

// Unit tests run the native crypto, built for this machine
val hostCrypto = layout.buildDirectory.dir("host-crypto")
val buildHostCrypto by tasks.registering(Exec::class) {
    inputs.dir(rootProject.file("crypto/src/main/jni"))
    inputs.file(rootProject.file("tools/build-host-crypto.sh"))
    outputs.dir(hostCrypto)
    commandLine(rootProject.file("tools/build-host-crypto.sh").path, hostCrypto.get().asFile.path)
}
tasks.withType<Test>().configureEach {
    dependsOn(buildHostCrypto)
    // For NativeLib, which loads by name. The system may have another libargon2, found first:
    // tests needing Argon2 also load ours by its full path
    systemProperty("java.library.path", hostCrypto.get().asFile.path)
    systemProperty("hecate.hostCrypto", hostCrypto.get().asFile.path)
    // A native library can only be loaded by one class loader per JVM
    forkEvery = 1
    // Non-ASCII arguments to keepassxc-cli
    environment("LC_ALL", "C.UTF-8")
}
