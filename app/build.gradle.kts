plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "ru.pak"
    compileSdk = 35
    defaultConfig { applicationId = "ru.pak"; minSdk = 30; targetSdk = 35; versionCode = 1; versionName = "1.0" }
    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
