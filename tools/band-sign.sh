#!/usr/bin/env bash
# Writes band/sign/{debug,release}/{private,certificate}.pem from the Android keystore, so the .rpk and the APK
# share one certificate (Xiaomi interconnect rejects messages otherwise).
# Usage: WRISTNAV_KEYSTORE=... WRISTNAV_STORE_PASSWORD=... WRISTNAV_KEY_ALIAS=... WRISTNAV_KEY_PASSWORD=... tools/band-sign.sh
set -euo pipefail
: "${WRISTNAV_KEYSTORE:?}" "${WRISTNAV_STORE_PASSWORD:?}" "${WRISTNAV_KEY_ALIAS:?}" "${WRISTNAV_KEY_PASSWORD:?}"

root="$(cd "$(dirname "$0")/.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
export P12_PASS="$WRISTNAV_KEY_PASSWORD"

keytool -importkeystore -noprompt \
  -srckeystore "$WRISTNAV_KEYSTORE" -srcstorepass "$WRISTNAV_STORE_PASSWORD" \
  -srcalias "$WRISTNAV_KEY_ALIAS" -srckeypass "$WRISTNAV_KEY_PASSWORD" \
  -destkeystore "$tmp/key.p12" -deststoretype PKCS12 -deststorepass "$P12_PASS" -destkeypass "$P12_PASS" >/dev/null

for kind in debug release; do
  out="$root/band/sign/$kind"
  mkdir -p "$out"
  openssl pkcs12 -in "$tmp/key.p12" -passin env:P12_PASS -nodes -nocerts -out "$out/private.pem"
  openssl pkcs12 -in "$tmp/key.p12" -passin env:P12_PASS -nokeys -clcerts -out "$out/certificate.pem"
  chmod 600 "$out/private.pem"
done
echo "Wrote band signing files to $root/band/sign/"
