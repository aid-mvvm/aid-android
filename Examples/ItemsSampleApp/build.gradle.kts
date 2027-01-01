import java.io.File
import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val jnaAndroid by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
            jniLibs.srcDir(rootProject.file(".generated/android-jni"))
        }
        getByName("test") {
            kotlin.srcDir(rootProject.file(".generated/sample-bindings/kotlin"))
        }
    }
}

tasks.withType<Test>().configureEach {
    systemProperty("jna.library.path", rootProject.file(".generated/sample-bindings/lib").absolutePath)
}

val jnaAndroidLibOutput = rootProject.file(".generated/android-jni")
val jnaAndroidStamp = rootProject.file(".generated/android-jni/.jna-android-extracted")

val extractJnaAndroidLib by tasks.register("extractJnaAndroidLib") {
    group = "build setup"
    description = "Extract libjnidispatch.so from the Android JNA AAR into the jniLibs directory."
    inputs.files(jnaAndroid)
    outputs.file(jnaAndroidStamp)
    outputs.files(File(jnaAndroidLibOutput, "x86_64/libjnidispatch.so"))
    doLast {
        jnaAndroid.files.filter { it.name.endsWith(".aar") }.forEach { aar ->
            zipTree(aar)
                .matching { include("jni/*/libjnidispatch.so") }
                .forEach { file ->
                    val abi = file.parentFile.name
                    val dest = File(jnaAndroidLibOutput, "$abi/libjnidispatch.so")
                    dest.parentFile.mkdirs()
                    file.copyTo(dest, overwrite = true)
                }
        }
        val x86_64Lib = File(jnaAndroidLibOutput, "x86_64/libjnidispatch.so")
        if (!x86_64Lib.isFile) {
            throw GradleException("Failed to extract libjnidispatch.so for x86_64 from the Android JNA AAR: $x86_64Lib does not exist")
        }
        jnaAndroidStamp.parentFile.mkdirs()
        jnaAndroidStamp.writeText("extracted\n")
    }
}

tasks.matching {
    (it.name.startsWith("merge") && it.name.contains("JniLib")) ||
        it.name == "preBuild" ||
        it.name.matches(Regex("^pre.*Build$")) ||
        it.name.startsWith("package")
}.configureEach {
    dependsOn(extractJnaAndroidLib)
}


dependencies {
    implementation(project(":aid-android"))
    implementation(project(":aid-android-compose"))
    implementation("net.java.dev.jna:jna:5.16.0")
    jnaAndroid("net.java.dev.jna:jna:5.16.0@aar")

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

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Align Espresso with the cached androidx.test 1.6.2 set: the Compose BOM
    // otherwise resolves espresso-core 3.5.0, whose espresso-idling-resource
    // 3.5.0 / jsr305 2.0.2 artifacts are not available offline.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.0")
    androidTestImplementation("androidx.test.espresso:espresso-idling-resource:3.6.0")
}
