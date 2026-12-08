plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.kbd.asr"; compileSdk = 34
    defaultConfig { minSdk = 26; consumerProguardFiles("consumer-rules.pro") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    api("com.alphacephei:vosk-android:0.3.47")      // тянет JNA (aar) + libvosk.so
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
