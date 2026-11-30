plugins { id("com.android.application") }
android {
    namespace = "com.s23hype.iosvolume"
    compileSdk { version = release(36) }
    defaultConfig { applicationId = "com.s23hype.iosvolume"; minSdk = 36; targetSdk = 36; versionCode = 34; versionName = "0.6.4-alpha" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { debug { isMinifyEnabled = false } }
}
dependencies { compileOnly("io.github.libxposed:api:102.0.0") }