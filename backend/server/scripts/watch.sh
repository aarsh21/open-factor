#!/bin/sh
# Rebuild and restart the local sync server whenever Go sources or SQL
# migrations change. Uses only POSIX utilities plus the Go toolchain.
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$ROOT"

mkdir -p bin data
PID=""

cleanup() {
  trap - EXIT INT TERM
  if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
    kill -TERM "$PID" 2>/dev/null || true
    wait "$PID" 2>/dev/null || true
  fi
}
trap cleanup EXIT INT TERM

snapshot() {
  find . -type f \
    \( -name '*.go' -o -name 'go.mod' -o -name 'go.sum' -o -name '*.sql' \) \
    -not -path './bin/*' -not -path './data/*' -not -path './dist/*' -not -path './.git/*' \
    -print | LC_ALL=C sort | while IFS= read -r file; do
      cksum "$file"
    done
}

build_binary() {
  tmp="bin/.openfactor.watch.$$"
  if CGO_ENABLED=1 go build -trimpath -buildvcs=false -o "$tmp" ./cmd/openfactor; then
    mv "$tmp" bin/openfactor
    return 0
  fi
  rm -f "$tmp"
  return 1
}

start_server() {
  OF_ADDR=${OF_ADDR:-127.0.0.1:8080}
  OF_DB=${OF_DB:-./data/openfactor.db}
  OF_LOG_FORMAT=${OF_LOG_FORMAT:-text}
  OF_LOG_LEVEL=${OF_LOG_LEVEL:-debug}
  export OF_ADDR OF_DB OF_LOG_FORMAT OF_LOG_LEVEL
  mkdir -p "$(dirname "$OF_DB")" 2>/dev/null || true
  ./bin/openfactor serve &
  PID=$!
  echo "[watch] serving on $OF_ADDR with database $OF_DB (pid $PID)"
}

stop_server() {
  if [ -n "$PID" ]; then
    kill -TERM "$PID" 2>/dev/null || true
    wait "$PID" 2>/dev/null || true
    PID=""
  fi
}

last=$(snapshot)
echo "[watch] building..."
if build_binary; then
  start_server
else
  echo "[watch] build failed; waiting for a file change"
fi

while :; do
  sleep "${WATCH_INTERVAL:-1}"
  now=$(snapshot)
  if [ "$now" != "$last" ]; then
    last=$now
    sleep 0.2
    last=$(snapshot)
    echo "[watch] change detected; rebuilding..."
    stop_server
    if build_binary; then
      start_server
    else
      echo "[watch] build failed; waiting for a file change"
    fi
  elif [ -n "$PID" ] && ! kill -0 "$PID" 2>/dev/null; then
    wait "$PID" 2>/dev/null || true
    PID=""
    echo "[watch] server exited; waiting for a file change"
  fi
done
