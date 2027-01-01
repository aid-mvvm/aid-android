# Items Sample App

A Jetpack Compose sample app under `Examples/ItemsSampleApp`, with applicationId and namespace `com.aidmvvm.itemssample`.

It uses the shared items reference feature from the aid-mvvm sample client-core in [aid-mvvm v0.1.0](../../README.md#framework-release), through `ClientCoreStore` and `ClientCoreNavigation`.

## What it shows

- The items list, detail, loading, empty, and error states.
- Opening the detail screen from `aid://items/detail?id=item-2`.

`BundledSampleTransport` returns bundled JSON bytes, so the sample needs no network.

## Generated bindings

Generated bindings are not committed. Generate them, then run the sample tests:

```bash
bash scripts/generate-sample-bindings.sh
./gradlew :items-sample-app:testDebugUnitTest
```

The module is included only after sample bindings are generated.

## Tests

Tests run on the JVM with Robolectric and the host native library. No emulator is required.

Set `AID_SCREENSHOT_DIR` to write light and dark list and detail screenshots.

Building an installable APK for a device also needs the native library built for the Android ABIs.
