#!/bin/bash
# Installs the Android SDK (platform 34 + build-tools 35.0.0) so ./build.sh works in cloud sessions.
set -euo pipefail

if [ "${CLAUDE_CODE_REMOTE:-}" != "true" ]; then
  exit 0
fi

cd "${CLAUDE_PROJECT_DIR:-.}"

ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
BT_VER=35.0.0
CMDLINE_URL=https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip

# Re-run only if this script changed or the SDK is missing (hash file lives inside the SDK dir).
hashes="$ANDROID_HOME/.session-start.sha256"
if ! sha256sum --check --status "$hashes" 2>/dev/null || [ ! -x "$ANDROID_HOME/build-tools/$BT_VER/aapt2" ]; then
  rm -f "$hashes"
  tmp="$(mktemp -d)"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  curl -fsSL -o "$tmp/cmdline.zip" "$CMDLINE_URL"
  unzip -qo "$tmp/cmdline.zip" -d "$tmp/x"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$tmp/x/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf "$tmp"
  SDKM="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
  yes | "$SDKM" --licenses > /dev/null 2>&1 || true
  "$SDKM" "platforms;android-34" "build-tools;$BT_VER" > /dev/null
  sha256sum .claude/hooks/session-start.sh > "$hashes"
fi

if [ -n "${CLAUDE_ENV_FILE:-}" ]; then
  echo "export ANDROID_HOME=\"$ANDROID_HOME\"" >> "$CLAUDE_ENV_FILE"
fi
