#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
LIBS_DIR="$ROOT_DIR/app/libs"
AAR_VERSION="2.0.3"
AAR_NAME="sherpa-onnx-static-link-onnxruntime-${AAR_VERSION}.aar"
AAR_PATH="$LIBS_DIR/$AAR_NAME"
AAR_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v${AAR_VERSION}/${AAR_NAME}"

mkdir -p "$LIBS_DIR"

if [[ -s "$AAR_PATH" ]] && unzip -tq "$AAR_PATH" >/dev/null 2>&1; then
    echo "[skip] $AAR_PATH already exists and is valid"
    exit 0
fi

TMP_PATH="${AAR_PATH}.tmp"
rm -f "$TMP_PATH"
echo "[download] $AAR_URL -> $AAR_PATH"
curl -fSL --retry 3 --retry-delay 2 -o "$TMP_PATH" "$AAR_URL"
mv "$TMP_PATH" "$AAR_PATH"

if ! unzip -tq "$AAR_PATH" >/dev/null 2>&1; then
    echo "[error] Downloaded AAR failed zip verification: $AAR_PATH" >&2
    rm -f "$AAR_PATH"
    exit 1
fi

echo "[ok] Sherpa-ONNX static-link AAR ready:"
ls -lh "$AAR_PATH"
