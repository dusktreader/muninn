#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.15"
# dependencies = ["httpx2>=0.1.0", "rich>=14.0.0"]
# ///

from __future__ import annotations

import argparse
import os
import signal
import subprocess
import sys
import time
from pathlib import Path

import httpx2 as httpx
from rich.console import Console

console = Console()
root = Path(__file__).resolve().parent.parent


def running_devspace(namespace: str) -> bool:
    result = subprocess.run(
        ["pgrep", "-f", rf"^devspace dev .*--namespace {namespace}$"],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        check=False,
    )
    return result.returncode == 0


def api_address(namespace: str) -> str | None:
    result = subprocess.run(
        ["kubectl", "get", "service", "muninn-api", "--namespace", namespace, "-o", "jsonpath={.spec.clusterIP}"],
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return None
    address = result.stdout.strip()
    return address or None


def api_ready(address: str) -> bool:
    try:
        with httpx.Client(timeout=1) as client:
            return client.get(f"http://{address}:5000/readyz").is_success
    except httpx.HTTPError:
        return False


def main() -> int:
    parser = argparse.ArgumentParser(description="Start the local Muninn DevSpace session and web client.")
    parser.add_argument("namespace")
    parser.add_argument("--apk-port", type=int, default=18880)
    parser.add_argument("--web-port", type=int, default=4173)
    args = parser.parse_args()

    if running_devspace(args.namespace):
        console.print("[red]A Muninn DevSpace session is already running; stop it with make dev/down.[/red]")
        return 1

    devspace = subprocess.Popen(
        [
            "devspace",
            "dev",
            "--force-build",
            "--force-deploy",
            "--tag",
            f"local-{int(time.time())}",
            "--config",
            "devspace.yaml",
            "--profile",
            "local",
            "--namespace",
            args.namespace,
        ],
        cwd=root,
        start_new_session=True,
    )
    web: subprocess.Popen[bytes] | None = None
    apk_server: subprocess.Popen[bytes] | None = None
    cleaned = False

    def stop(process: subprocess.Popen[bytes], timeout: float) -> None:
        if process.poll() is not None:
            return
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            return
        try:
            process.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait(timeout=5)

    def cleanup() -> None:
        nonlocal cleaned
        if cleaned:
            return
        cleaned = True
        for process, timeout in (
            (apk_server, 5),
            (web, 5),
            (devspace, 15),
        ):
            if process is not None:
                stop(process, timeout)

    def handle_signal(signum: int, _: object) -> None:
        cleanup()
        raise SystemExit(128 + signum)

    signal.signal(signal.SIGINT, handle_signal)
    signal.signal(signal.SIGTERM, handle_signal)

    address = None
    for _ in range(120):
        address = api_address(args.namespace)
        if address and api_ready(address):
            break
        time.sleep(1)

    if not address or not api_ready(address):
        console.print("[red]Muninn API did not become ready in DevSpace.[/red]")
        cleanup()
        return 1

    console.print(f"[green]Muninn API is ready at http://{address}:5000.[/green]")
    apk_server = subprocess.Popen(
        [sys.executable, "-m", "http.server", str(args.apk_port)],
        cwd=root / "android-ui" / "app" / "build" / "outputs" / "apk" / "debug",
        start_new_session=True,
    )
    console.print(
        f"[green]Android debug APK is available at http://0.0.0.0:{args.apk_port}/app-debug.apk.[/green]"
    )
    web = subprocess.Popen(
        ["corepack", "pnpm", "dev", "--host", "0.0.0.0", "--port", str(args.web_port), "--strictPort"],
        cwd=root / "web-ui",
        env={**os.environ, "MUNINN_API_PROXY_TARGET": f"http://{address}:5000"},
        start_new_session=True,
    )
    result = devspace.wait()
    cleanup()
    return result


if __name__ == "__main__":
    raise SystemExit(main())
