#!/usr/bin/env bash
set -euo pipefail

TMPDIR=$(realpath -m "${TMPDIR:-/var/tmp/rethink-app-build-tmp}")
mkdir -p "$TMPDIR"
export TMPDIR

ROOT=$(cd "$(dirname "$0")/.." && pwd)
if [[ "$ROOT" == /mnt/kingston/@home/* ]] && command -v cpto >/dev/null 2>&1; then
  SOURCE_REL=${ROOT#/mnt/kingston/@home/}
  BUILD_ROOT=${BUILD_ROOT:-/var/tmp/builds/${SOURCE_REL}.build}
  cpto "$ROOT" "$BUILD_ROOT"
  cd "$BUILD_ROOT"
  exec bash "$BUILD_ROOT/scripts/build-zerotier-cli.sh" "$@"
fi

ZEROTIER_SOURCE_DIR=$(bash "$ROOT/scripts/prepare-zerotier-source.sh")
export ZEROTIER_SOURCE_DIR
export ZEROTIER_BUILD_ROOT=${ZEROTIER_BUILD_ROOT:-/var/tmp/builds/rebroad/src/ZeroTierOne.build}
export ZEROTIER_CLI_OUTPUT_DIR=${ZEROTIER_CLI_OUTPUT_DIR:-$ROOT/app/build/generated/zerotier-cli}
exec bash "$ZEROTIER_SOURCE_DIR/tools/build-android-cli.sh"
