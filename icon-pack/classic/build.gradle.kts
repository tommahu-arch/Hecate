plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.hecate.auth.icon.classic"
    compileSdk = 36

    defaultConfig {
        minSdk = 19
    }

    resourcePrefix = "classic_"
}
