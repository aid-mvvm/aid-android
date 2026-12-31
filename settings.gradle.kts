pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "aid-android"

include(":aid-android")
include(":aid-android-compose")

if (file(".generated/sample-bindings/kotlin/uniffi/sample_client_core/sample_client_core.kt").exists()) {
    include(":sample-bindings-tests")
    include(":items-sample-app")
    project(":items-sample-app").projectDir = file("Examples/ItemsSampleApp")
}
