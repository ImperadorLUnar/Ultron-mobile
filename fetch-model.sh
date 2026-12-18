#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
file=app/src/main/assets/voice.onnx
mkdir -p "$(dirname "$file")"
if [[ ! -f "$file" ]]; then
  curl --fail --location --retry 3 --proto '=https' \
    https://huggingface.co/Wespeaker/wespeaker-voxceleb-resnet34-LM/resolve/main/voxceleb_resnet34_LM.onnx -o "$file"
fi
echo "7bb2f06e9df17cdf1ef14ee8a15ab08ed28e8d0ef5054ee135741560df2ec068  $file" | sha256sum -c -

file=app/src/main/assets/vosk-model-small-pt-0.3.zip
if [[ ! -f "$file" ]]; then
  curl --fail --location --retry 3 --proto '=https' \
    https://alphacephei.com/vosk/models/vosk-model-small-pt-0.3.zip -o "$file"
fi
echo "6e1ce909032e1afa7a88e68a3d628ecafff302bdf195befab308826c395e93b7  $file" | sha256sum -c -
