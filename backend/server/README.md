# Open Factor sync server

An optional, self-hosted history sync server for Open Factor. It is one small Go process backed by SQLite: no account sign-up, no telemetry, no Redis and no separate database container. Phones continue to work offline; this server only stores finished workouts that an opted-in device uploads through the sync v1 API.

- **One process, one file:** SQLite in WAL mode at `/data/openfactor.db` (or `OF_DB`) with embedded migrations.
- **One small image:** ~18 MB Alpine image with a static musl Go binary, ca-certificates, non-root UID 10001; Compose runs it with a read-only root filesystem, all capabilities dropped and no privilege escalation.
- **Low memory:** tuned for a home server, NAS or small VPS; idle memory is about 12 MiB, with Compose defaults of `GOMEMLIMIT=64MiB` inside a `128m` container limit to leave room for Argon2id sign-ins.
- **Private by default:** loopback-only port publish, no default account or public sign-up, accounts created from the local console, TLS expected from a reverse proxy.

The v1 wire contract is [contracts/sync/v1/README.md](../../contracts/sync/v1/README.md). The larger design background is in the [self-hosting plan](../../docs/open-factor/SELF-HOSTING-PLAN.md). This server deliberately uses **SQLite instead of PostgreSQL**: one operator, one server, one persistent volume, and transactional sync with dramatically fewer moving parts and less memory. It is a single-node design; do not run multiple server replicas or processes against the same database file.

## Android clients

Use the service's HTTPS address in **Settings → Server & sync**. Sign in and manage sessions on Android. There is no web frontend: `/` returns 404, `/readyz` checks readiness, and `/v1/info` identifies the server and API version. See the [sync guide](../../docs/open-factor/SYNC.md) for the client workflow and live tests.

## Quick start with Docker Compose

Requirements: Docker Engine with Compose v2. Docker builds the image from this directory.

```sh
cd backend/server
cp .env.example .env          # optional; defaults already bind loopback and cap memory
docker compose up -d --build
docker compose ps
curl -fsS http://127.0.0.1:8080/healthz
```

Create the first account from the local console. There is no default password and no remote sign-up endpoint. `user add` reads the password from stdin (one line), so pipe it from a secret prompt and avoid shell history:

```sh
read -r -s -p 'New password: ' OF_PASSWORD; echo
printf '%s\n' "$OF_PASSWORD" | \
  docker compose exec -T server /usr/local/bin/openfactor user add alice
unset OF_PASSWORD
```

(or run `docker compose exec server /usr/local/bin/openfactor user add alice` interactively if the CLI prompts on a terminal). Sign in from the Android app using the HTTPS URL in front of this server. Plain HTTP works only for local checks; Android sync requires HTTPS provided by a reverse proxy.

Useful Compose commands:

```sh
docker compose logs -f server              # JSON logs by default
docker compose exec -T server /usr/local/bin/openfactor healthcheck
docker compose restart server
docker compose down                        # stops containers, keeps the data volume
docker compose down -v                     # DESTRUCTIVE: deletes the database volume
```

The persistent named volume is `open-factor-server_openfactor-data` and is mounted at `/data`. The database, `-wal` and `-shm` files live there. Updates: take a backup, then `docker compose build --pull && docker compose up -d --wait`. Embedded migrations run automatically on startup.

## Run Sync and RustFS as one Compose project

