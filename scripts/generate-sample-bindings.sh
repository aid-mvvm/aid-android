#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'EOF'
Usage: generate-sample-bindings.sh [--aid-mvvm-dir <path>] [--aid-mvvm-ref <commit>] [--out-dir <path>] [-h|--help]

Generate sample Kotlin bindings from the aid-mvvm sample-client-core crate.

Options:
  --aid-mvvm-dir <path>  Path to the aid-mvvm repository (or set AID_MVVM_DIR).
                          If not supplied, clone into <repo_root>/.generated/aid-mvvm.
  --aid-mvvm-ref <ref>   Tag or commit to check out when cloning (or set AID_MVVM_REF).
                          Default: 207c33a69f76c899d7dfdc498fba3ef1373d9de8 (pinned commit
                          containing the shared demo tour; no released tag contains it yet).
                          Ignored when --aid-mvvm-dir is supplied.
  --out-dir <path>       Output directory (default: <repo_root>/.generated/sample-bindings).
  -h, --help             Show this help message.
EOF
}

AID_MVVM_DIR="${AID_MVVM_DIR:-}"
DEFAULT_AID_MVVM_REF="207c33a69f76c899d7dfdc498fba3ef1373d9de8"
EXPECTED_AID_MVVM_COMMIT="207c33a69f76c899d7dfdc498fba3ef1373d9de8"
if [ -n "${AID_MVVM_REF:-}" ]; then
    AID_MVVM_REF_EXPLICIT=1
else
    AID_MVVM_REF_EXPLICIT=0
fi
AID_MVVM_REF="${AID_MVVM_REF:-$DEFAULT_AID_MVVM_REF}"
OUT_DIR=""

while [ $# -gt 0 ]; do
    case "$1" in
        --aid-mvvm-dir)
            if [ $# -lt 2 ]; then
                echo "error: --aid-mvvm-dir requires a path argument" >&2
                exit 1
            fi
            AID_MVVM_DIR="$2"
            shift 2
            ;;
        --aid-mvvm-dir=*)
            AID_MVVM_DIR="${1#*=}"
            shift
            ;;
        --aid-mvvm-ref)
            if [ $# -lt 2 ]; then
                echo "error: --aid-mvvm-ref requires a commit argument" >&2
                exit 1
            fi
            AID_MVVM_REF="$2"
            AID_MVVM_REF_EXPLICIT=1
            shift 2
            ;;
        --aid-mvvm-ref=*)
            AID_MVVM_REF="${1#*=}"
            AID_MVVM_REF_EXPLICIT=1
            shift
            ;;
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

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
REPO_ROOT=$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)

# Resolve a relative OUT_DIR against the caller's current directory before
# any step changes directory (e.g. generation runs from the crate dir).
if [ -n "$OUT_DIR" ] && [ "${OUT_DIR#/}" = "$OUT_DIR" ]; then
    OUT_DIR="$(pwd)/$OUT_DIR"
fi

if [ -z "$AID_MVVM_DIR" ]; then
    if ! command -v git >/dev/null 2>&1; then
        echo "error: git is not available on PATH" >&2
        exit 1
    fi
    AID_MVVM_DIR="$REPO_ROOT/.generated/aid-mvvm"
    if [ ! -d "$AID_MVVM_DIR/.git" ]; then
        echo "Cloning aid-mvvm into $AID_MVVM_DIR..."
        git clone https://github.com/aid-mvvm/aid-mvvm.git "$AID_MVVM_DIR"
    fi
    echo "Checking out aid-mvvm $AID_MVVM_REF..."
    git -C "$AID_MVVM_DIR" fetch origin "$AID_MVVM_REF"
    git -C "$AID_MVVM_DIR" checkout --detach FETCH_HEAD
    if [ "$AID_MVVM_REF_EXPLICIT" != "1" ] || [ "$AID_MVVM_REF" = "$DEFAULT_AID_MVVM_REF" ]; then
        actual_commit="$(git -C "$AID_MVVM_DIR" rev-parse HEAD)"
        if [ "$actual_commit" != "$EXPECTED_AID_MVVM_COMMIT" ]; then
            echo "error: aid-mvvm default pin $DEFAULT_AID_MVVM_REF resolved to $actual_commit, expected $EXPECTED_AID_MVVM_COMMIT" >&2
            exit 1
        fi
    fi
