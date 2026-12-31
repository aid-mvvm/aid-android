plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":aid-android"))
    implementation("net.java.dev.jna:jna:5.16.0")
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

sourceSets.named("main") {
    kotlin.srcDir(rootProject.file(".generated/sample-bindings/kotlin"))
}

tasks.test {
    useJUnitPlatform()
    systemProperty("jna.library.path", rootProject.file(".generated/sample-bindings/lib").absolutePath)
}
