plugins { id("com.android.application") }
android {
    namespace = "com.s23hype.iosvolume"
    compileSdk { version = release(37) }
    defaultConfig { applicationId = "com.s23hype.iosvolume"; minSdk = 36; targetSdk = 37; versionCode = 1; versionName = "0.1.0-alpha" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { debug { isMinifyEnabled = false } }
}
dependencies { compileOnly("io.github.libxposed:api:102.0.0") }