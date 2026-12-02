#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.15"
# ///

from __future__ import annotations

import argparse
import re
import subprocess
import sys


def port_in_use(port: int) -> bool:
    result = subprocess.run(["ss", "-ltnH"], capture_output=True, text=True, check=True)
    port_pattern = re.compile(rf":{port}$")
    return any(len(fields) > 3 and port_pattern.search(fields[3]) for fields in (line.split() for line in result.stdout.splitlines()))


def running_devspace(namespace: str) -> bool:
    result = subprocess.run(
        ["pgrep", "-f", rf"^devspace dev .*--namespace {re.escape(namespace)}$"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        check=False,
    )
    return result.returncode == 0


def main() -> int:
    parser = argparse.ArgumentParser(description="Check whether local Muninn development can start.")
    parser.add_argument("namespace")
    parser.add_argument("port", type=int)
    args = parser.parse_args()

    if port_in_use(args.port):
        print(f"Port {args.port} is already in use; stop the owning process before running make dev/up.", file=sys.stderr)
        return 1
    if running_devspace(args.namespace):
        print("A Muninn DevSpace session is already running; stop it with make dev/down.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
