#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'EOF'
Usage: scripts/capture-demo-tour.sh [--out-dir <path>] [-h|--help]

Capture the Android demo tour and write a demo media manifest.

Output directory defaults to .generated/demo-media (or AID_DEMO_MEDIA_DIR).
Run from the repository root. Never uses /tmp.
EOF
}

OUT_DIR="${AID_DEMO_MEDIA_DIR:-.generated/demo-media}"

while [ $# -gt 0 ]; do
    case "$1" in
        --out-dir)
            if [ $# -lt 2 ]; then
                echo "error: --out-dir requires a path argument" >&2
                exit 1
            fi
            OUT_DIR="$2"
            shift 2
            ;;
        --out-dir=*)
            OUT_DIR="${1#*=}"
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "error: unknown argument: $1" >&2
            usage >&2
            exit 1
            ;;
    esac
done

if [ -z "$OUT_DIR" ]; then
    echo "error: output directory must not be empty" >&2
    exit 1
fi

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
REPO_ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)
cd "$REPO_ROOT"

EMULATOR_PID=""
DISPLAY_OVERRIDE_APPLIED=0
PREV_SIZE_OVERRIDE=""
PREV_DENSITY_OVERRIDE=""

cleanup_on_exit() {
    if [ "$DISPLAY_OVERRIDE_APPLIED" = "1" ]; then
        if [ -n "$PREV_SIZE_OVERRIDE" ]; then
            adb shell wm size "$PREV_SIZE_OVERRIDE" >/dev/null 2>&1 || true
        else
            adb shell wm size reset >/dev/null 2>&1 || true
        fi
        if [ -n "$PREV_DENSITY_OVERRIDE" ]; then
            adb shell wm density "$PREV_DENSITY_OVERRIDE" >/dev/null 2>&1 || true
        else
            adb shell wm density reset >/dev/null 2>&1 || true
        fi
    fi
    if [ -n "${EMULATOR_PID:-}" ]; then
        kill "$EMULATOR_PID" 2>/dev/null || true
    fi
}
trap cleanup_on_exit EXIT

FRAMEWORK_DIR="${AID_MVVM_DIR:-.generated/aid-mvvm}"
BINDINGS_DIR=".generated/sample-bindings"
JNI_DIR=".generated/android-jni"
PACKAGE_NAME="com.aidmvvm.itemssample"
CAPTURE_DIR_NAME="demo-capture"
EXTERNAL_CAPTURE_DIR="/sdcard/Android/data/${PACKAGE_NAME}/files/${CAPTURE_DIR_NAME}"

mkdir -p "$OUT_DIR" "$JNI_DIR"

# Generate sample bindings so the demo tour asset is staged.
scripts/generate-sample-bindings.sh

TOUR_JSON="$BINDINGS_DIR/assets/demo_tour.json"
if [ ! -f "$TOUR_JSON" ]; then
    TOUR_JSON="$FRAMEWORK_DIR/samples/sample-client-core/fixtures/demo/demo_tour.json"
fi
if [ ! -f "$TOUR_JSON" ]; then
    echo "error: staged demo tour not found: $BINDINGS_DIR/assets/demo_tour.json" >&2
    exit 1
fi

extract_aar_jni() {
    local aar_path="$1"
    python3 - "$aar_path" "$JNI_DIR" <<'PY'
import sys
import zipfile
from pathlib import Path

aar_path = Path(sys.argv[1])
jni_dir = Path(sys.argv[2])
if not aar_path.is_file():
    raise SystemExit(f"error: AAR not found: {aar_path}")
with zipfile.ZipFile(aar_path) as archive:
    for name in archive.namelist():
        parts = Path(name).parts
        if len(parts) == 3 and parts[0] == "jni" and parts[2] == "libsample_client_core.so":
            target = jni_dir / parts[1] / "libsample_client_core.so"
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(name))
PY
}

if [ -n "${AID_SAMPLE_AAR:-}" ]; then
    extract_aar_jni "$AID_SAMPLE_AAR"