fi

if ! command -v cargo >/dev/null 2>&1; then
    echo "error: cargo is not available on PATH" >&2
    exit 1
fi

CRATE_DIR="$AID_MVVM_DIR/samples/sample-client-core"
if [ ! -f "$CRATE_DIR/Cargo.toml" ]; then
    echo "error: sample-client-core Cargo.toml not found: $CRATE_DIR/Cargo.toml" >&2
    exit 1
fi

if [ -z "$OUT_DIR" ]; then
    OUT_DIR="$REPO_ROOT/.generated/sample-bindings"
fi

echo "Building sample-client-core..."
cargo build --manifest-path "$CRATE_DIR/Cargo.toml" --lib --locked

TARGET_DIR="${CARGO_TARGET_DIR:-$CRATE_DIR/target}"
DEBUG_DIR="$TARGET_DIR/debug"

LIB_FILE=""
for candidate in libsample_client_core.so libsample_client_core.dylib libsample_client_core.dll; do
    if [ -f "$DEBUG_DIR/$candidate" ]; then
        LIB_FILE="$DEBUG_DIR/$candidate"
        break
    fi
done

if [ -z "$LIB_FILE" ]; then
    echo "error: built shared library not found under $DEBUG_DIR (looked for libsample_client_core.so, libsample_client_core.dylib, libsample_client_core.dll)" >&2
    exit 1
fi

echo "Generating bindings..."
(cd "$CRATE_DIR" && "$CRATE_DIR/scripts/generate-bindings.sh" --out-dir "$OUT_DIR/raw")

echo "Staging outputs into $OUT_DIR/kotlin and $OUT_DIR/lib..."
rm -rf "$OUT_DIR/kotlin" "$OUT_DIR/lib"
mkdir -p "$OUT_DIR/kotlin" "$OUT_DIR/lib"

if [ ! -d "$OUT_DIR/raw/kotlin" ]; then
    echo "error: generated Kotlin sources not found: $OUT_DIR/raw/kotlin" >&2
    exit 1
fi

# Copy all generated Kotlin sources, preserving package directories.
# Use tar when available for reliable dotfile/empty-dir handling, fall back to cp.
if command -v tar >/dev/null 2>&1; then
    (cd "$OUT_DIR/raw/kotlin" && tar -cf - .) | (cd "$OUT_DIR/kotlin" && tar -xf -)
else
    cp -R "$OUT_DIR/raw/kotlin/." "$OUT_DIR/kotlin/"
fi


for required in \
    "uniffi/aid_mvvm_core/aid_mvvm_core.kt" \
    "uniffi/aid_mvvm_router/aid_mvvm_router.kt" \
    "uniffi/sample_client_core/sample_client_core.kt"; do
    if [ ! -f "$OUT_DIR/kotlin/$required" ]; then
        echo "error: expected generated Kotlin file missing: $OUT_DIR/kotlin/$required" >&2
        exit 1
    fi
done

cp "$LIB_FILE" "$OUT_DIR/lib/"

TOUR_SRC="$AID_MVVM_DIR/samples/sample-client-core/fixtures/demo/demo_tour.json"
if [ -f "$TOUR_SRC" ]; then
    mkdir -p "$OUT_DIR/assets"
    cp "$TOUR_SRC" "$OUT_DIR/assets/demo_tour.json"
else
    rm -f "$OUT_DIR/assets/demo_tour.json"
    echo "warning: demo tour not found at $TOUR_SRC; continuing without staged tour" >&2
fi

if [ -d "$AID_MVVM_DIR/.git" ] && command -v git >/dev/null 2>&1; then
    git -C "$AID_MVVM_DIR" rev-parse HEAD > "$OUT_DIR/framework-commit" || true
fi

echo "Staged files:"
find "$OUT_DIR/kotlin" -type f | sort
find "$OUT_DIR/lib" -type f | sort
echo "Done: $OUT_DIR"
