"""Protect production Helm configuration and API environment wiring."""

from pathlib import Path
import subprocess

import pytest


ROOT = Path(__file__).parents[3]
CHART = ROOT / "infra/helm/muninn"


@pytest.mark.unit
def test_chart_defaults_use_postgresql_18_and_non_development_environment() -> None:
    """Keep the chart defaults on PostgreSQL 18 and out of the local shortcut profile."""
    defaults = (CHART / "values.yaml").read_text()
    assert "environment: prod" in defaults
    assert "image: postgres:18" in defaults
    assert "summaryModel: gemma-4-31b" in defaults
    assert "webUi:" in defaults
    assert 'publicHostname: ""' in defaults
    assert 'issuerUrl: ""' in defaults
    assert 'oidcIssuer: ""' in defaults


@pytest.mark.unit
def test_api_imports_the_prefixed_service_configuration() -> None:
    """Ensure the API receives the settings names consumed by Pydantic settings."""
    config = (CHART / "templates/config.yaml").read_text()
    deployment = (CHART / "templates/deployment.yaml").read_text()
    topology = (CHART / "templates/topology.yaml").read_text()
    secrets = (CHART / "templates/secrets.yaml").read_text()
    web_server = (ROOT / "web-ui/nginx.conf").read_text()
    assert "MUNINN_DATABASE_URL" in config
    assert "MUNINN_ENVIRONMENT" in config
    assert "MUNINN_AUTH_MODE" in config
    assert "object-store-bucket" in deployment
    assert "ensure_bucket()" in deployment
    assert "object_store_access_key" in secrets
    assert "artifact_grant_secret" in secrets
    assert "MINIO_ROOT_USER_FILE" in topology
    assert "secretKeyRef" not in topology
    assert "root /usr/share/nginx/html;" in web_server
    assert "try_files $uri /index.html;" in web_server
    assert "proxy_pass" not in web_server
    assert "configMapRef: {name: muninn-config}" in deployment
    assert "checksum/config" in deployment


@pytest.mark.unit
def test_default_render_wires_production_api_configuration() -> None:
    """Render chart defaults and verify API settings."""
    rendered = subprocess.run(
        ["helm", "template", "muninn", str(CHART)],
        check=True,
        capture_output=True,
        text=True,
    ).stdout
    api_document = next(
        document
        for document in rendered.split("---")
        if "kind: Deployment" in document and "name: muninn-api" in document
    )
    manager_document = next(
        document
        for document in rendered.split("---")
        if "kind: Deployment" in document and "name: muninn-job-manager" in document
    )
    assert 'MUNINN_ENVIRONMENT: "prod"' in rendered
    assert 'MUNINN_DATABASE_URL: "postgresql+psycopg://' in rendered
    assert 'MUNINN_PUBLIC_HOSTNAME: ""' in rendered
    assert 'MUNINN_OIDC_JWKS_URL: ""' in rendered
    assert 'MUNINN_ASSEMBLYAI_SUMMARY_MODEL: "gemma-4-31b"' in rendered
    assert "configMapRef: {name: muninn-config}" in api_document
    assert "checksum/config:" in api_document
    assert "secretRef: {name: muninn-runtime}" not in api_document
    assert "mountPath: /var/run/secrets/muninn/runtime" in api_document
    assert "name: MUNINN_OBJECT_STORE_ENDPOINT" in manager_document
    web_document = next(
        document
        for document in rendered.split("---")
        if "kind: Deployment" in document and "name: muninn-web" in document
    )
    web_service = next(
        document
        for document in rendered.split("---")
        if "kind: Service" in document and "name: muninn-web" in document
    )
    web_config = next(
        document
        for document in rendered.split("---")
        if "kind: ConfigMap" in document and "name: muninn-web-config" in document
    )
    assert 'value: "http://muninn-minio:9000"' in manager_document
    assert 'command: ["python", "-m", "muninn.queue.provision"]' in manager_document
    assert 'image: "muninn-web-image:latest"' in web_document
    assert "runtime-config.js" in web_config
    assert "readinessProbe:" in web_document
    assert "livenessProbe:" in web_document
    assert "type: ClusterIP" in web_service
    assert "name: runtime-secrets" in manager_document
    assert "secretKeyRef" not in manager_document
    assert "sqlite" not in api_document.lower()


@pytest.mark.unit
def test_default_render_provisions_jetstream_topology_with_a_job() -> None:
    """Render a hook Job that provisions the JetStream streams and Object Store bucket once per deploy."""
    rendered = subprocess.run(
        ["helm", "template", "muninn", str(CHART)],
        check=True,
        capture_output=True,
        text=True,
    ).stdout
    job_document = next(
        document
        for document in rendered.split("---")
        if "kind: Job" in document and "name: muninn-jetstream-provision" in document
    )
    assert 'helm.sh/hook": post-install,post-upgrade' in job_document
    assert 'command: ["python", "-m", "muninn.queue.provision"]' in job_document
    assert "configMapRef: {name: muninn-config}" in job_document
    assert "secretRef: {name: muninn-runtime}" not in job_document
    assert "mountPath: /var/run/secrets/muninn/runtime" in job_document


@pytest.mark.unit
def test_ingress_is_opt_in_and_splits_api_and_web_paths() -> None:
    rendered = subprocess.run(
        [
            "helm",
            "template",
            "muninn",
            str(CHART),
            "--set",
            "ingress.enabled=true",
            "--set",
            "ingress.host=muninn.example.test",
        ],
        check=True,
        capture_output=True,
        text=True,
    ).stdout
    ingress_document = next(document for document in rendered.split("---") if "kind: Ingress" in document)
    assert 'host: "muninn.example.test"' in ingress_document
    assert "path: /v1" in ingress_document
    assert "path: /mcp" in ingress_document
    assert "name: muninn-api" in ingress_document
    assert "name: muninn-web" in ingress_document
