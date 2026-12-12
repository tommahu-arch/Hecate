plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.hecate.auth.icon.material"
    compileSdk = 36

    defaultConfig {
        minSdk = 19
    }

    resourcePrefix = "material_"
}
