# DesiKaraoke AI

**Your music. Your language. Your stage.**

An offline-first AI karaoke studio for Android (Kotlin + Jetpack Compose + Media3 + ONNX Runtime Mobile + Whisper.cpp JNI), built with dedicated support for **Hindi** and **Bhojpuri**.

## Features Implemented

- **Local Media Import (SAF)**: Import MP3, WAV, M4A, MP4, and MKV files with no broad storage permissions.
- **Audio Extraction & Normalization**: `MediaExtractor` + `MediaCodec` pipeline decoding any supported audio/video stream into canonical **44.1 kHz Stereo PCM WAV**.
- **AI Vocal Separation (`core:ai`)**:
  - `VocalSeparator` abstraction with `MdxNetSeparator` (chunked STFT/ISTFT overlap-add inference via ONNX Runtime Mobile for `UVR_MDXNET_KARA_2.onnx`).
  - Built-in DSP mid-side vocal-attenuation fallback so separation works immediately offline even before downloading neural checkpoints.
- **Lyrics Transcription & Hindi/Bhojpuri Dialect Support**:
  - `whisper.cpp` JNI CMake bridge (`native/whisper-jni`) + 16 kHz mono resampling.
  - Language selector: Auto, Hindi (Devanagari), Bhojpuri (Devanagari), Bhojpuri (Roman), Hinglish.
  - User-editable **Bhojpuri & Hindi vocabulary lexicon** (`हमार`, `तोहार`, `बाड़ू`, `हउ`, `काहे`, `रउआ`, etc.) to preserve regional dialect instead of over-normalizing to standard Hindi.
  - Forced/aligned word-level timestamps (`karaoke.json`) + Enhanced LRC (`[mm:ss.xx] <mm:ss.xx>word`) and TXT import/export.
- **Interactive Lyrics Editor**: Edit lines/words, paste pre-written lyrics and auto-sync or use **Tap-to-Sync** timing mode, shift timestamps, and export LRC/TXT.
- **Karaoke Player & Live Mic Mixer**:
  - Media3 ExoPlayer synchronized instrumental playback with original-vocal blend toggle.
  - Pre-indexed binary-search word-level highlighting + next-line preview + key/pitch/tempo controls.
  - Low-latency `AudioRecord` microphone capture with optional headphone monitoring, feedback guard warning, independent mic/music gains, and WAV performance recording/export.
- **On-Demand Model Manager**: Download and delete AI checkpoints (`models/catalog.json`) in app-private storage.
- **Background Processing**: WorkManager + Foreground notification pipeline with explicit resumable state machine (`IMPORTED -> ... -> KARAOKE_READY`).

## Project Modules

- `:app` — Main Android application, navigation, DI, and Material 3 screens.
- `:core:common` — Dispatchers, `AppResult`, and shared models.
- `:core:storage` — App-private song, stem, lyrics, recording, and model storage + SAF export helpers.
- `:core:database` — Room database (`SongEntity`, `ProcessingJobEntity`, `RecordingSessionEntity`, `ModelMetadataEntity`).
- `:core:media` — `VideoAudioExtractor`, `AudioDecoder`, `AudioNormalizer`, `AudioPlayerManager`, and `KaraokeMixerRecorder`.
- `:core:ai` — `ModelManager`, `MdxNetSeparator` (ONNX Runtime), `WhisperTranscriber`, `BhojpuriLanguageCorrector`, `LyricsAligner`, `LrcCodec`.
- `:native:whisper-jni` — CMake + C++ JNI bridge for `whisper.cpp`.

## Documentation

- [Verification Report](docs/VERIFICATION_REPORT.md) — Fact-checked audit of `idea.txt` and `execution plan.txt`.
- [Architecture](docs/ARCHITECTURE.md) — Pipeline and state machine details.
