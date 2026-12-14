$ErrorActionPreference = "Stop"
$targetDir = Join-Path $PSScriptRoot "..\native\whisper-jni\src\main\cpp\third_party\whisper.cpp"
if (Test-Path $targetDir) {
    Write-Host "whisper.cpp already present at $targetDir"
    exit 0
}
New-Item -ItemType Directory -Force -Path (Split-Path $targetDir) | Out-Null
# Pinned release tag v1.7.4 of ggml-org/whisper.cpp for reproducible Android JNI builds
git clone --depth 1 --branch v1.7.4 https://github.com/ggml-org/whisper.cpp.git $targetDir
Write-Host "whisper.cpp cloned successfully. Rebuild the Android project to enable native GGML transcription."
