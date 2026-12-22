[![Latest Version](https://img.shields.io/pypi/v/muninn?label=pypi-version&logo=python&style=plastic)](https://pypi.org/project/muninn/)
[![Python Versions](https://img.shields.io/python/required-version-toml?tomlFilePath=https%3A%2F%2Fraw.githubusercontent.com%2Fdusktreader%2Fmuninn%2Fmain%2Fpyproject.toml&style=plastic&logo=python&label=python-versions)](https://www.python.org/)
[![Build Status](https://github.com/dusktreader/muninn/actions/workflows/main.yml/badge.svg)](https://github.com/dusktreader/muninn/actions/workflows/main.yml)
[![Documentation Status](https://github.com/dusktreader/muninn/actions/workflows/docs.yml/badge.svg)](https://dusktreader.github.io/muninn/)

![muninn-logo](https://raw.githubusercontent.com/dusktreader/muninn/main/docs/source/static/muninn-text.png)

Muninn is a self-hosted, AI assisted meeting note taker that records, transcribes, and summarizes meetings for you.

## Monorepo Components

- `api/`: FastAPI service, workers, migrations, Python packaging, and tests
- `android-ui/`: Android application and tests
- `web-ui/`: React/Vite application and browser tests
- `docs/`: Zensical documentation project
- `infra/`: Helm charts and operational scripts

## Run locally

Requires Python 3.15.0 and `uv`.

Set the provider secret separately, then start the local services:

```shell
ASSEMBLYAI_API_KEY=... make dev/secrets
make dev/up
```

`make dev/up` does not modify cluster secrets. Use `make dev/down` to stop DevSpace only.
Use `make dev/clean CONFIRM=yes` to delete the entire local `muninn-local` namespace and all of its resources.

## Build production images

The API and web UI publish as separate images. The web image reads OIDC and API settings from the mounted
`webUi.runtimeConfig` file, so the same image can run under any hosting arrangement.

The Helm chart uses `api.image` for the API, workers, and job manager, and `webUi.image` for the static web UI. Supply
`global.publicHostname`, `keycloak.*`, and `webUi.runtimeConfig.*` for an OIDC deployment. Set `ingress.enabled=true`
and provide `ingress.host` only when the chart should own external routing. External ingress, DNS, TLS, and identity
provider resources remain the responsibility of the operator.

Kubernetes runtime credentials mount as files under `/var/run/secrets/muninn`. Local development may continue to use
`.env` settings, but production deployments should use Secret volumes.
