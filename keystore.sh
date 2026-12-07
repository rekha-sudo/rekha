#!/usr/bin/env bash
# Diary of AD signing helper.
#   ./keystore.sh            create the keystore if missing, print its fingerprints
#   ./keystore.sh build      build the signed release APK into dist/Diary-of-AD.apk
#   ./keystore.sh secrets    print the values to store as CI secrets (base64 keystore, passwords)
# The keystore (keystore/diary-of-ad.jks) and keystore.properties are git-ignored: keep them
# private and back them up. Losing the key means you can no longer update an installed app.
set -euo pipefail
cd "$(dirname "$0")"

KS_DIR=keystore
KS_FILE=$KS_DIR/diary-of-ad.jks
ALIAS=diaryofad
PROPS=keystore.properties

create() {
  mkdir -p "$KS_DIR"
  local pass
  pass=$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 20)
  keytool -genkeypair -keystore "$KS_FILE" -alias "$ALIAS" -keyalg RSA -keysize 2048 \
    -validity 36500 -storepass "$pass" -keypass "$pass" \
    -dname "CN=Diary of AD, OU=Mobile, O=Diary of AD, C=US" >/dev/null
  cat > "$PROPS" <<PROPS
storeFile=$KS_FILE
storePassword=$pass
keyAlias=$ALIAS
keyPassword=$pass
PROPS
  chmod 600 "$PROPS" "$KS_FILE"
  echo "Created $KS_FILE"
}

prop() { grep "^$1=" "$PROPS" | cut -d= -f2-; }

info() {
  echo "Package name: com.diaryofad.app"
  keytool -list -v -keystore "$KS_FILE" -alias "$ALIAS" -storepass "$(prop storePassword)" \
    | grep -E 'SHA1:|SHA256:|Valid from' | sed 's/^ *//'
  echo
  echo "Paste the package name and SHA1 into Google Cloud Console > APIs & Services > Credentials >"
  echo "Create credentials > OAuth client ID > Android. Enable the Google Drive API for the project."
}

[ -f "$KS_FILE" ] && [ -f "$PROPS" ] || create

case "${1:-info}" in
  info) info ;;
  build)
    ./gradlew --no-daemon assembleRelease
    mkdir -p dist
    cp app/build/outputs/apk/release/app-release.apk dist/Diary-of-AD.apk
    if command -v apksigner >/dev/null; then apksigner verify --print-certs dist/Diary-of-AD.apk | head -3; fi
    echo "dist/Diary-of-AD.apk"
    ;;
  secrets)
    echo "DIARY_KEYSTORE_B64=$(base64 -w0 "$KS_FILE")"
    echo "DIARY_KEYSTORE_PASSWORD=$(prop storePassword)"
    echo "DIARY_KEY_ALIAS=$(prop keyAlias)"
    echo "DIARY_KEY_PASSWORD=$(prop keyPassword)"
    ;;
  *) echo "usage: $0 [info|build|secrets]"; exit 1 ;;
esac
