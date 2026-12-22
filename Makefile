default: help

## ==== Quality Control ================================================================================================

qa: qa/full  ## Shortcut for qa/full

qa/full: qa/api qa/web qa/android  ## Run the full set of quality checks
	@echo "All quality checks pass!"

qa/api:  ## Run api quality checks
	$(MAKE) -C api qa

qa/web:  ## Run web quality checks
	$(MAKE) -C web-ui check

qa/android:  ## Run Android quality checks
	$(MAKE) -C android-ui qa


## ==== Container Images ================================================================================================

images/build:  ## Build separate API and web UI images
	docker build --tag muninn-api:local --file api/Dockerfile .
	docker build --tag muninn-web:local --file web-ui/Dockerfile .


## ==== Local Development ==============================================================================================

DEVSPACE_NS ?= muninn-local
DEV_API_PORT ?= 15000
DEV_WEB_PORT ?= 14173
DEV_APK_PORT ?= 18880
MUNINN_API_BASE_URL ?= http://10.0.2.2:5000
MUNINN_OIDC_ISSUER_URL ?= http://10.0.2.2:18180/realms/master
ADB_SERIAL ?=
ADB_ARGS := $(if $(ADB_SERIAL),-s $(ADB_SERIAL),)

dev/preflight:
	@scripts/dev_preflight.py $(DEVSPACE_NS) $(DEV_WEB_PORT)

dev/up: dev/preflight web-ui/build android-ui/build dev/keycloak-setup  ## Build and start the local dev environment
	@DEV_API_PORT=$(DEV_API_PORT) scripts/dev_up.py $(DEVSPACE_NS) --web-port=$(DEV_WEB_PORT) --apk-port=$(DEV_APK_PORT)

dev/android-deploy: export MUNINN_API_BASE_URL = http://127.0.0.1:5000
dev/android-deploy: export MUNINN_OIDC_ISSUER_URL = http://localhost:18180/realms/master
dev/android-deploy: dev/keycloak-setup android-ui/build  ## Build, install, configure, and launch the Android app on a USB device
	@set -eu; \
	command -v adb >/dev/null; \
	adb $(ADB_ARGS) start-server; \
	adb $(ADB_ARGS) wait-for-device; \
	test "$$(adb $(ADB_ARGS) get-state)" = device; \
	adb $(ADB_ARGS) reverse --remove tcp:5000 >/dev/null 2>&1 || true; \
	adb $(ADB_ARGS) reverse tcp:5000 tcp:$(DEV_API_PORT); \
	adb $(ADB_ARGS) reverse --remove tcp:18180 >/dev/null 2>&1 || true; \
	adb $(ADB_ARGS) reverse tcp:18180 tcp:18180; \
	adb $(ADB_ARGS) install -r -d android-ui/app/build/outputs/apk/debug/app-debug.apk || { \
		adb $(ADB_ARGS) uninstall app.muninn.capture || true; \
		adb $(ADB_ARGS) install android-ui/app/build/outputs/apk/debug/app-debug.apk; \
	}; \
	adb $(ADB_ARGS) shell pm grant app.muninn.capture android.permission.RECORD_AUDIO || true; \
	adb $(ADB_ARGS) shell am force-stop app.muninn.capture; \
	adb $(ADB_ARGS) shell monkey -p app.muninn.capture 1 >/dev/null

dev/clean: export CONFIRM_MESSAGE=This deletes the entire $(DEVSPACE_NS) namespace and all deployed resources. Continue?
dev/clean: _confirm  ## Destroy the local Muninn namespace and all deployed resources
	@set -e
	$(MAKE) dev/down
	kubectl delete namespace "$(DEVSPACE_NS)" --ignore-not-found=true --wait=true


dev/down:  ## Force the devspace containers to stop
	@scripts/dev_down.py $(DEVSPACE_NS)


dev/secrets:
	@scripts/dev_secrets.py $(DEVSPACE_NS)

dev/keycloak-setup: export MUNINN_WEB_PORT = $(DEV_WEB_PORT)
dev/keycloak-setup:
	@scripts/keycloak_setup.py $(DEVSPACE_NS)


dev/logs:  ## Tail logs from all local Muninn pods
	@scripts/dev_logs.py $(DEVSPACE_NS) $(if $(pod),--pod $(pod),)

