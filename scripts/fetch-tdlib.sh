#!/usr/bin/env bash
# Mengunduh TDLib prebuilt yang sama dengan yang dipakai CI versi web (arm64-v8a).
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p app/libs app/src/main/jniLibs/arm64-v8a
curl -fSL "https://raw.githubusercontent.com/ganjarboy033/lib/main/classes3.jar" -o app/libs/classes3.jar
curl -fSL "https://raw.githubusercontent.com/ganjarboy033/lib/main/libtdjni.so" -o app/src/main/jniLibs/arm64-v8a/libtdjni.so
ls -lh app/libs app/src/main/jniLibs/arm64-v8a
