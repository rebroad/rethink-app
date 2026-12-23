#!/usr/bin/env python3
"""Provision and verify the Rethink CLI token through USB-forwarded SSH."""

from __future__ import annotations

import argparse
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


RETHINK_PACKAGE = "com.celzero.bravedns"
TOKEN_PREFERENCES = (
    ("rethink_control.xml", "auth_token"),
    ("zerotier.xml", "cli_control_token"),
)


def read_control_token(args: argparse.Namespace) -> str:
    for preferences_file, token_key in TOKEN_PREFERENCES:
        result = subprocess.run(
            [
                args.adb,
                "-P",
                str(args.adb_server_port),
                "-s",
                args.serial,
                "shell",
                "run-as",
                RETHINK_PACKAGE,
                "cat",
                f"shared_prefs/{preferences_file}",
            ],
            check=False,
            capture_output=True,
            timeout=20,
        )
        if result.returncode != 0:
            continue
        try:
            root = ET.fromstring(result.stdout)
        except ET.ParseError:
            continue
        token = next(
            (element.text for element in root.findall("string") if element.get("name") == token_key),
            None,
        )
        if token:
            return token
    raise RuntimeError("Rethink's control token could not be read from its app preferences.")


def ssh_command(args: argparse.Namespace, remote_command: str) -> list[str]:
    command = [args.ssh]
    if args.ssh_config and Path(args.ssh_config).exists():
        command.extend(("-F", args.ssh_config))
    command.extend(
        (
            "-o",
            "HostName=127.0.0.1",
            "-o",
            f"HostKeyAlias={args.ssh_hostkey_alias}",
            "-o",
            "ProxyCommand=none",
            "-o",
            "ProxyJump=none",
            "-o",
            "BatchMode=yes",
            "-o",
            "ConnectTimeout=10",
            "-p",
            str(args.ssh_port),
            args.ssh_target,
            remote_command,
        )
    )
    return command


def run_ssh(
    args: argparse.Namespace,
    remote_command: str,
    *,
    stdin: bytes | None = None,
    timeout: int = 20,
) -> None:
    result = subprocess.run(
        ssh_command(args, remote_command),
        input=stdin,
        capture_output=True,
        timeout=timeout,
        check=False,
    )
    if result.returncode != 0:
        raise RuntimeError(f"USB-forwarded SSH command failed: {remote_command}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", required=True)
    parser.add_argument("--adb-server-port", type=int, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--ssh", default="ssh")
    parser.add_argument("--ssh-config", default="")
    parser.add_argument("--ssh-port", type=int, required=True)
    parser.add_argument("--ssh-hostkey-alias", required=True)
    parser.add_argument("--ssh-target", required=True)
    args = parser.parse_args()

    token = read_control_token(args)
    run_ssh(args, "rethinkctl token", stdin=f"{token}\n".encode())
    wait_for_control = (
        'attempt=0; while [ "$attempt" -lt 30 ]; do '
        'if rethinkctl version >/dev/null 2>&1; then exit 0; fi; '
        'attempt=$((attempt + 1)); sleep 1; done; exit 1'
    )
    run_ssh(args, wait_for_control, timeout=40)
    run_ssh(args, "zerotier-cli listnetworks")
    print("Provisioned the Rethink CLI token over USB-forwarded SSH and verified both CLIs.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, RuntimeError, subprocess.SubprocessError) as error:
        print(f"USB-forwarded token provisioning failed: {error}", file=sys.stderr)
        raise SystemExit(1)
