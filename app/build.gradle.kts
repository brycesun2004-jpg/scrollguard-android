plugins { id("com.android.application") }
android {
    namespace = "cn.local.scrollguard"
    compileSdk = 36
    defaultConfig {
        applicationId = "cn.local.scrollguard"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "0.1.7"
        testInstrumentationRunner = "cn.local.scrollguard.CodecInstrumentation"
    }
    signingConfigs.getByName("debug") {
        storeFile = rootProject.file(".toolchain/keys/debug.keystore")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
