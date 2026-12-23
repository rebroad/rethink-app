#!/usr/bin/env bash
set -euo pipefail

TMPDIR=$(realpath -m "${TMPDIR:-/var/tmp/rethink-app-build-tmp}")
mkdir -p "$TMPDIR"
export TMPDIR

ROOT=$(cd "$(dirname "$0")/.." && pwd -P)
if [[ "$ROOT" == /mnt/kingston/@home/* ]] && command -v cpto >/dev/null 2>&1; then
  SOURCE_REL=${ROOT#/mnt/kingston/@home/}
  BUILD_ROOT=${BUILD_ROOT:-/var/tmp/builds/${SOURCE_REL}.build}
  RETHINK_SOURCE_COMMIT=$(git -C "$ROOT" rev-parse HEAD)
  RETHINK_GIT_VERSION=$(git -C "$ROOT" describe --tags --always)
  export RETHINK_SOURCE_COMMIT RETHINK_GIT_VERSION
  cpto "$ROOT" "$BUILD_ROOT"
  cd "$BUILD_ROOT"
  exec "$BUILD_ROOT/scripts/build-android.sh" "$@"
fi
JAVA_CANDIDATES=("${JAVA_HOME:-}" /opt/jdks/temurin-17 /opt/jdks/* /usr/lib/jvm/* "$HOME"/.jdks/* "$HOME"/.local/opt/*)
JAVA_HOME=
for candidate in "${JAVA_CANDIDATES[@]}"; do
  [[ -x "$candidate/bin/java" && -x "$candidate/bin/javac" ]] || continue
  java_major=$("$candidate/bin/java" -version 2>&1 | sed -n '1s/.*version "\([0-9]*\).*/\1/p')
  if [[ "$java_major" == 17 ]]; then
    JAVA_HOME=$(realpath "$candidate")
    break
  fi
done
ANDROID_HOME=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-"$HOME/Android/Sdk"}}
TMPDIR=${TMPDIR:-/var/tmp/rethink-app-build-tmp}
mkdir -p "$TMPDIR"
export TMPDIR
if [[ -z ${JAVA_TOOL_OPTIONS:-} ]]; then
  export JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$TMPDIR"
else
  export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Djava.io.tmpdir=$TMPDIR"
fi
INSTALL=0
INSTALL_TARGET=both
RUN_TESTS=1

while (($#)); do
  case "$1" in
    --install) INSTALL=1 ;;
    --install-target)
      (($# >= 2)) || { echo "--install-target requires s6 or flip7" >&2; exit 2; }
      INSTALL=1
      INSTALL_TARGET=$2
      shift
      ;;
    --skip-tests) RUN_TESTS=0 ;;
    -h|--help)
      echo "Usage: $0 [--install] [--install-target s6|flip7|both] [--skip-tests]"
      echo "--install targets both phones by default; --install-target selects one or both."
      echo "--skip-tests builds and optionally installs without running focused unit tests."
      exit 0
      ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
  shift
done
if [[ -n "$INSTALL_TARGET" && "$INSTALL_TARGET" != s6 && "$INSTALL_TARGET" != flip7 && "$INSTALL_TARGET" != both ]]; then
  echo "Invalid install target '$INSTALL_TARGET'; expected s6, flip7, or both." >&2
  exit 2
fi
if [[ -z "$JAVA_HOME" ]]; then
  echo "JDK 17 not found; run scripts/install-jdk17.sh or set JAVA_HOME to a JDK 17 installation." >&2
  exit 2
fi
if [[ ! -f "$ANDROID_HOME/platform-tools/adb" && ! -d "$ANDROID_HOME/platforms" ]]; then
  echo "Android SDK not found at $ANDROID_HOME; set ANDROID_HOME." >&2
  exit 2
fi

export JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

# Firestack's n2 branch is the source of truth for the ZeroTier datapath.
# Refresh it before every app build and always compile the local AAR from that
# exact commit; never silently fall back to a published or stale artifact.
FIRESTACK_SOURCE=${FIRESTACK_SOURCE_DIR:-$HOME/src/firestack}
FIRESTACK_BUILD=${FIRESTACK_BUILD_DIR:-/var/tmp/builds/rebroad/src/firestack.build}
FIRESTACK_AAR=${FIRESTACK_AAR:-$FIRESTACK_BUILD/build/intra/tun2socks.aar}
FIRESTACK_BUILD_LOG="$TMPDIR/firestack-build.log"

