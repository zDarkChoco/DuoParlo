#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MODELS_DIR="$ROOT_DIR/app/src/main/assets/models"

STT_DIR="$MODELS_DIR/stt"
MT_EN_ZH_DIR="$MODELS_DIR/mt/en-zh"
MT_ZH_EN_DIR="$MODELS_DIR/mt/zh-en"

mkdir -p "$STT_DIR" "$MT_EN_ZH_DIR" "$MT_ZH_EN_DIR"

is_valid_file() {
    local dest="$1"
    if [[ ! -s "$dest" ]]; then
        return 1
    fi
    case "$dest" in
        *.zip)
            unzip -tq "$dest" >/dev/null 2>&1
            ;;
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

# 1. Vosk STT models (kept zipped in assets so APK stays smaller & assets extract cleanly)
download_if_missing \
    "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip" \
    "$STT_DIR/vosk-model-small-en-us-0.15.zip"

download_if_missing \
    "https://alphacephei.com/vosk/models/vosk-model-small-cn-0.22.zip" \
    "$STT_DIR/vosk-model-small-cn-0.22.zip"

# 2. OPUS-MT EN -> ZH
EN_ZH_BASE="https://huggingface.co/Xenova/opus-mt-en-zh/resolve/main"
download_if_missing "$EN_ZH_BASE/onnx/encoder_model_quantized.onnx" "$MT_EN_ZH_DIR/encoder_model_quantized.onnx"
download_if_missing "$EN_ZH_BASE/onnx/decoder_model_merged_quantized.onnx" "$MT_EN_ZH_DIR/decoder_model_merged_quantized.onnx"
download_if_missing "$EN_ZH_BASE/source.spm" "$MT_EN_ZH_DIR/source.spm"
download_if_missing "$EN_ZH_BASE/vocab.json" "$MT_EN_ZH_DIR/vocab.json"
download_if_missing "$EN_ZH_BASE/config.json" "$MT_EN_ZH_DIR/config.json"

# 3. OPUS-MT ZH -> EN
ZH_EN_BASE="https://huggingface.co/Xenova/opus-mt-zh-en/resolve/main"
download_if_missing "$ZH_EN_BASE/onnx/encoder_model_quantized.onnx" "$MT_ZH_EN_DIR/encoder_model_quantized.onnx"
download_if_missing "$ZH_EN_BASE/onnx/decoder_model_merged_quantized.onnx" "$MT_ZH_EN_DIR/decoder_model_merged_quantized.onnx"
download_if_missing "$ZH_EN_BASE/source.spm" "$MT_ZH_EN_DIR/source.spm"
download_if_missing "$ZH_EN_BASE/vocab.json" "$MT_ZH_EN_DIR/vocab.json"
download_if_missing "$ZH_EN_BASE/config.json" "$MT_ZH_EN_DIR/config.json"

echo "[ok] All offline DuoParlo STT and MT models downloaded and verified."
ls -lh "$STT_DIR" "$MT_EN_ZH_DIR" "$MT_ZH_EN_DIR"
