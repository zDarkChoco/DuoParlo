#!/usr/bin/env bash
set -euo pipefail

# Downloads quantized OPUS-MT EN<->ZH models into .test-models/ ONLY for JVM unit tests.
# Production APK does NOT bundle models in assets/; users download language packs on demand in-app.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MODELS_DIR="$ROOT_DIR/.test-models"

MT_EN_ZH_DIR="$MODELS_DIR/mt/en-zh"
MT_ZH_EN_DIR="$MODELS_DIR/mt/zh-en"

mkdir -p "$MT_EN_ZH_DIR" "$MT_ZH_EN_DIR"

is_valid_file() {
    local dest="$1"
    if [[ ! -s "$dest" ]]; then
        return 1
    fi
    case "$dest" in
        *.json)
            python3 -c "import json, sys; json.load(open(sys.argv[1], 'r', encoding='utf-8'))" "$dest" >/dev/null 2>&1
            ;;
        *.onnx)
            local size
            size=$(wc -c < "$dest")
            [[ "$size" -ge 1048576 ]]
            ;;
        *)
            [[ -s "$dest" ]]
            ;;
    esac
}

download_if_missing() {
    local url="$1"
    local dest="$2"

    if is_valid_file "$dest"; then
        echo "[skip] $dest already exists and is valid"
        return 0
    fi

    local tmp="${dest}.tmp"
    rm -f "$tmp"
    echo "[download] $url -> $dest"
    curl -fSL --retry 3 --retry-delay 2 -o "$tmp" "$url"
    mv "$tmp" "$dest"

    if ! is_valid_file "$dest"; then
        echo "[error] Downloaded file failed validation: $dest" >&2
        rm -f "$dest"
        return 1
    fi
}

EN_ZH_BASE="https://huggingface.co/Xenova/opus-mt-en-zh/resolve/main"
download_if_missing "$EN_ZH_BASE/onnx/encoder_model_quantized.onnx" "$MT_EN_ZH_DIR/encoder_model_quantized.onnx"
download_if_missing "$EN_ZH_BASE/onnx/decoder_model_merged_quantized.onnx" "$MT_EN_ZH_DIR/decoder_model_merged_quantized.onnx"
download_if_missing "$EN_ZH_BASE/source.spm" "$MT_EN_ZH_DIR/source.spm"
download_if_missing "$EN_ZH_BASE/vocab.json" "$MT_EN_ZH_DIR/vocab.json"
download_if_missing "$EN_ZH_BASE/config.json" "$MT_EN_ZH_DIR/config.json"

ZH_EN_BASE="https://huggingface.co/Xenova/opus-mt-zh-en/resolve/main"
download_if_missing "$ZH_EN_BASE/onnx/encoder_model_quantized.onnx" "$MT_ZH_EN_DIR/encoder_model_quantized.onnx"
download_if_missing "$ZH_EN_BASE/onnx/decoder_model_merged_quantized.onnx" "$MT_ZH_EN_DIR/decoder_model_merged_quantized.onnx"
download_if_missing "$ZH_EN_BASE/source.spm" "$MT_ZH_EN_DIR/source.spm"
download_if_missing "$ZH_EN_BASE/vocab.json" "$MT_ZH_EN_DIR/vocab.json"
download_if_missing "$ZH_EN_BASE/config.json" "$MT_ZH_EN_DIR/config.json"

echo "[ok] Test MT models downloaded and verified under $MODELS_DIR"
ls -lh "$MT_EN_ZH_DIR" "$MT_ZH_EN_DIR"
