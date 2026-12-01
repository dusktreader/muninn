#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.15"
# dependencies = ["rich>=14.0.0"]
# ///

from __future__ import annotations

import argparse
import os
import signal
import subprocess
import time

from rich.console import Console

console = Console()


def devspace_pids(namespace: str) -> list[int]:
    result = subprocess.run(
        ["pgrep", "-f", rf"^devspace dev .*--namespace {namespace}$"],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return []
    return [int(pid) for pid in result.stdout.split()]


def main() -> int:
    parser = argparse.ArgumentParser(description="Stop the local Muninn DevSpace session.")
    parser.add_argument("namespace")
    args = parser.parse_args()

    pids = devspace_pids(args.namespace)
    if not pids:
        console.print(f"No Muninn DevSpace session is running in {args.namespace}.")
        return 0

    for pid in pids:
        try:
            os.kill(pid, signal.SIGINT)
        except ProcessLookupError:
            pass

    for _ in range(80):
        if not devspace_pids(args.namespace):
            console.print("[green]Stopped the Muninn DevSpace session.[/green]")
            return 0
        time.sleep(0.25)

    console.print("[red]DevSpace is still running; stop it from its owning terminal.[/red]")
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