elif [ -x "$FRAMEWORK_DIR/samples/sample-client-core/scripts/package-android-aar.sh" ] || [ -f "$FRAMEWORK_DIR/samples/sample-client-core/scripts/package-android-aar.sh" ]; then
    AAR_DIR="$REPO_ROOT/.generated/android-aar"
    mkdir -p "$AAR_DIR"
    (cd "$FRAMEWORK_DIR/samples/sample-client-core" && bash scripts/package-android-aar.sh --out-dir "$AAR_DIR")
    AAR_FILE=$(find "$AAR_DIR" -type f -name '*.aar' -print -quit)
    if [ -z "$AAR_FILE" ]; then
        echo "error: package-android-aar.sh did not produce an AAR under $AAR_DIR" >&2
        exit 1
    fi
    extract_aar_jni "$AAR_FILE"
else
    echo "error: no AID_SAMPLE_AAR set and no package-android-aar.sh found in $FRAMEWORK_DIR/samples/sample-client-core/scripts/" >&2
    exit 1
fi

if [ ! -f "$JNI_DIR/x86_64/libsample_client_core.so" ]; then
    echo "error: x86_64 libsample_client_core.so is missing under $JNI_DIR" >&2
    exit 1
fi

# Build installable debug and androidTest APKs containing the native library.
if [ -x "./gradlew" ]; then
    GRADLE_CMD=(./gradlew)
else
    GRADLE_CMD=(gradle)
fi
"${GRADLE_CMD[@]}" :items-sample-app:assembleDebug :items-sample-app:assembleDebugAndroidTest

DEBUG_APK=$(find . -path '*/build/outputs/apk/debug/*.apk' -type f -print -quit)
TEST_APK=$(find . -path '*/build/outputs/apk/androidTest/debug/*.apk' -type f -print -quit)
if [ -z "$DEBUG_APK" ]; then
    echo "error: debug APK not found under build/outputs/apk/debug" >&2
    exit 1
fi
if [ -z "$TEST_APK" ]; then
    echo "error: androidTest APK not found under build/outputs/apk/androidTest/debug" >&2
    exit 1
fi

command -v adb >/dev/null 2>&1 || { echo "error: adb is not available on PATH" >&2; exit 1; }

device_connected() {
    adb devices 2>/dev/null | awk 'NR > 1 && $2 == "device" { found = 1 } END { exit !found }'
}

if ! device_connected; then
    SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
    if [ -z "$SDK_DIR" ]; then
        echo "error: no device connected and neither ANDROID_HOME nor ANDROID_SDK_ROOT is set" >&2
        exit 1
    fi
    SYSTEM_IMAGE_DIR="$SDK_DIR/system-images/android-34/google_apis/x86_64"
    if [ ! -d "$SYSTEM_IMAGE_DIR" ]; then
        echo "error: required system image not installed: system-images;android-34;google_apis;x86_64 (looked for $SYSTEM_IMAGE_DIR)" >&2
        exit 1
    fi
    if ! "$SDK_DIR/emulator/emulator" -list-avds 2>/dev/null | grep -qx 'aid-demo'; then
        if ! command -v avdmanager >/dev/null 2>&1 && [ ! -x "$SDK_DIR/cmdline-tools/latest/bin/avdmanager" ] && [ ! -x "$SDK_DIR/tools/bin/avdmanager" ]; then
            echo "error: avdmanager not found under $SDK_DIR; cannot create AVD aid-demo" >&2
            exit 1
        fi
        if [ -x "$SDK_DIR/cmdline-tools/latest/bin/avdmanager" ]; then
            AVD_MANAGER=("$SDK_DIR/cmdline-tools/latest/bin/avdmanager")
        elif [ -x "$SDK_DIR/tools/bin/avdmanager" ]; then
            AVD_MANAGER=("$SDK_DIR/tools/bin/avdmanager")
        else
            AVD_MANAGER=(avdmanager)
        fi
        "${AVD_MANAGER[@]}" create avd -n aid-demo -k "system-images;android-34;google_apis;x86_64" --force
    fi
    AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
    AVD_CONFIG="$AVD_HOME/aid-demo.avd/config.ini"
    if [ -f "$AVD_CONFIG" ]; then
        python3 - "$AVD_CONFIG" <<'PY'
import sys
from pathlib import Path

