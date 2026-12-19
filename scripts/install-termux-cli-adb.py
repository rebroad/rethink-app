#!/usr/bin/env python3
"""Install the Termux companion CLIs and cache the Rethink token over USB ADB."""

from __future__ import annotations

import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import shlex
import subprocess
import sys
import threading
import time
import uuid
import xml.etree.ElementTree as ET
from pathlib import Path


RETHINK_PACKAGE = "com.celzero.bravedns"
TERMUX_PACKAGE = "com.termux"
TERMUX_BRIDGE_PACKAGE = "com.termux.boot"
RETHINK_TOKEN_PREFS = (
    (f"/data/data/{RETHINK_PACKAGE}/shared_prefs/rethink_control.xml", "auth_token"),
    (f"/data/data/{RETHINK_PACKAGE}/shared_prefs/zerotier.xml", "cli_control_token"),
)


def run_command(command: list[str], *, capture: bool = True) -> subprocess.CompletedProcess:
    return subprocess.run(
        command,
        check=True,
        capture_output=capture,
        text=capture,
        timeout=20,
    )


def build_adb_command(args: argparse.Namespace, *command: str) -> list[str]:
    return [
        args.adb,
        "-P",
        str(args.adb_server_port),
        "-s",
        args.serial,
        *command,
    ]


def read_control_token(args: argparse.Namespace) -> str:
    for preferences_path, token_key in RETHINK_TOKEN_PREFS:
        try:
            result = run_command(
                build_adb_command(
                    args,
                    "shell",
                    "run-as",
                    RETHINK_PACKAGE,
                    "cat",
                    preferences_path,
                )
            )
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            continue

        try:
            root = ET.fromstring(result.stdout)
        except ET.ParseError as error:
            raise RuntimeError("Rethink's control preferences are not valid XML.") from error

        token = next(
            (element.text for element in root.findall("string") if element.attrib.get("name") == token_key),
            None,
        )
        if token:
            return token

    raise RuntimeError("Rethink has not initialized its control API token yet.")


def run_termux_command(
    args: argparse.Namespace,
    *,
    path: str,
    arguments: list[str] = (),
    stdin: str | None = None,
) -> None:
    if any("," in argument for argument in arguments):
        raise RuntimeError("Termux command arguments cannot contain commas.")

    command = [
        "run-as",
        TERMUX_BRIDGE_PACKAGE,
        "am",
        "startservice",
        "--user",
        "0",
        "-n",
        f"{TERMUX_PACKAGE}/.app.RunCommandService",
        "-a",
        f"{TERMUX_PACKAGE}.RUN_COMMAND",
        "--es",
        f"{TERMUX_PACKAGE}.RUN_COMMAND_PATH",
        path,
    ]
    if arguments:
        command.extend(
            [
                "--esa",
                f"{TERMUX_PACKAGE}.RUN_COMMAND_ARGUMENTS",
                ",".join(arguments),
            ]
        )
    if stdin is not None:
        command.extend(["--es", f"{TERMUX_PACKAGE}.RUN_COMMAND_STDIN", stdin])
    command.extend(["--ez", f"{TERMUX_PACKAGE}.RUN_COMMAND_BACKGROUND", "true"])

    # adb shell receives one command string, so quote its arguments for the
    # Android shell. This keeps token stdin in an intent extra rather than in
    # a command or shell expression.
    remote_command = " ".join(shlex.quote(part) for part in command)
    try:
        run_command(build_adb_command(args, "shell", remote_command))
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
        raise RuntimeError(
            "Termux:Boot could not start Termux's RUN_COMMAND service. "
            "Check that Termux:Boot is installed and has RUN_COMMAND permission."
        ) from error


def wait_for_log_marker(args: argparse.Namespace, tag: str, marker: str) -> str:
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        result = run_command(build_adb_command(args, "logcat", "-d", "-s", f"{tag}:I"))
        matches = [line.split(f"{tag}: ", 1)[-1].strip() for line in result.stdout.splitlines() if f"{tag}: " in line]
        for line in reversed(matches):
            if marker in line:
                return line
        time.sleep(1)
    raise RuntimeError(f"Timed out waiting for the Termux ADB relay marker {marker}.")


