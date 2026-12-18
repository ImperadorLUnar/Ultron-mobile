#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${ANDROID_HOME:?Defina ANDROID_HOME}"
tools="$ANDROID_HOME/build-tools/35.0.0"
input=app/build/outputs/apk/release/app-release-unsigned.apk
out="${OUTPUT_DIR:-dist}"
mkdir -p "$out"
if [[ -z "${SIGNING_FILE:-}" ]]; then
  work="$(mktemp -d)"
  trap 'rm -f "$work/ultron.p12"; rmdir "$work"' EXIT
  SIGNING_FILE="$work/ultron.p12"
  if [[ -n "${SIGNING_STORE_BASE64:-}" ]]; then
    printf '%s' "$SIGNING_STORE_BASE64" | base64 --decode > "$SIGNING_FILE"
  else
    echo "::warning::Assinatura temporária. Para atualizar sem desinstalar, configure os segredos de assinatura."
    export SIGNING_PASSWORD="$(openssl rand -hex 32)"
    keytool -genkeypair -keystore "$SIGNING_FILE" -storetype PKCS12 \
      -storepass:env SIGNING_PASSWORD -alias ultron -keyalg RSA -keysize 3072 \
      -validity 10000 -dname "CN=Ultron Mobile"
  fi
fi
: "${SIGNING_PASSWORD:?Defina SIGNING_PASSWORD}"
"$tools/apksigner" sign --ks "$SIGNING_FILE" --ks-key-alias ultron \
  --ks-pass env:SIGNING_PASSWORD --out "$out/Ultron-Mobile.apk" "$input"
if [[ -n "${VOICE_TEST_APK:-}" ]]; then
  "$tools/apksigner" sign --ks "$SIGNING_FILE" --ks-key-alias ultron \
    --ks-pass env:SIGNING_PASSWORD --out "$out/VoiceTest.apk" "$VOICE_TEST_APK"
  "$tools/apksigner" verify "$out/VoiceTest.apk"
fi
cd "$out"
"$tools/apksigner" verify --verbose --print-certs Ultron-Mobile.apk
"$tools/zipalign" -c -P 16 4 Ultron-Mobile.apk
sha256sum Ultron-Mobile.apk > SHA256SUMS
