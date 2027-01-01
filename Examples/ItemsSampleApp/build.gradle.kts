plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.aidmvvm.itemssample"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aidmvvm.itemssample"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        jvmToolchain(17)
    }

    sourceSets {
        getByName("main") {
            kotlin.srcDir(rootProject.file(".generated/sample-bindings/kotlin"))
            assets.srcDir(rootProject.file(".generated/sample-bindings/assets"))
        }
        getByName("test") {
            kotlin.srcDir(rootProject.file(".generated/sample-bindings/kotlin"))
        }
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("jna.library.path", rootProject.file(".generated/sample-bindings/lib").absolutePath)
}

dependencies {
    implementation(project(":aid-android"))
    implementation(project(":aid-android-compose"))
    implementation("net.java.dev.jna:jna:5.16.0")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    testImplementation(composeBom)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.7.6")
    testImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
