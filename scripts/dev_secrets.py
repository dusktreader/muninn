#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.15"
# dependencies = ["rich>=14.0.0"]
# ///

from __future__ import annotations

import argparse
import os
import subprocess

from rich.console import Console

console = Console()


def apply_kubectl_yaml(command: list[str]) -> None:
    result = subprocess.run(command, capture_output=True, check=True)
    subprocess.run(["kubectl", "apply", "-f", "-"], input=result.stdout, check=True)


def main() -> int:
    parser = argparse.ArgumentParser(description="Create the local Muninn AssemblyAI secret.")
    parser.add_argument("namespace")
    args = parser.parse_args()

    api_key = os.environ.get("ASSEMBLYAI_API_KEY")
    if not api_key:
        console.print("[red]Set ASSEMBLYAI_API_KEY before running make dev/secrets.[/red]")
        return 1

    apply_kubectl_yaml(["kubectl", "create", "namespace", args.namespace, "--dry-run=client", "-o", "yaml"])
    secret_manifest = subprocess.run(
        [
            "kubectl",
            "create",
            "secret",
            "generic",
            "muninn-assemblyai",
            "--namespace",
            args.namespace,
            "--from-file=api-key=/dev/stdin",
            "--dry-run=client",
            "-o",
            "yaml",
        ],
        input=api_key.encode(),
        capture_output=True,
        check=True,
    )
    subprocess.run(["kubectl", "apply", "-f", "-"], input=secret_manifest.stdout, check=True)
    console.print(f"[green]AssemblyAI secret applied in {args.namespace}.[/green]")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
