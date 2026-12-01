#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.15"
# dependencies = []
# ///

from __future__ import annotations

import argparse
import subprocess

valid_pods = {"api", "job-manager", "worker", "postgresql", "minio", "nats"}


def main() -> int:
    parser = argparse.ArgumentParser(description="Tail logs from local Muninn pods.")
    parser.add_argument("namespace")
    parser.add_argument("--pod", choices=sorted(valid_pods))
    args = parser.parse_args()

    selector = "app in (muninn-api,muninn-job-manager,muninn-worker,muninn-postgresql,muninn-minio,muninn-nats)"
    if args.pod:
        selector = f"app=muninn-{args.pod}"

    return subprocess.run(
        [
            "kubectl",
            "logs",
            "--namespace",
            args.namespace,
            "--selector",
            selector,
            "--all-containers=true",
            "--prefix=true",
            "--follow=true",
            "--ignore-errors=true",
            "--tail=30",
            "--max-log-requests=10",
        ],
        check=False,
    ).returncode


if __name__ == "__main__":
    raise SystemExit(main())
