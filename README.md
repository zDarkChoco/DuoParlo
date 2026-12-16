# DuoParlo

**DuoParlo** is an offline-first Android face-to-face translator app (Kotlin, Jetpack Compose, Material 3) designed for natural two-way conversations across languages with downloadable offline speech and translation packs.

## Highlights (v2.0)

- **Compact APK with On-Demand Language Downloads**: No huge bundled weights inside the APK. Open **Offline Languages & Voice** in-app to download only the speech engine and language packs you need — and delete them anytime to reclaim space:
  - **Speech Engines (Sherpa-ONNX)**:
    - **Whisper Base Multilingual (int8, ~153 MB, Recommended)** — strong recognition of non-native English accents and all supported languages.
    - **SenseVoice Multilingual (int8, ~226 MB)** — ultra-fast real-time transcription with punctuation for English, Chinese, and Japanese.
    - **Whisper Tiny Multilingual (int8, ~99 MB)** — compact all-language engine for smaller storage/RAM budgets.
  - **Translation Packs (Quantized Opus-MT via ONNX Runtime Mobile)**:
    - English ⇄ Chinese, Japanese, Indonesian, Spanish, French, German.
  - Once downloaded, all speech recognition and translation run **100% offline** with zero cloud APIs and zero TTS/audio playback.
- **Both Speaker Buttons on the User Side**: Both the **You** and **Local** speak buttons live in the bottom upright dock on the User's side so the other person never has to touch your phone.
- **Tap-to-Lock & Hold-to-Release**:
  - **Quick tap (< 350 ms)**: locks the mic hands-free; tap again to finish.
  - **Press & hold (≥ 350 ms)**: listens while held; release to finish.
- **Real-Time Live Translation & Conversation History**:
  - **User speaks**: immediately switches to 3/4 User view showing live speech + **real-time translation** on screen; on finish, appends to conversation history and smoothly flips to 3/4 Local (180° rotated) showing **both previous and new translations**.
  - **Local speaks**: tapping/holding the **Local** button immediately switches to 3/4 Local view showing **real-time Local speech recognition** facing the other person; on finish, appends to history and flips back to 3/4 User.
- **Improved Voice Capture**: Uses `AudioRecord` (16 kHz mono PCM16, `MIC` source) with live RMS metering, silence trimming, and gentle gain normalization for tabletop/soft voices.

## Building & Running Tests

```bash
bash scripts/download_deps.sh      # Fetches sherpa-onnx static-link AAR into app/libs/
bash scripts/download_models.sh    # Fetches test-only EN<->ZH Opus-MT models into .test-models/
./gradlew testDebugUnitTest        # Runs unit & ONNX inference tests
./gradlew assembleDebug            # Builds app/build/outputs/apk/debug/DuoParlo-debug.apk
```
