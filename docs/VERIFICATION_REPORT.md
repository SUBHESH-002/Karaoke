# Verification Report: `idea.txt` & `execution plan.txt`

This document records the technical verification of all claims, repositories, models, dependencies, and code snippets found in `idea.txt` and `execution plan.txt` prior to implementing **DesiKaraoke AI**.

---

## 1. Open-Source Reference Projects

| Claimed Project | Verification Status | Findings |
|---|---|---|
| `sempogi/Android-Karaoke` (KaraokeHD) | **Verified** | Real GitHub repository. Offline Android karaoke player supporting MP3/MIDI/KAR, vocal separation, enhanced LRC creation, low-latency mic monitoring, and scoring. License/stability must still be audited before code reuse. |
| `TheJorseman/KaraokIAndroid` | **Unverified / Not Found** | Public web & GitHub searches returned no repository matching `TheJorseman/KaraokIAndroid` (while `TheJorseman` exists for unrelated projects like `DataMining`, `CDMX-MUSEOS`, `CloneCharter`). Do **not** rely on it as an existing reference codebase. |
| `Murem` (`com.musicremover.app`) | **Verified** | Real MIT-licensed F-Droid / IzzySoft Android app (`Ignema/youtube-music-remover`) using ONNX vocal/music separation. Designed primarily to strip background music and retain voices; lacks full lyrics generation & karaoke player workflow, matching `idea.txt`. |
| `singhouse/singhouse` | **Verified** | Real GNU AGPL-3.0 open-source desktop karaoke suite (Windows/macOS/Linux only, not Android) with vocal separation and synchronized lyric generation. |

---

## 2. AI Models, Licensing & Runtime Claims

| Component | Verification Status | Findings |
|---|---|---|
| `FFmpegKit` (`arthenica/ffmpeg-kit`) | **Verified Warning** | `idea.txt` correctly warns not to assume `FFmpegKit` is maintained — `arthenica/ffmpeg-kit` was officially archived/retired and Maven artifacts were removed. Alternatives are Android `MediaExtractor`/`MediaCodec` (used here with zero-dependency overhead) or community-maintained forks (`dev.ffmpegkit-maintained`). |
| `masszhou/mdxnet` & `UVR_MDXNET_KARA_2.onnx` (~53 MB) | **Verified with Caveat** | KUIELab-MDX-Net ONNX weights exist on Hugging Face mirrors (`masszhou/mdxnet`, `Politrees/UVR_resources`, etc.) around ~53 MB. Many mirrors tag MIT, though upstream `TRvlvr/model_repo` removed explicit `LICENSE` files from weight buckets — commercial redistribution requires explicit license auditing. |
| `StemSplit/demucs-onnx` | **Verified** | Real repository exporting `htdemucs_ft` to ONNX for PyTorch-free `onnxruntime` inference on mobile/desktop/web. |
| `ggml-org/whisper.cpp` | **Verified** | Real MIT-licensed C/C++ implementation with official `examples/whisper.android` JNI pattern. |
| `QwenLM/Qwen3-ASR` & `Qwen3-ForcedAligner-0.6B` | **Verified** | `Qwen3-ASR` (0.6B / 1.7B) supports 52 languages/dialects including Hindi (`hi`) and singing/BGM audio, but does **not** list Bhojpuri. `Qwen3-ForcedAligner-0.6B` covers only 11 primary languages and excludes Hindi — confirming `execution plan.txt`'s warning not to commit to it for Hindi alignment. |

---

## 3. Android Dependency & Hardware Verification

- **Compose BOM `2026.12.00`**: Verified current (aligns with Compose `1.13.1` and Material 3 `1.5.0`). **Important catch:** `execution plan.txt` suggested `compileSdk = 36` alongside `Compose BOM 2026.12.00`, but AGP AAR metadata checks confirm Compose `1.13.1` / Material 3 `1.5.0` / `core-ktx 1.19.0` require **`compileSdk = 37`** and **`AGP 9.1.0+`**. The project is therefore configured with `AGP 9.1.0` and `compileSdk = 37`.
- **Activity Compose `1.13.0`**: Verified current stable.
- **Media3 `1.11.1`**: Verified current stable.
- **ONNX Runtime Android**: `execution plan.txt` listed `1.28.x candidate`; latest stable on Maven Central is **`1.31.0`** (`com.microsoft.onnxruntime:onnxruntime-android:1.31.0`).
- **Oboe**: Latest stable is **`1.11.0`** (AAudio support from `minSdk 27` / Android 8.1+ confirmed).
- **Room**: **`2.8.5`** (`androidx.room`) or `3.0.3` (`androidx.room3`). Using Room `2.8.5` with KSP keeps standard AndroidX Room APIs clean.
- **WorkManager**: **`2.12.0`**, **Hilt**: **`2.60.1`**, **AGP**: **`9.1.0`**, **Gradle**: **`9.3.1`**, **Kotlin**: **`2.2.10`**, **KSP**: **`2.3.6`**.
- **Hardware Spec Discrepancy**: `idea.txt` assumed a "Motorola Edge 50 Fusion with Android 16", which `execution plan.txt` rightly corrected as unconfirmed. The app therefore implements device-RAM-aware model tier recommendations and chunked overlap-add inference.

---

## 4. Bugs Identified in `execution plan.txt` Snippets (Fixed in Implementation)

1. **`MediaFormat.KEY_MAX_INPUT_SIZE` NPE in `VideoAudioExtractor`**: Calling `format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)` without checking `format.containsKey(...)` throws `NullPointerException` on many real MP4 streams. Fixed with safe `containsKey` guard and fallback buffer sizing.
2. **`MediaMuxer` Codec Limitation**: Raw remuxing with `MediaMuxer(MUXER_OUTPUT_MPEG_4)` fails for MP4s containing unsupported audio tracks (e.g. MP3, PCM, AC3) or odd container tracks. Fixed by implementing a full `MediaExtractor` + `MediaCodec` PCM decode pipeline to canonical **44.1 kHz Stereo PCM WAV** alongside fast remuxing when appropriate.
3. **`ImportViewModel` Context Leak & Missing Extension**: `execution plan.txt` passes raw `Context` into `ViewModel` and drops file extensions (`import_${timestamp}`). Fixed using `@ApplicationContext` / Hilt injection, persistable URI permission handling, extension preservation, and `MediaMetadataRetriever` duration/title extraction.