config_path = Path(sys.argv[1])
desired = {
    "hw.lcd.width": "1080",
    "hw.lcd.height": "2400",
    "hw.lcd.density": "420",
}
lines = config_path.read_text(encoding="utf-8").splitlines()
seen = set()
updated = []
for line in lines:
    key = line.split("=", 1)[0].strip() if "=" in line else None
    if key in desired:
        updated.append(f"{key}={desired[key]}")
        seen.add(key)
    else:
        updated.append(line)
for key, value in desired.items():
    if key not in seen:
        updated.append(f"{key}={value}")
config_path.write_text("\n".join(updated) + "\n", encoding="utf-8")
PY
    fi
    EMULATOR_ARGS=(
        "$SDK_DIR/emulator/emulator" -avd aid-demo
        -skin 1080x2400
        -no-window -no-audio -no-snapshot
        -gpu swiftshader_indirect
    )
    if [ ! -r /dev/kvm ] || [ ! -w /dev/kvm ]; then
        EMULATOR_ARGS+=(-accel off)
    fi
    "${EMULATOR_ARGS[@]}" &
    EMULATOR_PID=$!
fi

echo "Waiting for sys.boot_completed..."
for _ in $(seq 1 120); do
    if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
        break
    fi
    sleep 2
done
if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != "1" ]; then
    echo "error: device did not complete boot" >&2
    exit 1
fi

# Apply a fixed phone display, including when reusing a connected emulator.
PREV_SIZE_OVERRIDE=$(adb shell wm size 2>/dev/null | tr -d '\r' | awk -F': ' '/^Override size:/ {print $2; exit}' || true)
PREV_DENSITY_OVERRIDE=$(adb shell wm density 2>/dev/null | tr -d '\r' | awk -F': ' '/^Override density:/ {print $2; exit}' || true)
adb shell wm size 1080x2400
adb shell wm density 420
DISPLAY_OVERRIDE_APPLIED=1
sleep 2

# Repeatable demo status bar.
apply_demo_status_bar() {
    adb shell settings put global sysui_demo_allowed 1
    adb shell am broadcast -a com.android.systemui.demo -e command enter
    adb shell am broadcast -a com.android.systemui.demo -e command clock -e clock 1200
    adb shell am broadcast -a com.android.systemui.demo -e command battery -e battery_level 100 -e plugged false
    adb shell am broadcast -a com.android.systemui.demo -e command notifications -e notifications hidden
    adb shell am broadcast -a com.android.systemui.demo -e command wifi -e wifi full -e wifi_signal 4
    adb shell am broadcast -a com.android.systemui.demo -e command mobile -e mobile full -e mobile_signal 4 -e mobile_type "4G"
}
apply_demo_status_bar

adb install -r "$DEBUG_APK"
adb install -r "$TEST_APK"

# Expected Android checkpoints from the staged tour JSON.
EXPECTED_MARKERS_FILE="$OUT_DIR/.expected-markers"
python3 - "$TOUR_JSON" "$EXPECTED_MARKERS_FILE" <<'PY'
import json
import sys
from pathlib import Path

tour = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
markers = []
for scene in tour.get("scenes", []):
    if "android" not in scene.get("platforms", []):
        continue
    for checkpoint in scene.get("checkpoints", []):
        markers.append(f"{scene['id']}-{checkpoint['id']}")
Path(sys.argv[2]).write_text("\n".join(markers) + ("\n" if markers else ""), encoding="utf-8")
PY

