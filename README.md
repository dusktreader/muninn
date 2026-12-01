[![Latest Version](https://img.shields.io/pypi/v/muninn?label=pypi-version&logo=python&style=plastic)](https://pypi.org/project/muninn/)
[![Python Versions](https://img.shields.io/python/required-version-toml?tomlFilePath=https%3A%2F%2Fraw.githubusercontent.com%2Fdusktreader%2Fmuninn%2Fmain%2Fpyproject.toml&style=plastic&logo=python&label=python-versions)](https://www.python.org/)
[![Build Status](https://github.com/dusktreader/muninn/actions/workflows/main.yml/badge.svg)](https://github.com/dusktreader/muninn/actions/workflows/main.yml)
[![Documentation Status](https://github.com/dusktreader/muninn/actions/workflows/docs.yml/badge.svg)](https://dusktreader.github.io/muninn/)

![muninn-logo](https://raw.githubusercontent.com/dusktreader/muninn/main/docs/source/static/muninn-text.png)

Muninn is a self-hosted, AI assisted meeting note taker that records, transcribes, and summarizes meetings for you.


## Monorepo Components

- `api/`: FastAPI service, workers, migrations, Python packaging, and tests
- `mobile-ui/`: Android application and tests
- `web-ui/`: React/Vite application and browser tests
- `docs/`: Zensical documentation project
- `infra/`: Helm charts and operational scripts


## Run locally

Requires Python 3.15.0 and `uv`.

```shell
make dev/up
```
