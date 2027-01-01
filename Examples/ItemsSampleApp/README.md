# Items Sample App

A Jetpack Compose sample app under `Examples/ItemsSampleApp`, with applicationId and namespace `com.aidmvvm.itemssample`.

It uses the shared items reference feature from the aid-mvvm sample client-core, through `ClientCoreStore` and `ClientCoreNavigation`. The sample bindings are generated from aid-mvvm commit `207c33a69f76c899d7dfdc498fba3ef1373d9de8`, which contains the shared demo tour. This sample pin does not change the library release pin described in [aid-mvvm v0.1.0](../../README.md#framework-release).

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

## Demo tour capture

Capture the demo tour with one command:

```bash
bash scripts/capture-demo-tour.sh --out-dir .generated/demo-media
```

It requires an Android SDK with emulator and platform-tools, a system image `system-images;android-34;google_apis;x86_64`, `adb`, `ffmpeg`/`ffprobe`, Python 3, and a connected emulator or permission to start one.

The command captures light and dark screenshots for the Android checkpoints, records `android-demo-tour.mp4` of the running app, and writes `manifest.json` with SHA-256 checksums, the framework commit, and the capturing repository commit. Capture uses a 1080x2400 display at 420 dpi, including when reusing a connected emulator, and restores the previous display settings afterward.

Media stays in the output directory and is uploaded as a workflow artifact. It is not committed.

Existing Robolectric screenshots via `AID_SCREENSHOT_DIR` remain available.

The manual workflow Demo capture can be dispatched only after it is on the default branch.

After review, a maintainer may copy the reviewed media and manifest to durable storage only after separate approval.