def install_files(args: argparse.Namespace, files: dict[str, bytes], tag: str) -> None:
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self) -> None:
            data = files.get(self.path)
            if data is None:
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def log_message(self, *_: object) -> None:
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    port = server.server_port
    server_thread = threading.Thread(target=server.serve_forever, daemon=True)
    server_thread.start()
    reverse_added = False
    try:
        run_command(build_adb_command(args, "reverse", f"tcp:{port}", f"tcp:{port}"))
        reverse_added = True

        cli_hash = hashlib.sha256(files["/zerotier-cli"]).hexdigest()
        rethinkctl_hash = hashlib.sha256(files["/rethinkctl"]).hexdigest()
        script = f'''set -eu
curl -fsS http://127.0.0.1:{port}/zerotier-cli -o "$PREFIX/tmp/zerotier-cli"
curl -fsS http://127.0.0.1:{port}/rethinkctl -o "$PREFIX/tmp/rethinkctl"
printf '%s  %s\\n' '{cli_hash}' "$PREFIX/tmp/zerotier-cli" | sha256sum -c - >/dev/null
printf '%s  %s\\n' '{rethinkctl_hash}' "$PREFIX/tmp/rethinkctl" | sha256sum -c - >/dev/null
install -Dm755 "$PREFIX/tmp/zerotier-cli" "$PREFIX/bin/zerotier-cli"
install -Dm755 "$PREFIX/tmp/rethinkctl" "$PREFIX/bin/rethinkctl"
rm -f "$PREFIX/tmp/zerotier-cli" "$PREFIX/tmp/rethinkctl"
"$PREFIX/bin/zerotier-cli" -h >/dev/null 2>&1
"$PREFIX/bin/rethinkctl" --help >/dev/null 2>&1
/system/bin/log -t {tag} CLI_FILES_OK'''
        run_termux_command(
            args,
            path=f"/data/data/{TERMUX_PACKAGE}/files/usr/bin/bash",
            arguments=["-c", script],
        )
        wait_for_log_marker(args, tag, "CLI_FILES_OK")
    finally:
        if reverse_added:
            subprocess.run(
                build_adb_command(args, "reverse", "--remove", f"tcp:{port}"),
                check=False,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
        server.shutdown()
        server.server_close()
        server_thread.join(timeout=5)


def cache_token(args: argparse.Namespace, token: str, tag: str) -> str:
    run_termux_command(
        args,
        path=f"/data/data/{TERMUX_PACKAGE}/files/usr/bin/rethinkctl",
        arguments=["token"],
        stdin=token + "\n",
    )
    script = f'''set -o pipefail
attempt=0
while [ "$attempt" -lt 30 ]; do
  out=$("$PREFIX/bin/rethinkctl" version 2>&1)
  rc=$?
  [ "$rc" -eq 0 ] && break
  attempt=$((attempt + 1))
  sleep 1
done
/system/bin/log -t {tag} "API_RC=$rc $out"
out=$("$PREFIX/bin/zerotier-cli" -v 2>&1 | tr '\n' ' ')
rc=$?
/system/bin/log -t {tag} "ZT_VERSION_RC=$rc $out"
"$PREFIX/bin/zerotier-cli" listnetworks >/dev/null 2>&1
rc=$?
/system/bin/log -t {tag} "ZT_API_RC=$rc"'''
    run_termux_command(
        args,
        path=f"/data/data/{TERMUX_PACKAGE}/files/usr/bin/bash",
        arguments=["-c", script],
    )
    result = wait_for_log_marker(args, tag, "API_RC=")
    if "API_RC=0" not in result:
        raise RuntimeError("The cached Rethink token did not authenticate with the control API.")
    version = wait_for_log_marker(args, tag, "ZT_VERSION_RC=")
    if "ZT_VERSION_RC=0" not in version:
        raise RuntimeError("The installed ZeroTier CLI could not report its version.")
    network_list = wait_for_log_marker(args, tag, "ZT_API_RC=")
    if "ZT_API_RC=0" not in network_list:
        raise RuntimeError("The cached Rethink token did not authenticate with zerotier-cli.")
    print(version)
    print(network_list)
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--adb-server-port", type=int, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument(
        "--skip-app-launch",
        action="store_true",
        help="Do not open Rethink; use this when its control API is already running.",
    )
    parser.add_argument("--zerotier-cli", required=True, type=Path)
    parser.add_argument("--rethinkctl", required=True, type=Path)
    args = parser.parse_args()

    if not args.skip_app_launch:
        # APK replacement may stop the app. Start it so the local control API
        # is available before provisioning and validating the Termux CLIs.
        run_command(build_adb_command(args, "shell", "monkey", "-p", RETHINK_PACKAGE, "1"))

    cli = args.zerotier_cli.read_bytes()
    rethinkctl = args.rethinkctl.read_bytes()
    files = {"/zerotier-cli": cli, "/rethinkctl": rethinkctl}
    tag = "RthkCli" + uuid.uuid4().hex[:8]
    token = read_control_token(args)

    install_files(args, files, tag)
    result = cache_token(args, token, tag)
    print("Installed zerotier-cli and rethinkctl over USB ADB; cached token and verified CLI authentication.")
    print(result)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
        print(f"Termux CLI ADB install failed: {error}", file=sys.stderr)
        raise SystemExit(1)