if [[ ! -d "$FIRESTACK_SOURCE/.git" ]]; then
  echo "Firestack source checkout not found: $FIRESTACK_SOURCE" >&2
  exit 2
fi
if [[ $(git -C "$FIRESTACK_SOURCE" branch --show-current) != n2 ]]; then
  echo "Firestack checkout must be on branch n2: $FIRESTACK_SOURCE" >&2
  exit 2
fi
if [[ -n $(git -C "$FIRESTACK_SOURCE" status --porcelain) ]]; then
  echo "Firestack checkout has local changes; refusing to update it: $FIRESTACK_SOURCE" >&2
  exit 2
fi
git -C "$FIRESTACK_SOURCE" fetch origin n2
git -C "$FIRESTACK_SOURCE" merge --ff-only origin/n2
FIRESTACK_COMMIT=$(git -C "$FIRESTACK_SOURCE" rev-parse origin/n2)
if [[ $(git -C "$FIRESTACK_SOURCE" rev-parse HEAD) != "$FIRESTACK_COMMIT" ]]; then
  echo "Firestack n2 checkout is not at origin/n2 ($FIRESTACK_COMMIT)" >&2
  exit 2
fi
if ! FIRESTACK_GO_ROOT=$(cd "$FIRESTACK_SOURCE" && GOTOOLCHAIN=auto go env GOROOT); then
  echo "Could not select the Go toolchain required by the latest Firestack branch." >&2
  exit 2
fi
if [[ ! -x "$FIRESTACK_GO_ROOT/bin/go" ]]; then
  echo "Firestack Go toolchain is missing its go binary: $FIRESTACK_GO_ROOT" >&2
  exit 2
fi

if ! command -v cpto >/dev/null 2>&1 || ! command -v make >/dev/null 2>&1; then
  echo "Both cpto and make are required to build the latest Firestack AAR." >&2
  exit 2
fi
if ! cpto "$FIRESTACK_SOURCE" "$FIRESTACK_BUILD" >"$FIRESTACK_BUILD_LOG" 2>&1; then
  tail -n 80 "$FIRESTACK_BUILD_LOG" >&2
  exit 1
fi
FIRESTACK_AAR_COMMIT_FILE="$FIRESTACK_AAR.firestack-commit"
if [[ -s "$FIRESTACK_AAR" && -f "$FIRESTACK_AAR_COMMIT_FILE" && \
      $(<"$FIRESTACK_AAR_COMMIT_FILE") == "$FIRESTACK_COMMIT" ]]; then
  echo "Reusing Firestack AAR verified for origin/n2 $FIRESTACK_COMMIT"
else
  rm -f "$FIRESTACK_AAR" "$FIRESTACK_AAR_COMMIT_FILE" \
    "$FIRESTACK_BUILD/bin/gomobile" "$FIRESTACK_BUILD/bin/go-patch-overlay" \
    "$FIRESTACK_BUILD/build/overlay.json"
  if ! PATH="$FIRESTACK_GO_ROOT/bin:$PATH" GOTOOLCHAIN=local \
    make -C "$FIRESTACK_BUILD" BUILDDIR="$FIRESTACK_BUILD/build" \
    COMMIT_ID="${FIRESTACK_COMMIT:0:8}" intra >>"$FIRESTACK_BUILD_LOG" 2>&1; then
    tail -n 100 "$FIRESTACK_BUILD_LOG" >&2
    exit 1
  fi
  if [[ ! -s "$FIRESTACK_AAR" ]]; then
    echo "Firestack build did not produce an AAR: $FIRESTACK_AAR" >&2
    exit 1
  fi
  printf '%s\n' "$FIRESTACK_COMMIT" >"$FIRESTACK_AAR_COMMIT_FILE"
  echo "Built Firestack AAR from origin/n2 $FIRESTACK_COMMIT"
fi

