# Change Log

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](http://keepachangelog.com/)
and this project adheres to [Semantic Versioning](http://semver.org/).

## Unreleased

## v0.2.0 - 2026-12-02

### Added

- Add GitHub Actions workflows for QA, documentation deployment, and tagged
  releases.
- Add idempotent NATS JetStream and Object Store provisioning during Helm
  deployments.
- Add a containerized web UI deployment and local DevSpace image build.
- Add Python helpers for local development startup, shutdown, secrets, logs, and
  Keycloak setup.
- Add user-facing documentation, quickstart guidance, and web branding assets.
- Show the running web UI version beneath the Muninn rune wordmark.
- Add separate light and dark color theme stylesheets so both modes share one
  layout and differ only in color.

### Changed

- Update the API and documentation toolchains to Python 3.15 and refresh locked
  dependencies.
- Simplify Helm deployment around chart defaults, removing environment-specific
  values profiles.
- Add repository-wide dependency synchronization targets.
- Replace inline shell-based local development workflows with reusable Python
  helpers and improve component Makefile dispatch.
- Extend the Helm deployment with the web UI service and runtime image settings.
- Remove the blue and green accent colors from the web UI; all colors now come
  from the theme stylesheets.

### Fixed

- Handle optional artifact grant secrets safely and preserve SQLite playback
  lock row counts.
- Retry transient invalid AssemblyAI summaries and reject empty summary results.

## v0.1.0 - 2026-11-20

### Added

- Add a FastAPI service with Keycloak authentication, PostgreSQL metadata,
  MinIO artifact storage, NATS-backed processing, and MCP integration.
- Add Helm deployment configuration, local Keycloak setup, and backup and
  restore scripts for homelab operations.
- Add a React web UI for recording, conversation review, transcript and summary
  processing, and OIDC sign-in.
- Add an initial Android capture app scaffold with foreground recording, a
  home-screen widget, offline storage, and sync work.
- Add component-specific documentation, acceptance and release contracts, and
  automated API, web, and mobile tests.

### Changed

- Restructure the repository as a monorepo with separate API, web UI, mobile
  UI, documentation, and infrastructure components.
- Replace the original API package layout with the new API service and worker architecture.
