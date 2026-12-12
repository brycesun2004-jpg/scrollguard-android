plugins { id("com.android.application") }
android {
    namespace = "cn.local.scrollfixture"
    compileSdk = 36
    defaultConfig { applicationId = "cn.local.scrollfixture"; minSdk = 26; targetSdk = 36; versionCode = 1; versionName = "1.0" }
    signingConfigs.getByName("debug") { storeFile = rootProject.file(".toolchain/keys/debug.keystore") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
