# DesiKaraoke AI Architecture

## Overview

**DesiKaraoke AI** is a 100% offline-first Android karaoke studio built with **Kotlin**, **Jetpack Compose**, **Media3**, **Room**, **WorkManager**, **ONNX Runtime Mobile**, and **Whisper.cpp JNI** (with built-in Hindi & Bhojpuri dialect post-processing).

## Core Separation of Pipelines

1. **Preparation Pipeline (Asynchronous, Resumable, Progress-tracked)**
   - **Media Ingestion (`core:media`, `core:storage`)**: Imports MP3, WAV, M4A, MP4, MKV via Android Storage Access Framework (no broad storage permissions), extracts and decodes audio to canonical 44.1 kHz Stereo PCM WAV (`AudioDecoder` / `VideoAudioExtractor` / `AudioNormalizer`).
   - **Vocal Separation (`core:ai` -> `MdxNetSeparator`)**: Runs chunked overlap-add STFT/ISTFT inference via `onnxruntime-android` (`UVR_MDXNET_KARA_2.onnx`) or a clean mid-side DSP fallback when a neural checkpoint has not yet been downloaded.
   - **Transcription (`core:ai` + `native/whisper-jni`)**: Resamples vocals to 16 kHz mono Float32 PCM and transcribes via `whisper.cpp` JNI (with voice-activity energy segmentation fallback when a GGML checkpoint isn't installed yet).
   - **Hindi & Bhojpuri Correction + Alignment (`core:ai`)**: Applies a user-editable Bhojpuri/Hindi/Hinglish lexicon aid (preserving regional vocabulary like `हमार`, `तोहार`, `बाड़ू`, `रउआ`, `काहे`, `हउ`) and generates word-level timestamps (`karaoke.json` + Enhanced LRC `[mm:ss.xx] <mm:ss.xx>word`).

2. **Playback & Live Singing Pipeline (Real-time, Lightweight)**
   - **Karaoke Player (`feature:karaoke-player`)**: Media3 ExoPlayer-backed instrumental playback with independent original-vocal blend toggle, pre-indexed binary-search word-level lyric highlighting, next-line preview, and key/pitch/tempo controls.
   - **Live Mic & Performance Recording (`core:media` -> `KaraokeMixerRecorder`)**: Low-latency `AudioRecord` + optional live headphone monitoring (`AudioTrack` / Oboe-ready path) with feedback protection warning, independent mic & instrumental gain, and offline WAV mix export.

## State Machine

```
IMPORTED -> EXTRACTING_AUDIO -> AUDIO_READY -> SEPARATING -> STEMS_READY
  -> TRANSCRIBING -> TRANSCRIPT_READY -> ALIGNING -> KARAOKE_READY
```
Each step persists intermediate artifacts under app-private `files/songs/<songId>/` and updates Room (`SongEntity`), enabling recovery after interruption.