dev/logs/%:  ## Tail logs from specific local Muninn pods (e.g. make dev/logs/api)
	@scripts/dev_logs.py $(DEVSPACE_NS) --pod=$*


## ==== Dependencies ===================================================================================================

sync: sync/api sync/docs sync/web  ## Sync dependencies in all subprojects from their lockfiles
	@echo "All subproject dependencies synced!"

sync/api:  ## Sync api Python dependencies from uv.lock
	uv sync --locked --all-groups --directory api

sync/docs:  ## Sync docs Python dependencies from uv.lock
	uv sync --directory docs

sync/web:  ## Install web-ui JavaScript dependencies from pnpm-lock.yaml
	$(MAKE) -C web-ui install


## ==== Subfolder Dispatch =============================================================================================

api: api/default
api/%:  ## Dispatch to api Makefile
	@$(MAKE) -C api $*

docs: docs/default
docs/%:  ## Dispatch to docs Makefile
	@$(MAKE) -C docs $*

infra: infra/default
infra/%:  ## Dispatch to infra Makefile
	@$(MAKE) -C infra $*

android-ui: android-ui/default
android-ui/%:  ## Dispatch to android-ui Makefile
	@$(MAKE) -C android-ui $* MUNINN_API_BASE_URL=$(MUNINN_API_BASE_URL) MUNINN_OIDC_ISSUER_URL=$(MUNINN_OIDC_ISSUER_URL)

web-ui: web-ui/default
web-ui/%:  ## Dispatch to web-ui Makefile
	@$(MAKE) -C web-ui $*


## ==== Helpers ========================================================================================================

clean:  ## Clean up build artifacts and other junk
	@uv run pyclean . --debris
	@rm -rf .venv
	@rm -rf dist
	@rm -rf .ruff_cache
	@rm -rf .pytest_cache
	@rm -rf .mypy_cache
	@rm -f .coverage*
	@rm -f .junit.xml

help:  ## Show help message
	@awk "$$PRINT_HELP_PREAMBLE" $(MAKEFILE_LIST)


# ..... Make configuration .............................................................................................

.ONESHELL:
SHELL:=/bin/bash
.PHONY: default qa qa/full qa/api qa/web qa/android images/build \
	sync sync/api sync/docs sync/web \
	dev/preflight dev/up dev/down dev/clean dev/secrets dev/keycloak-setup dev/logs \
	infra android-ui dev/android-deploy \
	clean help


# ..... Color table for pretty printing ................................................................................

RED    := \033[31m
GREEN  := \033[32m
YELLOW := \033[33m
BLUE   := \033[34m
TEAL   := \033[36m
GRAY   := \033[90m
CLEAR  := \033[0m
ITALIC := \033[3m


# ..... Hidden auxiliary targets .......................................................................................

_confirm:  # Requires confirmation before proceeding (Do not use directly)
	@if [[ -z "$(CONFIRM)" ]]; then \
		printf '%s [y/N] ' "$${CONFIRM_MESSAGE:-Are you sure?}" && read ans && [ $${ans:-N} = y ]; \
	fi


# ..... Help printer ...................................................................................................

define PRINT_HELP_PREAMBLE
BEGIN {
	print "Usage: $(YELLOW)make <target>$(CLEAR)"
	print
	print "Targets:"
}
/^## =+ .+( =+)?/ {
    s = $$0
    sub(/^## =+ /, "", s)
    sub(/ =+/, "", s)
	printf("\n  %s:\n", s)
}
/^## -+ .+( -+)?/ {
    s = $$0
    sub(/^## -+ /, "", s)
    sub(/ -+/, "", s)
	printf("\n    $(TEAL)> %s$(CLEAR)\n", s)
}
/^[$$()% 0-9a-zA-Z_\/-]+(\\:[$$()% 0-9a-zA-Z_\/-]+)*:.*?##/ {
    t = $$0
    sub(/:.*/, "", t)
    h = $$0
    sub(/.?*##/, "", h)
    printf("    $(YELLOW)%-19s$(CLEAR) $(GRAY)$(ITALIC)%s$(CLEAR)\n", t, h)
}
endef
export PRINT_HELP_PREAMBLE
