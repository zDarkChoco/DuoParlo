# DuoParlo

**DuoParlo** is a fully offline Android face-to-face translator app (Kotlin, Jetpack Compose, Material 3) for two speakers conversing between **English** and **Chinese**, built with zero cloud APIs and zero TTS/audio playback.

## Highlights

- **Face-to-Face Split Screen**: Portrait-locked dual-pane layout where the **User** pane is upright at the bottom and the **Local** pane is rotated **180°** at the top.
  - Starts in a **3/4 User** / **1/4 Local** split.
  - Active 3/4 User pane has a top `English ⇄ Chinese` language swap bar, scrollable middle translation display, and bottom push-to-speak button.
  - Inactive 1/4 pane displays **only** a single centered push-to-speak button localized to that speaker's language (`"Push to speak"` / `"按住说话"`).
  - After either speaker releases push-to-speak and translation finishes, the layout smoothly animates to **3/4 for the listener** (displaying the translated text, with **no** language selector on the Local side) and **1/4 for the speaker**.
- **Strictly Offline Speech-to-Text**: Uses `AudioRecord` (16 kHz mono PCM16, reusable `ShortArray(2048)` buffer) feeding **Vosk** (`com.alphacephei:vosk-android:0.3.75`) small English (`vosk-model-small-en-us-0.15`) and Chinese (`vosk-model-small-cn-0.22`) models, keeping only one speech model loaded in RAM at a time.
- **Strictly Offline Neural Translation**: Uses quantized **Opus-MT (EN↔ZH)** models (`Helsinki-NLP/opus-mt-en-zh` and `Helsinki-NLP/opus-mt-zh-en` ONNX int8 conversions) running via **ONNX Runtime Mobile** (`com.microsoft.onnxruntime:onnxruntime-android:1.22.0`) with a pure-Kotlin SentencePiece Unigram tokenizer and merged-decoder KV caching.
- **Zero Cloud & Zero Audio Playback**: `AndroidManifest.xml` declares only `android.permission.RECORD_AUDIO` (no `INTERNET` permission) and no TTS or audio playback APIs are used anywhere.

## Project Structure

- `app/src/main/java/com/duoparlo/domain/` — Shared domain models (`Models.kt`), localized UI strings (`LocalizedStrings.kt`), and engine interfaces (`Engines.kt`).
- `app/src/main/java/com/duoparlo/ui/` — Material 3 theme (`Theme.kt`), split-screen layout (`DuoParloScreen.kt`), `SpeakerPane`, `PushToSpeakButton`, `LanguageSelectorBar`, `ModelSetupOverlay`, and `MicPermissionCard`.
- `app/src/main/java/com/duoparlo/assets/` — First-launch asset extractor (`AndroidModelAssetManager.kt`) with atomic staging and extraction progress reporting.
- `app/src/main/java/com/duoparlo/audio/` — Low-memory `AudioRecord` capture (`AudioRecordCaptureEngine.kt`).
- `app/src/main/java/com/duoparlo/ml/stt/` — Vosk recognizer wrapper (`VoskSpeechRecognizerEngine.kt`) and transcript parser/CJK space normalizer (`VoskTranscriptParser.kt`).
- `app/src/main/java/com/duoparlo/ml/mt/` — Pure-Kotlin SentencePiece parser (`SentencePieceModelParser.kt`), Marian Unigram tokenizer (`MarianTokenizer.kt`), and ONNX Runtime translator (`OpusMtTranslator.kt`).
- `app/src/main/java/com/duoparlo/state/` — Turn-switching state machine (`TranslatorStateMachine.kt`) and lifecycle wiring (`DuoParloViewModel.kt`, `MainActivity.kt`).
- `scripts/download_models.sh` — Idempotent script to populate `app/src/main/assets/models/`.

## Building & Running Tests

1. Download offline STT and translation models (if not already present under `app/src/main/assets/models/`):
   ```bash
   bash scripts/download_models.sh
   ```
2. Run unit tests (state machine, localized UI/layout specs, SentencePiece tokenizer, and end-to-end EN↔ZH ONNX inference):
   ```bash
   ./gradlew testDebugUnitTest
   ```
3. Build the installable debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/DuoParlo-debug.apk`

## Open-Source Models & Licenses

- **Vosk Android & Small EN/ZH Models**: Apache License 2.0 (`alphacephei.com/vosk`).
- **OPUS-MT EN↔ZH Models**: Language Technology Research Group at the University of Helsinki (`Helsinki-NLP/opus-mt-en-zh`, Apache-2.0; `Helsinki-NLP/opus-mt-zh-en`, CC-BY-4.0), converted to quantized ONNX (`Xenova/opus-mt-en-zh`, `Xenova/opus-mt-zh-en`).
- **ONNX Runtime**: MIT License.
