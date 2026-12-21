# Open Factor sync server
#
# Requires Go 1.25 and a C compiler (github.com/mattn/go-sqlite3 uses CGO).
# GNU make is optional: every target is a shortcut for a command you can run
# directly; see README.md.

SHELL := /bin/sh
.DEFAULT_GOAL := help

GO ?= go
CGO_ENABLED := 1
BIN_DIR ?= bin
BIN ?= $(BIN_DIR)/openfactor
PKG ?= ./cmd/openfactor
GO_ENV := CGO_ENABLED=$(CGO_ENABLED)

.PHONY: help dev watch build test race bench lint smoke clean image image-multiarch

help: ## Show available targets
	@awk 'BEGIN {FS = ":.*## "} /^[a-zA-Z0-9_-]+:.*## / {printf "  %-16s %s\n", $$1, $$2}' $(MAKEFILE_LIST)

build: ## Build the local openfactor binary into bin/
	@mkdir -p $(BIN_DIR)
	$(GO_ENV) $(GO) build -trimpath -buildvcs=false -o $(BIN) $(PKG)

dev: build ## Build and serve locally on loopback with text logs and ./data
	@mkdir -p data
	@OF_ADDR="$${OF_ADDR:-127.0.0.1:8080}" \
	 OF_DB="$${OF_DB:-./data/openfactor.db}" \
	 OF_LOG_FORMAT="$${OF_LOG_FORMAT:-text}" \
	 OF_LOG_LEVEL="$${OF_LOG_LEVEL:-debug}" \
	 $(BIN) serve

watch: ## Rebuild and restart automatically when Go files or migrations change
	@./scripts/watch.sh

test: ## Run all Go tests (CGO enabled for SQLite)
	$(GO_ENV) $(GO) test ./...

race: ## Run all Go tests with the race detector
	$(GO_ENV) $(GO) test -race ./...

bench: ## Run benchmarks with allocation counts (no unit tests)
	$(GO_ENV) $(GO) test -run '^$$' -bench . -benchmem ./...

lint: ## Check formatting, go vet, optional staticcheck and shell syntax
	@files=$$(find . -type f -name '*.go' -not -path './.git/*' | sort); \
	 if [ -n "$$files" ]; then \
	   bad=$$(gofmt -l $$files); \
	   if [ -n "$$bad" ]; then echo "gofmt needed:"; echo "$$bad"; exit 1; fi; \
	 fi
	$(GO_ENV) $(GO) vet ./...
	@if command -v staticcheck >/dev/null 2>&1; then \
	   echo "staticcheck ./..."; staticcheck ./...; \
	 else \
	   echo "staticcheck not installed; skipped (install: go install honnef.co/go/tools/cmd/staticcheck@latest)"; \
	 fi
	@for f in scripts/*.sh; do [ -e "$$f" ] || continue; echo "sh -n $$f"; sh -n "$$f"; done
	@if command -v python3 >/dev/null 2>&1 && [ -f scripts/smoke.py ]; then \
	   python3 -m py_compile scripts/*.py && rm -rf scripts/__pycache__; \
	 fi

smoke: build ## Run the synthetic CLI + HTTP end-to-end smoke test
	@python3 -I ./scripts/smoke.py --bin ./$(BIN)

image: ## Build the local single-architecture container image
	docker build -t open-factor-server:local .

image-multiarch: ## Build linux/amd64 + linux/arm64 images (OCI output, no push)
	@mkdir -p dist
	@builder="$${BUILDX_BUILDER:-open-factor-builder}"; \
	 if ! docker buildx inspect "$$builder" >/dev/null 2>&1; then \
	   echo "creating buildx builder $$builder (arm64 needs QEMU/binfmt)"; \
	   docker buildx create --name "$$builder" --driver docker-container >/dev/null; \
	 fi; \
	 docker buildx build --builder "$$builder" --platform linux/amd64,linux/arm64 \
	   -t open-factor-server:local \
	   --output type=oci,dest=dist/open-factor-server.oci.tar .

clean: ## Remove local binaries, test output and build artifacts
	rm -rf $(BIN_DIR) dist coverage.out coverage.html scripts/__pycache__