SDK_AAR="$ROOT/app/build/generated/zerotier-sdk/zerotier-sdk.aar"
SDK_BUILD_LOG="$TMPDIR/zerotier-sdk-build.log"
if ! bash "$ROOT/scripts/build-zerotier-sdk.sh" >"$SDK_BUILD_LOG" 2>&1; then
  tail -n 80 "$SDK_BUILD_LOG" >&2
  exit 1
fi
CLI_BINARY=${ZEROTIER_CLI_BINARY:-$ROOT/app/build/generated/zerotier-cli/zerotier-cli}
CLI_BUILD_LOG="$TMPDIR/zerotier-cli-build.log"
if [[ -z ${ZEROTIER_CLI_BINARY:-} ]]; then
  if ! bash "$ROOT/scripts/build-zerotier-cli.sh" >"$CLI_BUILD_LOG" 2>&1; then
    tail -n 80 "$CLI_BUILD_LOG" >&2
    exit 1
  fi
fi
if [[ ! -f "$CLI_BINARY" ]]; then
  echo "ZeroTier CLI binary not found: $CLI_BINARY" >&2
  exit 2
fi

GRADLE_ZEROTIER_ARGS=(-PzerotierSdkAar="$SDK_AAR")
if [[ $(cat "$FIRESTACK_AAR_COMMIT_FILE") != "$FIRESTACK_COMMIT" ]]; then
  echo "Firestack AAR provenance does not match origin/n2 $FIRESTACK_COMMIT" >&2
  exit 1
fi
GRADLE_ZEROTIER_ARGS+=("-PfirestackRepo=local" "-PfirestackAar=$FIRESTACK_AAR" "-PfirestackCommit=$FIRESTACK_COMMIT")

"$ROOT/gradlew" :app:assembleFdroidFullDebug "${GRADLE_ZEROTIER_ARGS[@]}" --no-daemon --no-configuration-cache --console=plain

TEST_STATUS=0
if (( RUN_TESTS )); then
  "$ROOT/gradlew" :app:testFdroidFullDebugUnitTest \
    --tests 'com.celzero.bravedns.zerotier.*' \
    --tests 'com.celzero.bravedns.control.*' \
    --tests 'com.celzero.bravedns.tunnel.TunDnsManagerTest' \
    --tests 'com.celzero.bravedns.adapter.SummaryStatsEndpointLabelTest' \
    --tests 'com.celzero.bravedns.database.ConnectionTrackerDAOTest' \
    "${GRADLE_ZEROTIER_ARGS[@]}" --no-daemon --no-configuration-cache --max-workers=1 --console=plain || TEST_STATUS=$?
else
  echo "Skipping focused unit tests by request."
fi