From `backend/server/`, set the three secrets documented in the [media setup](../media/README.md#dokploy) in the deployment environment. Never use sync account credentials as storage keys. Then run:

```sh
docker compose -f compose.yml -f compose.media.yml up -d --build --wait
curl --fail http://127.0.0.1:8080/readyz
curl --fail http://127.0.0.1:18310/readyz
```

This optional overlay requires a checkout containing both backend directories. It keeps the normal Sync service and SQLite volume and adds the pinned media API and RustFS under the same Compose project. Media listens on loopback port `OF_MEDIA_PORT` (default 18310). Route a separate HTTPS media hostname to it. RustFS has no published port, is on the media network only, and keeps its own `exercise-videos` volume. The Android media hostname is a build setting, independent of the login server.

**New installations start with an empty bucket.** [Upload and verify the indexed clips](../media/README.md#upload) separately. An existing Dokploy deployment can keep its media Compose service alongside the Sync application in the same project/environment. Do not start a second RustFS writer on an existing data directory, switch to a new empty volume, or delete the old stack. The combined Compose configuration is for new installations, not a data migration.

## Install without Docker

For development, a NAS with Go installed, or a systemd unit of your choice:

```sh
# Prerequisites: Go 1.25+, a C compiler (CGO builds mattn/go-sqlite3), GNU make, python3 for smoke tests.
cd backend/server
make test
make build                    # -> ./bin/openfactor
mkdir -p data
./bin/openfactor user add alice
OF_ADDR=127.0.0.1:8080 OF_DB=./data/openfactor.db ./bin/openfactor serve
```

Run it as a dedicated unprivileged user with an owned data directory and put a TLS reverse proxy in front. `make dev` builds and serves on `127.0.0.1:8080` with text/debug logs and `./data/openfactor.db`; `make watch` rebuilds and restarts on Go or SQL migration changes. Production should set `OF_DB` to an absolute path on local disk (not NFS/SMB), e.g. `/var/lib/open-factor/openfactor.db`.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `OF_ADDR` | `:8080` | HTTP listen address. Use `127.0.0.1:8080` when a host-side proxy is in front; `:8080` inside a container is fine because Compose publishes it on loopback only. |
| `OF_DB` | `./data/openfactor.db` | SQLite database path. The image overrides this to `/data/openfactor.db`. Parent directory must be writable by the server user; keep it on a local filesystem. |
| `OF_LOG_FORMAT` | `text` | `text` or `json`. The image and Compose default to `json` for container log collectors. |
| `OF_LOG_LEVEL` | `info` | Log verbosity (`debug`, `info`, `warn`, `error`). Debug temporary only. |
| `OF_TUNNEL_HOST` | empty (off) | Optional exact public hostname for a private origin behind Cloudflare Tunnel (`cloudflared`). When set, non-health requests require a matching `Host` and `CF-Visitor: {"scheme":"https"}`, plain HTTP GET/HEAD redirects to HTTPS without query strings, others get `403`, and HTTPS responses send HSTS. Leave empty with Caddy/Nginx/Traefik/Dokploy proxies. |
| `GOMEMLIMIT` | `64MiB` in image/Compose | Go runtime soft memory limit. Keep it below the container memory limit. |
| `OF_BIND_ADDR` | `127.0.0.1` | Compose-only host publish address. Keep loopback behind a proxy. |
| `OF_PORT` | `8080` | Compose-only host publish port. |
| `OF_MEM_LIMIT` | `128m` | Compose-only container memory limit. |
| `OF_MEM_RESERVATION` | `24m` | Compose-only soft memory reservation. |
| `OF_CPUS` | `1.0` | Compose-only CPU limit. |
| `OF_GOMEMLIMIT` | `64MiB` | Compose-only value passed to `GOMEMLIMIT`. |

For operators without console access, the optional `OF_INITIAL_ACCOUNT` is standard base64 of `username:argon2id-PHC-verifier` generated with the same hash parameters as the CLI. It works only when the accounts table is empty. Base64 is not encryption: handle this verifier as a secret, remove it from deployment configuration after first start and recreate the container. Never set it to a plaintext password. Prefer the interactive CLI.

There are no required server secrets in the environment. Account passwords are stored as Argon2id hashes; device bearer tokens are stored only as hashes by the server. `.env` is ignored by Git; copy `.env.example` and keep any `.env` private. The server never logs request bodies, `Authorization` headers, query strings, usernames, workout names, notes or exercise details.

## CLI reference

All commands use the same `OF_DB` database and honor `OF_ADDR`, `OF_DB`, `OF_LOG_FORMAT`/`OF_LOG_LEVEL` where they apply. `serve`, `user`, `backup`, `healthcheck` and `reset-generation` also accept flags such as `--addr`, `--db`, `--log-format`, `--log-level`, `--url`, `--timeout` and `--force`; run `openfactor <command> --help` for the exact set. Run commands as the same OS user as the service (or inside its container with `docker compose exec`/`run`).

| Command | Purpose |
| --- | --- |
| `openfactor` / `openfactor serve` | Start the HTTP sync server. `serve` is the default when no command is given. |
| `openfactor user add USERNAME` | Create an account. Reads the password from stdin; refuses duplicates. No default user exists. |
| `openfactor user passwd USERNAME` | Replace an account password from stdin and revoke all of that account's existing sessions. |
| `openfactor backup DEST` | Write a consistent online SQLite snapshot to `DEST` (`VACUUM INTO` plus `PRAGMA integrity_check`) with file mode `0600`. Safe while the server is running; refuses an existing destination unless `--force` is given. |
| `openfactor healthcheck` | Probe `GET /readyz` on the running server using `OF_ADDR` (or `--url`); exit 0 when healthy, non-zero otherwise. Used by Docker/Compose. Options include `--addr`, `--url` and `--timeout`. |
| `openfactor reset-generation` | Assign a new sync generation after a restore so phones detect the change and re-consent/reconcile instead of trusting old cursors. Run it offline before restarting the server. |

The CLI is intentionally local-only: it opens the configured database file directly (except `healthcheck`, which calls the HTTP server). Do not create users by calling the HTTP API from the internet; there is no such endpoint.

## HTTPS reverse proxy

The sync API must be reached over HTTPS. Keep Compose bound to `127.0.0.1:8080` and terminate TLS on the same host, or route to container port `8080` through your platform's private proxy network. Do not publish `8080` directly to the internet and do not use cleartext HTTP for real devices.

Caddy (automatic TLS):

```caddy
sync.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

Nginx:

```nginx
server {
    listen 443 ssl;
    http2 on;
    server_name sync.example.com;

    ssl_certificate     /etc/letsencrypt/live/sync.example.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/sync.example.com/privkey.pem;

    # The server enforces the 1 MiB JSON contract limit and returns JSON errors;
    # allow a little proxy overhead so the app's error is preserved.
    client_max_body_size 2m;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto https;
        proxy_read_timeout 30s;
        proxy_buffering off;
    }
}
```

Keep proxy access logs free of query strings (the pull endpoint carries `generation`, `after` and `limit`) or disable access logging for this host; the application itself never logs query strings. Use a certificate trusted by Android (for example Let's Encrypt); self-signed certificates are not trusted by the app unless installed by the user. If the proxy runs in another container, attach it to the same Compose network and `reverse_proxy server:8080` instead of publishing a public host port.

### Cloudflare Tunnel (optional)

For a private origin with no public inbound port, point `cloudflared` at `http://server:8080` and set `OF_TUNNEL_HOST=sync.example.com` (exact public hostname, no scheme or port). When this variable is set, non-health requests are rejected with `403 private_origin` unless `Host` matches and Cloudflare sends `CF-Visitor: {"scheme":"https"}`; plain-HTTP GET/HEAD requests redirect to HTTPS without query parameters, other plain-HTTP requests are rejected, and HTTPS responses include HSTS. Health probes (`/healthz`, `/readyz`) stay reachable locally for Docker. Do not set `OF_TUNNEL_HOST` when using Caddy/Nginx/Traefik/Dokploy directly, because those requests have no `CF-Visitor` header.

### Dokploy

1. Create a Compose application from the repository with Compose path `backend/server/compose.yml`; the build context is this directory and uses the checked-in `Dockerfile`.
2. Set environment variables from `.env.example` in Dokploy, or leave defaults. Keep `OF_BIND_ADDR=127.0.0.1` unless your platform proxy needs a host-published port; route the chosen HTTPS domain to service `server`, container port `8080`.
3. Keep the named volume `openfactor-data` across deployments and back it up. Do not enable an external/public database port; there is no database container.
4. After the first deploy, open a Dokploy terminal/`docker compose exec` for service `server` and run `/usr/local/bin/openfactor user add alice` with the password on stdin. Confirm `curl -fsS https://<domain>/readyz`.
5. For backups, run inside the container to the persistent volume and copy off-host, for example:
   ```sh
   docker compose exec -T server sh -c \
     'mkdir -p /data/backups && /usr/local/bin/openfactor backup /data/backups/openfactor-$(date -u +%Y%m%dT%H%M%SZ).db'
   mkdir -p backups
   docker compose cp server:/data/backups/openfactor-<timestamp>.db ./backups/
   ```
   Then copy the encrypted backup off the host.

## Backup, restore and upgrades

**Sync is not a backup.** Deleting a workout in the app can propagate to every device and to the server. Keep periodic off-host, encrypted backups of the server database and test restores.

### Online backup

`backup` uses SQLite's online `VACUUM INTO` snapshot and validates it with `PRAGMA integrity_check` before publishing, so it produces a standalone, transactionally consistent `.db` file even while the server is serving requests. It writes mode `0600`, creates the parent directory if needed, and refuses to overwrite an existing destination unless `--force` is passed. The WAL and SHM files are not needed with the backup file.

```sh
# Docker Compose: write inside the volume, then copy out.
docker compose exec -T server sh -c \
  'mkdir -p /data/backups && /usr/local/bin/openfactor backup /data/backups/openfactor-$(date -u +%Y%m%dT%H%M%SZ).db'
mkdir -p backups
docker compose cp server:/data/backups/openfactor-<timestamp>.db ./backups/

# Local binary:
mkdir -p backups
OF_DB=./data/openfactor.db ./bin/openfactor backup "backups/openfactor-$(date -u +%Y%m%dT%H%M%SZ).db"
```

Verify the copy and store it off-host with encryption (for example `age`, `gpg` or your backup tool). The file contains password hashes, session token hashes and workout history in plaintext, so protect it accordingly:

```sh
sqlite3 backups/openfactor-<timestamp>.db 'PRAGMA integrity_check;'   # must print "ok"
age -r <your-recipient> -o backups/openfactor-<timestamp>.db.age backups/openfactor-<timestamp>.db
```

A simple cron/systemd timer can run the backup command and prune old local copies. Keep at least one copy off the server.

### Restore (and generation reset)

Restoring an older database would leave the sync generation unchanged, so phones with newer cursors could trust stale positions. **Always run `reset-generation` after restoring an older backup, before starting the server again.** This gives the server a fresh generation; phones see the mismatch, keep their local copies, and require a new consent/merge instead of trusting old bookmarks.

For Docker Compose (no root or extra capabilities needed):

```sh
docker compose stop server

# Stream the backup into the volume as UID 10001, write a fresh 0600 database,
# then remove the old database and any stale WAL/SHM files.
cat "$PWD/backups/openfactor-<timestamp>.db" | \
  docker compose run --rm -T --no-deps --user 10001:10001 --entrypoint sh server -c '
    set -eu
    umask 077
    cat > /data/openfactor.db.restore
    chmod 0600 /data/openfactor.db.restore
    rm -f /data/openfactor.db /data/openfactor.db-wal /data/openfactor.db-shm /data/openfactor.db-journal
    mv /data/openfactor.db.restore /data/openfactor.db
  '

# Run as the normal non-root image user so new WAL/SHM files remain writable.
docker compose run --rm --no-deps server reset-generation
docker compose up -d --wait
docker compose exec -T server /usr/local/bin/openfactor healthcheck
```

For a local binary/service:

```sh
# Stop the running service first (for example: systemctl stop open-factor).
rm -f data/openfactor.db data/openfactor.db-wal data/openfactor.db-shm data/openfactor.db-journal
install -m 600 backups/openfactor-<timestamp>.db data/openfactor.db
OF_DB=./data/openfactor.db ./bin/openfactor reset-generation
# Start the service again, then verify healthcheck and /readyz.
```

Never copy a backup over a live database file, and always remove stale `-wal`/`-shm` files when replacing the database offline. Keep a copy of the broken database before destructive recovery. After restore, disconnect and reconnect each phone in Server & sync and review the merge before confirming.

### Upgrades

1. Take a fresh `backup` and copy it off-host.
2. Update the image/source (`docker compose build --pull` or pull your built release image).
3. Start the new version (`docker compose up -d --wait`). Embedded SQL migrations run at startup; if startup fails, inspect `docker compose logs server`, restore the pre-upgrade backup with the restore procedure above, and re-run `reset-generation` if you restored an older state.
4. Confirm `/healthz`, `/readyz`, and `openfactor healthcheck`.

There is no automatic downgrade path; restore the pre-upgrade backup if you must roll back.

## Troubleshooting

| Symptom | Cause and fix |
| --- | --- |
| `permission denied` opening `/data/openfactor.db` | The data directory is not writable by UID 10001. Use the named Compose volume (it inherits ownership) or `chown -R 10001:10001 ./data` for a bind mount. Never switch the container to root as a fix. |
| `database is locked` / slow requests | Another process or replica is using the same database, or the database is on NFS/SMB. Run exactly one server container against the volume and keep the file on local disk. CLI commands briefly open the same database; retry if a backup overlaps a write. |
| Container is `unhealthy` or `healthcheck` fails | Check `docker compose logs server`, confirm `OF_ADDR` matches the container port, and probe `curl http://127.0.0.1:${OF_PORT:-8080}/readyz`. A failed readiness check usually means the database cannot be opened or migrated. |
| Cannot sign in (`401`) | Wrong password or the device session was revoked. Reset with `openfactor user passwd USERNAME` (stdin) locally, or create a new session from the app. There is no recovery email or public signup. |
| Phone reports generation mismatch / `409` | Expected after `reset-generation` or a restore, or if a phone holds a cursor from an older generation. Re-run the app's connect/merge flow and review both copies. Do not bypass the prompt by editing the database. |
| `409` on pull with a valid generation | The cursor is from another account/generation or ahead of the server. Reset the app's sync connection to pull again from 0 after re-consent. |
| `413` / request too large | The contract limits requests to 1 MiB, one workout to 256 KiB and a batch to 32 operations. Batch or retry from the app; do not raise proxy limits as a workaround. |
| TLS / network error in the app | Use an `https://` URL with a certificate trusted by Android, ensure the proxy forwards to port 8080, and avoid redirects on API paths. Plain HTTP is for local curl checks only. |
| Container killed/OOM under load | Keep `OF_GOMEMLIMIT` below `OF_MEM_LIMIT` (defaults 64MiB/128m). Idle memory is about 12 MiB; each Argon2id sign-in briefly allocates about 32 MiB, so keep headroom for sign-ins. Check `docker stats` and logs before changing limits. |
| Backup file fails `integrity_check` | The destination was probably on a full or failing disk, or was copied while stale WAL/SHM files were mixed in. Use the `backup` command, verify before copying off-host, and retry. |

Logs are structured JSON when `OF_LOG_FORMAT=json`; use `OF_LOG_LEVEL=debug` temporarily when diagnosing startup/migration issues. Do not paste Authorization tokens, passwords or full backup files into bug reports.

## Development and CI

Requirements: Go 1.25+, C compiler (`gcc`/`musl-dev`) for CGO SQLite, GNU make, Python 3 for the smoke test.

```sh
cd backend/server
make help          # list targets
make build         # bin/openfactor
make dev           # run on 127.0.0.1:8080 with ./data/openfactor.db
make watch         # rebuild/restart on Go or migration changes
make test          # go test ./...
make race          # go test -race ./...
make lint          # gofmt check, go vet, optional staticcheck, sh -n, py_compile
make bench         # benchmarks with -benchmem
make smoke         # synthetic CLI + HTTP end-to-end test in a temp directory
make image         # docker build the local image
make image-multiarch  # buildx linux/amd64 + linux/arm64 OCI archive (no push)
```

The direct commands are ordinary Go commands with CGO enabled, for example `CGO_ENABLED=1 go test -race ./...`. The multi-architecture target needs a buildx `docker-container` builder with QEMU/binfmt for arm64; CI installs QEMU and uses the `docker-container` driver. The `test` job in [.github/workflows/server.yml](../../.github/workflows/server.yml) runs lint, unit tests, race detector and the synthetic smoke test on Go 1.25; the `image` job builds both architectures and verifies the hardened image starts as UID 10001, passes its Docker healthcheck and serves `/healthz` and `/readyz`.

`make smoke` starts a disposable server on an ephemeral loopback port with a temporary SQLite file. It uses the real CLI and HTTP endpoints to verify health/readiness, local account creation and password rotation, login/device sessions and revocation, account isolation, idempotent push, stale-write conflicts, deletion markers, generation errors, online backup integrity, restore plus `reset-generation`, and that logs contain no passwords, tokens, names or workout content. It never reads or writes `./data` or any real account.

## API and storage notes

The Android client uses the [sync v1 contract](../../contracts/sync/v1/README.md): health/readiness, server info, local-account sessions and session revocation, sync summary, bounded push and paginated pull. There is no exercise media, public sign-up, password reset by email or public admin API. Exercise video media remains a separate optional service (`backend/media/`).

- All API traffic should be HTTPS in front of the server; the server speaks plain HTTP to a trusted local proxy.
- SQLite runs in WAL mode with a busy timeout; writes are serialized per account so cursors are strictly increasing and pushes are transactional with operation receipts, version checks and deletion markers.
- Operation IDs are idempotent; reusing an operation ID with different content is rejected. A stale `baseVersion` returns a `conflict` with the current server copy instead of overwriting it, and push responses never advance the pull cursor.
- `backup` uses the SQLite online `VACUUM INTO` snapshot with an integrity check; `reset-generation` changes the sync generation after restore.
- Maximum HTTP request is 1 MiB, one workout JSON object is up to 256 KiB, and a push batch is up to 32 operations. Credentials and workout content are never logged.
