#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.15"
# dependencies = ["rich>=14.0.0"]
# ///

from __future__ import annotations

import argparse
import csv
import json
import os
import secrets
import subprocess
from pathlib import Path

from rich.console import Console

console = Console()
root = Path(__file__).resolve().parent.parent
keycloak = "/opt/keycloak/bin/kcadm.sh"


def run(command: list[str], *, input: bytes | None = None, capture_output: bool = False) -> subprocess.CompletedProcess[bytes]:
    return subprocess.run(command, input=input, capture_output=capture_output, check=True)


def apply_manifest(command: list[str], *, quiet: bool = False) -> None:
    manifest = run(command, capture_output=True).stdout
    run(["kubectl", "apply", "-f", "-"], input=manifest, capture_output=quiet)


def kcadm(namespace: str, pod: str, *arguments: str, capture_output: bool = True) -> str:
    result = run(
        ["kubectl", "exec", "--namespace", namespace, pod, "--", keycloak, *arguments],
        capture_output=capture_output,
    )
    return result.stdout.decode().replace("\r", "") if capture_output else ""


def shell(namespace: str, pod: str, command: str) -> None:
    run(["kubectl", "exec", "--namespace", namespace, pod, "--", "bash", "-lc", command])


def resource_id(output: str) -> str:
    return next(csv.reader(output.splitlines()), [""])[0].strip()


def mapper_id(namespace: str, pod: str, client_id: str, name: str) -> str:
    output = kcadm(
        namespace,
        pod,
        "get",
        f"clients/{client_id}/protocol-mappers/models",
        "-r",
        "master",
        "--fields",
        "id,name",
        "--format",
        "csv",
        "--noquotes",
    )
    for row in csv.reader(output.splitlines()):
        if len(row) == 2 and row[1] == name:
            return row[0]
    return ""


def mapper_configured(namespace: str, pod: str, client_id: str, mapper: str) -> bool:
    data = json.loads(
        kcadm(
            namespace,
            pod,
            "get",
            f"clients/{client_id}/protocol-mappers/models/{mapper}",
            "-r",
            "master",
            "--format",
            "json",
        )
    )
    expected_config = {
        "user.attribute": "capabilities",
        "claim.name": "capabilities",
        "jsonType.label": "String",
        "multivalued": "true",
        "access.token.claim": "true",
        "id.token.claim": "false",
        "userinfo.token.claim": "false",
    }
    config = data.get("config", {})
    return (
        data.get("protocol") == "openid-connect"
        and data.get("protocolMapper") == "oidc-usermodel-attribute-mapper"
        and all(config.get(key) == value for key, value in expected_config.items())
    )


