plugins {
    id("com.android.application") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.2.21"
}

android {
    namespace = "dev.adaptivewake.phone"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.adaptivewake.stage"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.4.0-stages"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").java.srcDir("../shared")
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.sleepcycle.sdk:sdk-android:1.5.3")
}
