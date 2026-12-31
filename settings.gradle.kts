rootProject.name = "aid-android"

include(":aid-android")

if (file(".generated/sample-bindings/kotlin/uniffi/sample_client_core/sample_client_core.kt").exists()) {
    include(":sample-bindings-tests")
}
