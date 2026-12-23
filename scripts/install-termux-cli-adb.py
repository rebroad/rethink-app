#!/usr/bin/env python3
"""Install the Termux companion CLIs and cache the Rethink token over USB ADB."""

from __future__ import annotations

import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import re
import shlex
import subprocess
import sys
import threading
import time
import uuid
import xml.etree.ElementTree as ET
from pathlib import Path


RETHINK_PACKAGE = "com.celzero.bravedns"
RETHINK_RELAY_SERVICE = "com.celzero.bravedns/.control.TermuxCliRelayService"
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


def wait_for_log_marker(args: argparse.Namespace, tag: str, marker: str) -> str:
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline:
        result = run_command(build_adb_command(args, "logcat", "-d", "-s", f"{tag}:I"))
        matches = [line.split(f"{tag}: ", 1)[-1].strip() for line in result.stdout.splitlines() if f"{tag}: " in line]
        for line in reversed(matches):
            if any(marker in line for marker in ("RELAY_ERROR=", "CLI_INSTALL_RC=", "TOKEN_RC=")):
                raise RuntimeError(f"Rethink's USB Termux relay failed: {line}")
            if marker in line:
                return line
        time.sleep(1)
    raise RuntimeError(f"Timed out waiting for the Termux ADB relay marker {marker}.")


def has_run_command_permission(args: argparse.Namespace) -> bool:
    result = run_command(build_adb_command(args, "shell", "dumpsys", "package", RETHINK_PACKAGE))
    return bool(
        re.search(
            r"com\.termux\.permission\.RUN_COMMAND: granted=true",
            result.stdout,
        )
    )


def require_unattended_termux_commands(args: argparse.Namespace) -> None:
    result = run_command(
        build_adb_command(
            args,
            "shell",
            "cmd",
            "appops",
            "get",
            "com.termux",
            "SYSTEM_ALERT_WINDOW",
        )
    )
    if not re.search(r"SYSTEM_ALERT_WINDOW:\s*allow(?:\s|;|$)", result.stdout):
        raise RuntimeError(
            "Termux blocks background RUN_COMMAND jobs until its overlay permission is allowed. "
            "Enable Termux's Draw over other apps permission, then retry."
        )


def install_files(args: argparse.Namespace, files: dict[str, bytes], token: str, tag: str) -> None:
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
    permission_was_granted = False
    try:
        run_command(build_adb_command(args, "reverse", f"tcp:{port}", f"tcp:{port}"))
        reverse_added = True

        cli_hash = hashlib.sha256(files["/zerotier-cli"]).hexdigest()
        rethinkctl_hash = hashlib.sha256(files["/rethinkctl"]).hexdigest()
        permission_was_granted = has_run_command_permission(args)
        run_command(
            build_adb_command(
                args,
                "shell",
                "pm",
                "grant",
                RETHINK_PACKAGE,
                "com.termux.permission.RUN_COMMAND",
            )
        )
        remote_command = [
            "am", "startservice", "--user", "0", "-n", RETHINK_RELAY_SERVICE,
            "-a", "com.celzero.bravedns.action.INSTALL_TERMUX_CLIS",
            "--ei", "port", str(port),
            "--es", "cli_hash", cli_hash,
            "--es", "rethinkctl_hash", rethinkctl_hash,
            "--es", "token", token,
            "--es", "tag", tag,
        ]
        try:
            command = " ".join(shlex.quote(part) for part in remote_command)
            run_command(build_adb_command(args, "shell", command))
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            raise RuntimeError(
                "Rethink's USB Termux relay could not start. Verify that the installed "
                "debug APK includes the relay service and that Termux is installed."
            ) from error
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
    finally:
        if not permission_was_granted:
            subprocess.run(
                build_adb_command(
                    args,
                    "shell",
                    "pm",
                    "revoke",
                    RETHINK_PACKAGE,
                    "com.termux.permission.RUN_COMMAND",
                ),
                check=False,
                stdout=subprocess.DEVNULL,
                stderr=subprocess.DEVNULL,
            )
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

    require_unattended_termux_commands(args)
    cli = args.zerotier_cli.read_bytes()
    rethinkctl = args.rethinkctl.read_bytes()
    files = {"/zerotier-cli": cli, "/rethinkctl": rethinkctl}
    tag = "RthkCli" + uuid.uuid4().hex[:8]
    token = read_control_token(args)

    install_files(args, files, token, tag)
    print("Installed zerotier-cli and rethinkctl over USB ADB; cached token and verified CLI authentication.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
        print(f"Termux CLI ADB install failed: {error}", file=sys.stderr)
        raise SystemExit(1)
