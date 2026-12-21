"""Smoke scenario: server bootstrap, CLI accounts and device sessions."""

from __future__ import annotations

from smoke_runtime import SmokeContext, SmokeState, run_cli
from smoke_support import (
    ALICE_NEW_PASSWORD,
    ALICE_PASSWORD,
    BOB_PASSWORD,
    assert_error_body,
    check,
    log,
    login,
)


def run_auth(ctx: SmokeContext, state: SmokeState) -> None:
    client = ctx.client
    log("binary executable and temporary workspace ready")

    # CLI refuse before server exists: healthcheck must be a failure when down.
    run_cli(ctx.binary, ctx.env, ["healthcheck"], expect=None, timeout=10)
    log("healthcheck reports failure while server is stopped")

    ctx.start()
    ctx.wait_ready()

    for path in ("/healthz", "/readyz"):
        status, _ = client.request("GET", path)
        check(status == 200, f"GET {path} returned {status}")
    log("health and readiness endpoints return 200")

    status, info = client.request("GET", "/v1/info")
    check(status == 200, f"GET /v1/info returned {status}")
    check(isinstance(info, dict), "info response is not an object")
    server_id = info.get("serverId")
    check(isinstance(server_id, str) and bool(server_id), "info serverId is missing")
    check(info.get("version") == 1, "info version is not 1")
    status_again, info_again = client.request("GET", "/v1/info")
    check(
        status_again == 200 and info_again.get("serverId") == server_id,
        "serverId is not stable",
    )
    state.server_id = server_id
    log("info exposes stable serverId and API version 1")

    run_cli(ctx.binary, ctx.env, ["healthcheck"])
    log("CLI healthcheck succeeds against the running server")

    status, payload = client.request("GET", "/v1/sync/summary")
    assert_error_body(status, payload, "unauthenticated sync summary")
    log("unauthenticated API request is rejected without a body leak")

    # Accounts are created only through the local CLI with a password on stdin.
    run_cli(
        ctx.binary,
        ctx.env,
        ["user", "add", "alice"],
        stdin_text=ALICE_PASSWORD + "\n",
    )
    run_cli(
        ctx.binary,
        ctx.env,
        ["user", "add", "bob"],
        stdin_text=BOB_PASSWORD + "\n",
    )
    run_cli(
        ctx.binary,
        ctx.env,
        ["user", "add", "alice"],
        stdin_text=ALICE_PASSWORD + "\n",
        expect=None,
    )
    log("CLI user add creates accounts and rejects duplicates")

    run_cli(
        ctx.binary,
        ctx.env,
        ["user", "passwd", "alice"],
        stdin_text=ALICE_NEW_PASSWORD + "\n",
    )
    status, _ = client.request(
        "POST",
        "/v1/sessions",
        {"username": "alice", "password": "wrong-password", "device": "Smoke Phone"},
    )
    check(status == 401, f"wrong password returned {status}, expected 401")
    status, _ = client.request(
        "POST",
        "/v1/sessions",
        {"username": "alice", "password": ALICE_PASSWORD, "device": "Smoke Phone"},
    )
    check(status == 401, f"old password returned {status}, expected 401")
    log("CLI user passwd rotates the password and old credentials fail")

    alice_login = login(client, "alice", ALICE_NEW_PASSWORD, "Smoke Phone")
    state.alice_token = alice_login["token"]
    state.alice_session = alice_login["sessionId"]
    state.alice_account = alice_login["accountId"]
    bob_login = login(client, "bob", BOB_PASSWORD, "Bob Phone")
    state.bob_token = bob_login["token"]
    state.bob_account = bob_login["accountId"]
    check(
        state.alice_account != state.bob_account,
        "accounts share an accountId",
    )

    status, sessions_body = client.request(
        "GET", "/v1/sessions", token=state.alice_token
    )
    check(status == 200 and isinstance(sessions_body, dict), "session list failed")
    sessions = sessions_body.get("sessions")
    check(isinstance(sessions, list) and len(sessions) == 1, "expected one active session")
    check(
        sessions[0].get("id") == state.alice_session
        and sessions[0].get("device") == "Smoke Phone"
        and isinstance(sessions[0].get("createdAt"), int),
        "session list entry is malformed",
    )
    log("login issues session tokens and lists the current device")