if (( INSTALL )); then
  ADB_SERVER_PORT_OVERRIDE=${ADB_SERVER_PORT_OVERRIDE:-${ADB_SERVER_PORT:-}}
  if [[ "$INSTALL_TARGET" == both ]]; then
    INSTALL_TARGETS=(s6 flip7)
  else
    INSTALL_TARGETS=("$INSTALL_TARGET")
  fi
  for INSTALL_TARGET in "${INSTALL_TARGETS[@]}"; do
  ANDROID_ABI=${ANDROID_ABI:-arm64-v8a}
  APK="$ROOT/app/build/outputs/apk/fdroidFull/debug/app-fdroid-full-${ANDROID_ABI}-debug.apk"
  if [[ ! -f "$APK" ]]; then
    echo "Expected APK not found: $APK" >&2
    exit 1
  fi
  ADB_BIN=${ADB_BIN:-$ANDROID_HOME/platform-tools/adb}
  if [[ ! -x "$ADB_BIN" ]]; then ADB_BIN=$(command -v adb || true); fi
  if [[ -z "$ADB_BIN" || ! -x "$ADB_BIN" ]]; then
    echo "ADB not found; install Android platform-tools or set ADB_BIN." >&2
    exit 2
  fi
  if [[ "$INSTALL_TARGET" == s6 ]]; then
    DEFAULT_ADB_SERVER_PORT=15042
    EXPECTED_USB_SERIAL=0216028096231403
    ZEROTIER_SERIAL=192.168.192.6:5555
  else
    DEFAULT_ADB_SERVER_PORT=5037
    EXPECTED_USB_SERIAL=R5CY92SPL0K
    ZEROTIER_SERIAL=192.168.192.7:5555
  fi
  if [[ -n "$ADB_SERVER_PORT_OVERRIDE" ]]; then
    if [[ ! "$ADB_SERVER_PORT_OVERRIDE" =~ ^[0-9]+$ ]]; then
      echo "ADB_SERVER_PORT must be a numeric TCP port: $ADB_SERVER_PORT_OVERRIDE" >&2
      exit 2
    fi
    ADB_SERVER_PORTS=("$ADB_SERVER_PORT_OVERRIDE")
  else
    ADB_SERVER_PORTS=()
    SS_BIN=${SS_BIN:-$(command -v ss || true)}
    if [[ -n "$SS_BIN" && -x "$SS_BIN" ]]; then
      mapfile -t ADB_SERVER_PORTS < <("$SS_BIN" -H -ltnp 2>/dev/null | awk '
        index($0, "users:((\"adb\"") {
          port = $4
          sub(/^.*:/, "", port)
          if (port ~ /^[0-9]+$/) print port
        }
      ' | sort -nu)
    fi
    if [[ ! " ${ADB_SERVER_PORTS[*]} " == *" ${DEFAULT_ADB_SERVER_PORT} "* ]]; then
      ADB_SERVER_PORTS+=("$DEFAULT_ADB_SERVER_PORT")
    fi
  fi

  ADB_SERIAL=
  ADB_SERVER_PORT=
  for candidate_port in "${ADB_SERVER_PORTS[@]}"; do
    if [[ ! "$candidate_port" =~ ^[0-9]+$ ]]; then
      echo "Invalid ADB server TCP port: $candidate_port" >&2
      exit 2
    fi
    while read -r serial state details; do
      if [[ "$serial" == "$EXPECTED_USB_SERIAL" && "$state" == "device" && "$details" == *usb:* ]]; then
        ADB_SERIAL=$serial
        ADB_SERVER_PORT=$candidate_port
        break
      fi
    done < <("$ADB_BIN" -P "$candidate_port" devices -l | tail -n +2)
    [[ -n "$ADB_SERIAL" ]] && break
  done

  if [[ -z "$ADB_SERIAL" ]]; then
    echo "Target $INSTALL_TARGET is not USB-connected; trying its ZeroTier ADB route..."
    ADB_SERVER_PORT=${ADB_SERVER_PORT_OVERRIDE:-$DEFAULT_ADB_SERVER_PORT}
    ADB_BIN="$ADB_BIN" ADB_SERVER_PORT="$ADB_SERVER_PORT" \
      bash "$ROOT/scripts/install-apk-over-zerotier.sh" "$APK" "$INSTALL_TARGET" "$ZEROTIER_SERIAL"
    continue
  fi

  USB_SSH_TARGET=${ADB_SSH_TARGET:-$INSTALL_TARGET}
  # This identifies the known host key only; SSH traffic uses USB ADB forwarding.
  if [[ "$INSTALL_TARGET" == s6 ]]; then
    DEFAULT_SSH_HOSTKEY_ALIAS=s6
  else
    DEFAULT_SSH_HOSTKEY_ALIAS='[192.168.192.7]:8022'
  fi
  USB_SSH_HOSTKEY_ALIAS=${ADB_SSH_HOSTKEY_ALIAS:-$DEFAULT_SSH_HOSTKEY_ALIAS}
  ADB_SSH_CONFIG=${ADB_SSH_CONFIG:-$HOME/.ssh/config}
  SSH_OPTIONS=()
  if [[ -f "$ADB_SSH_CONFIG" ]]; then SSH_OPTIONS=(-F "$ADB_SSH_CONFIG"); fi
  REMOTE_CLI=${REMOTE_CLI:-/data/data/com.termux/files/usr/tmp/zerotier-cli}
  REMOTE_RETHINKCTL=${REMOTE_RETHINKCTL:-/data/data/com.termux/files/usr/tmp/rethinkctl}

  ADB_SERVER_ARGS=(-P "$ADB_SERVER_PORT")
  echo "Installing $APK over USB ADB ($ADB_SERIAL) via server $ADB_SERVER_PORT..."
  "$ADB_BIN" "${ADB_SERVER_ARGS[@]}" -s "$ADB_SERIAL" install -r "$APK"
  "$ADB_BIN" "${ADB_SERVER_ARGS[@]}" -s "$ADB_SERIAL" shell pm path com.celzero.bravedns

  ADB_FORWARD_PORT=$("$ADB_BIN" "${ADB_SERVER_ARGS[@]}" -s "$ADB_SERIAL" forward tcp:0 tcp:8022)
  if [[ ! "$ADB_FORWARD_PORT" =~ ^[0-9]+$ ]]; then
    echo "ADB returned an invalid USB-forwarded port: $ADB_FORWARD_PORT" >&2
    exit 2
  fi
  cleanup_usb_forward() {
    "$ADB_BIN" "${ADB_SERVER_ARGS[@]}" -s "$ADB_SERIAL" forward --remove "tcp:$ADB_FORWARD_PORT" >/dev/null 2>&1 || true
  }
  trap cleanup_usb_forward EXIT

  USB_SSH_OPTIONS=(
    "${SSH_OPTIONS[@]}"
    -o HostName=127.0.0.1
    -o "HostKeyAlias=$USB_SSH_HOSTKEY_ALIAS"
    # This connection already uses the temporary ADB forward. Do not let the
    # flip7 host alias proxy it through ZeroTier or create a second ADB tunnel.
    -o ProxyCommand=none
    -o ProxyJump=none
    -o BatchMode=yes
    -o ConnectTimeout=10
  )
  if scp "${USB_SSH_OPTIONS[@]}" -P "$ADB_FORWARD_PORT" \
      "$CLI_BINARY" "$USB_SSH_TARGET:$REMOTE_CLI" &&
    scp "${USB_SSH_OPTIONS[@]}" -P "$ADB_FORWARD_PORT" \
      "$ROOT/scripts/rethinkctl" "$USB_SSH_TARGET:$REMOTE_RETHINKCTL" &&
    ssh "${USB_SSH_OPTIONS[@]}" -p "$ADB_FORWARD_PORT" "$USB_SSH_TARGET" \
      "install -Dm755 '$REMOTE_CLI' \"\$PREFIX/bin/zerotier-cli\" && install -Dm755 '$REMOTE_RETHINKCTL' \"\$PREFIX/bin/rethinkctl\" && \"\$PREFIX/bin/zerotier-cli\" -v && \"\$PREFIX/bin/rethinkctl\" --help"; then
    echo "Installed zerotier-cli and rethinkctl over USB-forwarded SSH."
    if ! python3 "$ROOT/scripts/provision-termux-cli-token-adb.py" \
      --adb "$ADB_BIN" \
      --adb-server-port "$ADB_SERVER_PORT" \
      --serial "$ADB_SERIAL" \
      --ssh-config "$ADB_SSH_CONFIG" \
      --ssh-port "$ADB_FORWARD_PORT" \
      --ssh-hostkey-alias "$USB_SSH_HOSTKEY_ALIAS" \
      --ssh-target "$USB_SSH_TARGET"; then
      echo "Token provisioning over USB-forwarded SSH failed; trying the Termux ADB relay..." >&2
      python3 "$ROOT/scripts/install-termux-cli-adb.py" \
        --adb "$ADB_BIN" \
        --adb-server-port "$ADB_SERVER_PORT" \
        --serial "$ADB_SERIAL" \
        --zerotier-cli "$CLI_BINARY" \
        --rethinkctl "$ROOT/scripts/rethinkctl"
    fi
  else
    echo "USB-forwarded SSH is unavailable; installing the Termux CLIs through the USB ADB relay..."
    python3 "$ROOT/scripts/install-termux-cli-adb.py" \
      --adb "$ADB_BIN" \
      --adb-server-port "$ADB_SERVER_PORT" \
      --serial "$ADB_SERIAL" \
      --zerotier-cli "$CLI_BINARY" \
      --rethinkctl "$ROOT/scripts/rethinkctl"
  fi
  cleanup_usb_forward
  trap - EXIT
  done
fi

exit "$TEST_STATUS"
