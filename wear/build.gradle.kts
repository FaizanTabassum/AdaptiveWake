plugins {
    id("com.android.application") version "8.10.1"
    id("org.jetbrains.kotlin.android") version "2.2.21"
}

android {
    namespace = "dev.adaptivewake"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.adaptivewake"
        minSdk = 30
        targetSdk = 36
        versionCode = 10
        versionName = "0.8.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        create("stages") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".stage"
            versionNameSuffix = "-stages"
        }
    }
    sourceSets.getByName("main").java.srcDirs("../shared", "../common/java")
}

dependencies {
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
}

kotlin { jvmToolchain(17) }
