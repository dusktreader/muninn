default: help

## ==== Quality Control ================================================================================================

qa: qa/full  ## Shortcut for qa/full

qa/full: qa/api qa/web qa/mobile  ## Run the full set of quality checks
	@echo "All quality checks pass!"

qa/api:  ## Run api quality checks
	$(MAKE) -C api qa

qa/web:  ## Run web quality checks
	$(MAKE) -C web-ui check

qa/mobile:  ## Run mobile quality checks
	$(MAKE) -C mobile-ui qa


## ==== Container Images ================================================================================================

images/build:  ## Build separate API and web UI images
	docker build --tag muninn-api:local --file api/Dockerfile .
	docker build --tag muninn-web:local --file web-ui/Dockerfile .


## ==== Local Development ==============================================================================================

DEVSPACE_NS ?= muninn-local
DEV_WEB_PORT ?= 14173

dev/preflight:
	@scripts/dev_preflight.py $(DEVSPACE_NS) $(DEV_WEB_PORT)

dev/up: dev/preflight web-ui/build dev/keycloak-setup  ## Build and start the local API, dependencies, and web client
	@scripts/dev_up.py $(DEVSPACE_NS) $(DEV_WEB_PORT)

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

mobile-ui: mobile-ui/default
mobile-ui/%:  ## Dispatch to mobile-ui Makefile
	@$(MAKE) -C mobile-ui $*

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
.PHONY: default qa qa/full qa/api qa/web qa/mobile images/build \
	sync sync/api sync/docs sync/web \
	dev/preflight dev/up dev/down dev/clean dev/secrets dev/keycloak-setup dev/logs \
	infra mobile-ui \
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
