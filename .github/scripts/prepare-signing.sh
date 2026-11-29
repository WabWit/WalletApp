#!/usr/bin/env bash
# Turns the signing secrets into a keystore file and keystore.properties for Gradle.
# Reads ANDROID_KEYSTORE_BASE64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS and
# ANDROID_KEY_PASSWORD. Writes "release=true|false" to the step output. Prints no secrets.
set -euo pipefail

if [ -z "${ANDROID_KEYSTORE_BASE64:-}" ]; then
  echo "::notice title=No signing key::ANDROID_KEYSTORE_BASE64 is not available, so the release build is skipped. The debug APK is signed with a temporary key and cannot update an installed app."
  echo "release=false" >> "$GITHUB_OUTPUT"
  exit 0
fi

for name in ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS ANDROID_KEY_PASSWORD; do
  if [ -z "${!name:-}" ]; then
    echo "::error::ANDROID_KEYSTORE_BASE64 is set but $name is missing. See Signing in the README."
    exit 1
  fi
done

# Outside the checkout, so it can never be committed or uploaded with the build reports.
export KEYSTORE_FILE="${RUNNER_TEMP:?}/walletapp-release.jks"
umask 077
if ! printf '%s' "$ANDROID_KEYSTORE_BASE64" | tr -d '[:space:]' | base64 --decode > "$KEYSTORE_FILE" ||
  [ ! -s "$KEYSTORE_FILE" ]; then
  echo "::error::ANDROID_KEYSTORE_BASE64 is not valid base64. See Signing in the README."
  exit 1
fi

python3 - <<'PYTHON'
import os


def escaped(value):
    """A value as java.util.Properties reads it back unchanged."""
    value = value.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")
    return "\\" + value if value[:1] in (" ", "\t", "\f") else value


settings = {
    "storeFile": "KEYSTORE_FILE",
    "storePassword": "ANDROID_KEYSTORE_PASSWORD",
    "keyAlias": "ANDROID_KEY_ALIAS",
    "keyPassword": "ANDROID_KEY_PASSWORD",
}
with open("keystore.properties", "w", encoding="utf-8") as out:
    for name, variable in settings.items():
        out.write(f"{name}={escaped(os.environ[variable])}\n")
PYTHON

echo "release=true" >> "$GITHUB_OUTPUT"
