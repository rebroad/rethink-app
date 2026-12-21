#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 3 || ! -f $1 ]]; then
  echo "Usage: $0 APK s6|flip7 192.168.192.6:5555|192.168.192.7:5555" >&2
  exit 2
fi

APK=$(realpath "$1")
ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}
ADB_BIN=${ADB_BIN:-$ANDROID_HOME/platform-tools/adb}
ADB_SERVER_PORT=${ADB_SERVER_PORT:-5037}
TARGET=$2
ADB_SERIAL=$3

if [[ ! -x $ADB_BIN ]]; then
  echo "ADB not found at $ADB_BIN; set ADB_BIN or ANDROID_HOME." >&2
  exit 2
fi
if [[ ! $ADB_SERVER_PORT =~ ^[0-9]+$ ]]; then
  echo "ADB_SERVER_PORT must be a numeric TCP port: $ADB_SERVER_PORT" >&2
  exit 2
fi
case "$TARGET:$ADB_SERIAL" in
  s6:192.168.192.6:*) DEVICE_NAME=S6 ;;
  flip7:192.168.192.7:*) DEVICE_NAME=Flip7 ;;
  *) echo "Refusing mismatched ZeroTier target '$TARGET' at '$ADB_SERIAL'." >&2; exit 2 ;;
esac
if [[ ! $ADB_SERIAL =~ ^192\.168\.192\.[67]:[0-9]+$ ]]; then
  echo "Invalid ZeroTier ADB serial '$ADB_SERIAL'." >&2
  exit 2
fi

ADB_SERVER_ARGS=(-P "$ADB_SERVER_PORT")
adb() { "$ADB_BIN" "${ADB_SERVER_ARGS[@]}" "$@"; }

if ! adb devices | awk -v serial="$ADB_SERIAL" '$1 == serial && $2 == "device" { found = 1 } END { exit !found }'; then
  echo "Connecting to $DEVICE_NAME ADB at $ADB_SERIAL over ZeroTier..."
  adb connect "$ADB_SERIAL" || true
fi
if ! adb devices | awk -v serial="$ADB_SERIAL" '$1 == serial && $2 == "device" { found = 1 } END { exit !found }'; then
  echo "$DEVICE_NAME ADB is not ready at $ADB_SERIAL. Check its ZeroTier connectivity and Rethink's firewall rule for TCP/5555." >&2
  exit 1
fi

REMOTE_APK=/data/local/tmp/rethink-update.apk
REMOTE_LOG=/data/local/tmp/rethink-update.log
REMOTE_EXIT=/data/local/tmp/rethink-update.exit
LOCAL_SHA=$(sha256sum "$APK" | awk '{print $1}')

echo "Copying complete APK to $DEVICE_NAME before starting installation..."
adb -s "$ADB_SERIAL" push "$APK" "$REMOTE_APK"
REMOTE_SHA=$(adb -s "$ADB_SERIAL" shell sha256sum "$REMOTE_APK" | tr -d '\r' | awk '{print $1}')
if [[ $REMOTE_SHA != "$LOCAL_SHA" ]]; then
  echo "Staged APK checksum mismatch (host $LOCAL_SHA, $DEVICE_NAME $REMOTE_SHA)." >&2
  exit 1
fi

adb -s "$ADB_SERIAL" shell rm -f "$REMOTE_LOG" "$REMOTE_EXIT"
REMOTE_INSTALL_COMMAND="nohup sh -c 'pm install -r $REMOTE_APK > $REMOTE_LOG 2>&1; echo \$? > $REMOTE_EXIT' </dev/null >/dev/null 2>&1 &"
echo "APK staged and verified; starting Android's local package install. ZeroTier may disconnect now."
adb -s "$ADB_SERIAL" shell "$REMOTE_INSTALL_COMMAND"

RECONNECT_TIMEOUT=${RETHINK_INSTALL_RECONNECT_TIMEOUT:-180}
if [[ ! $RECONNECT_TIMEOUT =~ ^[0-9]+$ || $RECONNECT_TIMEOUT -lt 1 ]]; then
  echo "RETHINK_INSTALL_RECONNECT_TIMEOUT must be a positive number of seconds." >&2
  exit 2
fi
deadline=$((SECONDS + RECONNECT_TIMEOUT))
completed=0
while (( SECONDS < deadline )); do
  if adb devices | awk -v serial="$ADB_SERIAL" '$1 == serial && $2 == "device" { found = 1 } END { exit !found }' &&
      adb -s "$ADB_SERIAL" shell test -s "$REMOTE_EXIT" >/dev/null 2>&1; then
    completed=1
    break
  fi
  sleep 2
done

if (( ! completed )); then
  echo "The APK was staged and installation started, but ADB did not reconnect within ${RECONNECT_TIMEOUT}s. After ZeroTier returns, inspect $REMOTE_LOG and $REMOTE_EXIT on $DEVICE_NAME." >&2
  exit 1
fi

INSTALL_STATUS=$(adb -s "$ADB_SERIAL" shell cat "$REMOTE_EXIT" | tr -d '\r[:space:]')
INSTALL_LOG=$(adb -s "$ADB_SERIAL" shell cat "$REMOTE_LOG" | tr -d '\r')
if [[ $INSTALL_STATUS != 0 ]] || [[ $INSTALL_LOG != *Success* ]]; then
  printf '%s package installation failed (exit %s):\n%s\n' "$DEVICE_NAME" "$INSTALL_STATUS" "$INSTALL_LOG" >&2
  exit 1
fi
adb -s "$ADB_SERIAL" shell pm path com.celzero.bravedns
adb -s "$ADB_SERIAL" shell rm -f "$REMOTE_APK" "$REMOTE_LOG" "$REMOTE_EXIT"
echo "Rethink APK installed successfully on $DEVICE_NAME over ZeroTier ADB."
