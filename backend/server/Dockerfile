# syntax=docker/dockerfile:1

# Build a static single-process Go binary with the bundled SQLite C source.
FROM golang:1.25-alpine@sha256:1ae0735f00daffa3aaf1363a5184c0d2dc55c78e3db4ec70241cdac97bf84b59 AS build

RUN apk add --no-cache gcc musl-dev

WORKDIR /src
ENV CGO_ENABLED=1 GOTOOLCHAIN=local

COPY go.mod go.sum ./
RUN go mod download && go mod verify

COPY . .
ARG TARGETOS=linux
ARG TARGETARCH
RUN mkdir -p /out \
 && GOOS="${TARGETOS}" GOARCH="${TARGETARCH:-$(go env GOARCH)}" CGO_ENABLED=1 \
    go build -trimpath -buildvcs=false \
      -tags 'netgo,osusergo,sqlite_omit_load_extension' \
      -ldflags="-s -w -extldflags=-static" \
      -o /out/openfactor ./cmd/openfactor

# Small, non-root runtime. ca-certificates stays available for outbound HTTPS
# and future integrations; the sync server itself needs no CA bundle to serve.
FROM alpine:3.22@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f AS runtime

RUN apk add --no-cache ca-certificates \
 && addgroup -S -g 10001 openfactor \
 && adduser -S -D -H -u 10001 -G openfactor -h /app -s /sbin/nologin openfactor \
 && mkdir -p /app /data \
 && chown 10001:10001 /app /data \
 && chmod 0700 /data

COPY --from=build --chown=10001:10001 /out/openfactor /usr/local/bin/openfactor

WORKDIR /app
ENV OF_ADDR=:8080 \
    OF_DB=/data/openfactor.db \
    OF_LOG_FORMAT=json \
    OF_LOG_LEVEL=info \
    GOMEMLIMIT=64MiB

EXPOSE 8080
VOLUME ["/data"]
USER 10001:10001
STOPSIGNAL SIGTERM

HEALTHCHECK --interval=10s --timeout=3s --start-period=3s --retries=3 \
  CMD ["/usr/local/bin/openfactor", "healthcheck"]

ENTRYPOINT ["/usr/local/bin/openfactor"]
CMD ["serve"]
