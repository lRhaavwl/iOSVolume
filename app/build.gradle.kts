plugins { id("com.android.application") }
android {
    namespace = "com.s23hype.iosvolume"
    compileSdk { version = release(36) }
    defaultConfig { applicationId = "com.s23hype.iosvolume"; minSdk = 35; targetSdk = 36; versionCode = 81; versionName = "0.9.21-beta" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { debug { isMinifyEnabled = false } }
}
dependencies { compileOnly("io.github.libxposed:api:102.0.0") }