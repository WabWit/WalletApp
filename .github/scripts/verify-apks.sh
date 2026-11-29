#!/usr/bin/env bash
# Prints each built APK's applicationId and signer certificate, and checks permissions.
# With RELEASE=true both APKs must exist and share one applicationId and one signer.
set -euo pipefail

tools="$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n 1)"
summary="${GITHUB_STEP_SUMMARY:-/dev/null}"

apks=(app/build/outputs/apk/debug/app-debug.apk)
if [ "${RELEASE:-false}" = true ]; then
  apks+=(app/build/outputs/apk/release/app-release.apk)
fi

first=""
for apk in "${apks[@]}"; do
  echo "== $apk"
  certificates="$("$tools/apksigner" verify --print-certs "$apk")"
  echo "$certificates"
  signer="$(sed -n 's/^.*certificate SHA-256 digest: //p' <<< "$certificates" | sort -u)"
  if [ -z "$signer" ]; then
    echo "::error::No signing certificate found in $apk"
    exit 1
  fi
  id="$("$tools/aapt2" dump packagename "$apk")"
  echo "applicationId: $id"
  echo "Signer SHA-256: $signer"
  echo "- \`$(basename "$apk")\` (\`$id\`) signer SHA-256: \`$signer\`" >> "$summary"

  permissions="$("$tools/aapt2" dump permissions "$apk")"
  echo "$permissions"
  if grep -E 'android\.permission\.(INTERNET|ACCESS_NETWORK_STATE|POST_NOTIFICATIONS)' <<< "$permissions"; then
    echo "::error::A forbidden permission is present in $apk"
    exit 1
  fi

  if [ -z "$first" ]; then
    first="$id $signer"
  elif [ "$first" != "$id $signer" ]; then
    echo "::error::The debug and release APKs differ in applicationId or signing key"
    exit 1
  fi
done

if [ "${RELEASE:-false}" != true ]; then
  echo "Signed with a temporary debug key; this APK cannot update an installed app." >> "$summary"
fi