def configure_mapper(namespace: str, pod: str, client_id: str, name: str, mapper_type: str, config: dict[str, str]) -> None:
    mapper = mapper_id(namespace, pod, client_id, name)
    action = "update" if mapper else "create"
    path = f"clients/{client_id}/protocol-mappers/models"
    if mapper:
        path = f"{path}/{mapper}"
    kcadm(
        namespace,
        pod,
        action,
        path,
        "-r",
        "master",
        "-s",
        f"name={name}",
        "-s",
        "protocol=openid-connect",
        "-s",
        f"protocolMapper={mapper_type}",
        "-s",
        f"config={json.dumps(config, separators=(',', ':'))}",
        capture_output=False,
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Configure the local Muninn Keycloak realm.")
    parser.add_argument("namespace")
    args = parser.parse_args()
    web_origin = f"http://localhost:{os.environ.get('MUNINN_WEB_PORT', '14173')}"

    apply_manifest(["kubectl", "create", "namespace", args.namespace, "--dry-run=client", "-o", "yaml"])
    secret_exists = subprocess.run(
        ["kubectl", "get", "secret", "muninn-keycloak-admin", "--namespace", args.namespace],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        check=False,
    ).returncode == 0
    if not secret_exists:
        apply_manifest(
            [
                "kubectl",
                "create",
                "secret",
                "generic",
                "muninn-keycloak-admin",
                "--namespace",
                args.namespace,
                "--from-literal=username=muninn-admin",
                f"--from-literal=password={secrets.token_urlsafe(27)}",
                "--dry-run=client",
                "-o",
                "yaml",
            ],
            quiet=True,
        )

    run([
        "kubectl",
        "apply",
        "--namespace",
        args.namespace,
        "-f",
        str(root / "infra/dev/keycloak/keycloak.yaml"),
    ])
    run(["kubectl", "rollout", "status", "statefulset/muninn-keycloak", "--namespace", args.namespace, "--timeout=180s"])
    pod = run(
        ["kubectl", "get", "pods", "--namespace", args.namespace, "-l", "app=muninn-keycloak", "-o", "jsonpath={.items[0].metadata.name}"],
        capture_output=True,
    ).stdout.decode().strip()

    shell(
        args.namespace,
        pod,
        f'{keycloak} config credentials --server http://localhost:8080 --realm master --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD" >/dev/null 2>&1',
    )
    client_id = resource_id(kcadm(args.namespace, pod, "get", "clients", "-r", "master", "-q", "clientId=muninn-web", "--fields", "id", "--format", "csv", "--noquotes"))
    android_client_id = resource_id(kcadm(args.namespace, pod, "get", "clients", "-r", "master", "-q", "clientId=muninn-android", "--fields", "id", "--format", "csv", "--noquotes"))
    existing_user_id = resource_id(kcadm(args.namespace, pod, "get", "users", "-r", "master", "-q", "username=test-user", "--fields", "id", "--format", "csv", "--noquotes"))
    capabilities_mapper = mapper_id(args.namespace, pod, client_id, "muninn-capabilities") if client_id else ""
    capabilities_configured = bool(client_id and capabilities_mapper and mapper_configured(args.namespace, pod, client_id, capabilities_mapper))
    android_capabilities_mapper = mapper_id(args.namespace, pod, android_client_id, "muninn-capabilities") if android_client_id else ""
    android_capabilities_configured = bool(android_client_id and android_capabilities_mapper and mapper_configured(args.namespace, pod, android_client_id, android_capabilities_mapper))
    user_attributes = json.loads(kcadm(args.namespace, pod, "get", f"users/{existing_user_id}", "-r", "master", "--format", "json")) if existing_user_id else {}
    if client_id and android_client_id and existing_user_id and capabilities_configured and android_capabilities_configured and "capabilities" in user_attributes.get("attributes", {}):
        console.print("Keycloak already configured for muninn-web, muninn-android, and test-user; skipping setup.")
        return 0

    kcadm(args.namespace, pod, "update", "users/profile", "-r", "master", "-s", "unmanagedAttributePolicy=ADMIN_EDIT", capture_output=False)
    client_settings = [
        "-s",
        "enabled=true",
        "-s",
        "publicClient=true",
        "-s",
        "standardFlowEnabled=true",
        "-s",
        "directAccessGrantsEnabled=false",
        "-s",
        "implicitFlowEnabled=false",
        "-s",
        "serviceAccountsEnabled=false",
        "-s",
        'attributes."pkce.code.challenge.method"=S256',
        "-s",
        f'attributes."post.logout.redirect.uris"={web_origin}',
        "-s",
        f'redirectUris=["{web_origin}/callback","{web_origin}/"]',
        "-s",
        f'webOrigins=["{web_origin}"]',
    ]
    if not client_id:
        kcadm(args.namespace, pod, "create", "clients", "-r", "master", "-s", "clientId=muninn-web", *client_settings, capture_output=False)
        client_id = resource_id(kcadm(args.namespace, pod, "get", "clients", "-r", "master", "-q", "clientId=muninn-web", "--fields", "id", "--format", "csv", "--noquotes"))
    else:
        kcadm(args.namespace, pod, "update", f"clients/{client_id}", "-r", "master", *client_settings, capture_output=False)

    configure_mapper(args.namespace, pod, client_id, "muninn-api-audience", "oidc-audience-mapper", {"included.custom.audience": "muninn-api", "access.token.claim": "true", "id.token.claim": "false"})
    configure_mapper(args.namespace, pod, client_id, "muninn-capabilities", "oidc-usermodel-attribute-mapper", {"user.attribute": "capabilities", "claim.name": "capabilities", "jsonType.label": "String", "multivalued": "true", "access.token.claim": "true", "id.token.claim": "false", "userinfo.token.claim": "false"})

    android_client_settings = [
        "-s",
        "enabled=true",
        "-s",
        "publicClient=true",
        "-s",
        "standardFlowEnabled=true",
        "-s",
        "directAccessGrantsEnabled=false",
        "-s",
        "implicitFlowEnabled=false",
        "-s",
        "serviceAccountsEnabled=false",
        "-s",
        'attributes."pkce.code.challenge.method"=S256',
        "-s",
        'redirectUris=["com.muninn.app:/oauth2redirect"]',
        "-s",
        "webOrigins=[]",
    ]
    if not android_client_id:
        kcadm(args.namespace, pod, "create", "clients", "-r", "master", "-s", "clientId=muninn-android", *android_client_settings, capture_output=False)
        android_client_id = resource_id(kcadm(args.namespace, pod, "get", "clients", "-r", "master", "-q", "clientId=muninn-android", "--fields", "id", "--format", "csv", "--noquotes"))
    else:
        kcadm(args.namespace, pod, "update", f"clients/{android_client_id}", "-r", "master", *android_client_settings, capture_output=False)
    configure_mapper(args.namespace, pod, android_client_id, "muninn-api-audience", "oidc-audience-mapper", {"included.custom.audience": "muninn-api", "access.token.claim": "true", "id.token.claim": "false"})
    configure_mapper(args.namespace, pod, android_client_id, "muninn-capabilities", "oidc-usermodel-attribute-mapper", {"user.attribute": "capabilities", "claim.name": "capabilities", "jsonType.label": "String", "multivalued": "true", "access.token.claim": "true", "id.token.claim": "false", "userinfo.token.claim": "false"})

    user_settings = ["-s", "enabled=true", "-s", "emailVerified=true"]
    if not existing_user_id:
        kcadm(args.namespace, pod, "create", "users", "-r", "master", "-s", "username=test-user", *user_settings, capture_output=False)
        existing_user_id = resource_id(kcadm(args.namespace, pod, "get", "users", "-r", "master", "-q", "username=test-user", "--fields", "id", "--format", "csv", "--noquotes"))
    else:
        kcadm(args.namespace, pod, "update", f"users/{existing_user_id}", "-r", "master", *user_settings, capture_output=False)
    kcadm(args.namespace, pod, "update", f"users/{existing_user_id}", "-r", "master", "-s", 'attributes.capabilities=["context:read","metadata:write","deletion:write","processing:admin","notes:human:create","notes:human:edit","notes:human:delete"]', capture_output=False)
    updated_attributes = json.loads(kcadm(args.namespace, pod, "get", f"users/{existing_user_id}", "-r", "master", "--format", "json"))
    if "capabilities" not in updated_attributes.get("attributes", {}):
        console.print("[red]Failed to set test-user capabilities attribute.[/red]")
        return 1
    kcadm(args.namespace, pod, "update", f"users/{existing_user_id}/reset-password", "-r", "master", "-s", "type=password", "-s", "value=test-pass", "-s", "temporary=false", "-n", capture_output=False)
    console.print("Configured muninn-web, muninn-android, and test-user in realm master.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