capture_theme() {
    local theme="$1"
    local night_value="$2"
    local is_light="$3"

    adb shell cmd uimode night "$night_value"
    sleep 1
    apply_demo_status_bar
    adb shell rm -rf "$EXTERNAL_CAPTURE_DIR"

    local screenrecord_pid=""
    if [ "$is_light" = "1" ]; then
        adb shell screenrecord --time-limit 40 /sdcard/android-demo-tour.mp4 &
        screenrecord_pid=$!
    fi

    local test_log="$OUT_DIR/test-${theme}.log"
    adb shell am instrument -w -e class com.aidmvvm.itemssample.DemoTourUiTest -e AID_CAPTURE_DIR "$CAPTURE_DIR_NAME" "$PACKAGE_NAME.test/androidx.test.runner.AndroidJUnitRunner" > "$test_log" 2>&1 &
    local test_pid=$!

    declare -A captured=()
    while kill -0 "$test_pid" 2>/dev/null; do
        while IFS= read -r marker; do
            [ -n "$marker" ] || continue
            if [ -n "${captured[$marker]:-}" ]; then
                continue
            fi
            if marker_output=$(adb shell "ls '$EXTERNAL_CAPTURE_DIR/$marker.ready'" 2>&1) && ! printf '%s' "$marker_output" | grep -q "No such file"; then
                adb exec-out screencap -p > "$OUT_DIR/android-${marker}-${theme}.png"
                if [ -s "$OUT_DIR/android-${marker}-${theme}.png" ]; then
                    adb shell rm -f "$EXTERNAL_CAPTURE_DIR/$marker.ready"
                    captured["$marker"]=1
                fi
            fi
        done < "$EXPECTED_MARKERS_FILE"
        sleep 0.2
    done
    wait "$test_pid" || true

    if [ "$is_light" = "1" ] && [ -n "$screenrecord_pid" ]; then
        kill -INT "$screenrecord_pid" 2>/dev/null || true
        wait "$screenrecord_pid" 2>/dev/null || true
        adb shell pkill -INT screenrecord 2>/dev/null || true
        sleep 1
        adb pull /sdcard/android-demo-tour.mp4 "$OUT_DIR/android-demo-tour.mp4"
    fi

    if ! grep -q 'OK' "$test_log"; then
        echo "error: instrumentation test did not report OK ($theme)" >&2
        cat "$test_log" >&2
        exit 1
    fi
    if grep -q 'FAILURES' "$test_log"; then
        echo "error: instrumentation test reported FAILURES ($theme)" >&2
        cat "$test_log" >&2
        exit 1
    fi

    while IFS= read -r marker; do
        [ -n "$marker" ] || continue
        if [ ! -s "$OUT_DIR/android-${marker}-${theme}.png" ]; then
            echo "error: missing expected Android checkpoint screenshot: android-${marker}-${theme}.png" >&2
            exit 1
        fi
    done < "$EXPECTED_MARKERS_FILE"
}

capture_theme light no 1
capture_theme dark yes 0

if [ ! -s "$OUT_DIR/android-demo-tour.mp4" ]; then
    echo "error: video not captured: $OUT_DIR/android-demo-tour.mp4" >&2
    exit 1
fi

command -v ffprobe >/dev/null 2>&1 || { echo "error: ffprobe is not available on PATH" >&2; exit 1; }
VIDEO_PROBE=$(ffprobe -v error -select_streams v:0 -show_entries format=duration -show_entries stream=width,height -of json "$OUT_DIR/android-demo-tour.mp4")
read -r VIDEO_DURATION VIDEO_WIDTH VIDEO_HEIGHT <<EOF
$(python3 -c 'import json,sys; d=json.load(sys.stdin); s=d["streams"][0]; print(d["format"]["duration"], s["width"], s["height"])' <<< "$VIDEO_PROBE")
EOF
python3 - "$VIDEO_DURATION" <<'PY'
import sys
duration = float(sys.argv[1])
if not 20 <= duration <= 40:
    raise SystemExit(f"error: video duration {duration} is outside 20-40 seconds")
PY

python3 scripts/write-demo-manifest.py \
    --tour "$TOUR_JSON" \
    --media-dir "$OUT_DIR" \
    --platform android \
    --video-duration "$VIDEO_DURATION" \
    --video-width "$VIDEO_WIDTH" \
    --video-height "$VIDEO_HEIGHT"

VALIDATOR="$FRAMEWORK_DIR/samples/sample-client-core/scripts/validate_demo_media.py"
if [ ! -f "$VALIDATOR" ]; then
    echo "error: framework validator not found: $VALIDATOR" >&2
    exit 1
fi
python3 "$VALIDATOR" "$OUT_DIR/manifest.json" --media-dir "$OUT_DIR" --tour "$TOUR_JSON"

echo "Demo media written to: $OUT_DIR"
