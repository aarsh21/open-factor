"""Smoke scenario: backup restore drill and sensitive-log audit."""

from __future__ import annotations

import os
import shutil
from pathlib import Path

from smoke_runtime import SmokeContext, SmokeState, run_cli
from smoke_support import (
    ALICE_NEW_PASSWORD,
    ALICE_PASSWORD,
    BOB_PASSWORD,
    WORKOUT_NAME,
    WORKOUT_NOTE,
    check,
    log,
)


def run_restore(ctx: SmokeContext, state: SmokeState) -> None:
    client = ctx.client

    # restore = stop, replace the database file (remove WAL/SHM), reset generation, start.
    ctx.stop()
    for suffix in ("", "-wal", "-shm", "-journal"):
        Path(str(ctx.db_path) + suffix).unlink(missing_ok=True)
    shutil.copy2(ctx.backup_path, ctx.db_path)
    os.chmod(ctx.db_path, 0o600)
    run_cli(ctx.binary, ctx.env, ["reset-generation"])
    ctx.start()
    ctx.wait_ready()

    status, restored_summary = client.request(
        "GET", "/v1/sync/summary", token=state.alice_token
    )
    check(
        status == 200 and restored_summary.get("count") == 1,
        "restored backup does not contain the backed-up workout",
    )
    new_generation = restored_summary.get("generation")
    check(
        isinstance(new_generation, str)
        and bool(new_generation)
        and new_generation != state.generation,
        "reset-generation did not change the generation",
    )
    status, _ = client.request(
        "GET",
        f"/v1/sync/pull?generation={state.generation}&after=0&limit=16",
        token=state.alice_token,
    )
    check(status == 409, f"old generation after restore returned {status}, expected 409")
    status, restored_pull = client.request(
        "GET",
        f"/v1/sync/pull?generation={new_generation}&after=0&limit=16",
        token=state.alice_token,
    )
    restored_changes = restored_pull.get("changes", [])
    check(
        status == 200
        and len(restored_changes) == 1
        and restored_changes[0].get("version") == 1
        and restored_changes[0].get("workout", {})
        .get("exercises", [{}])[0]
        .get("sets", [{}])[0]
        .get("weightKg")
        == 80.5,
        "restored backup did not serve its original version 1 workout",
    )
    log("backup restore plus reset-generation reconciles clients cleanly")

    status, info_restored = client.request("GET", "/v1/info")
    check(
        status == 200 and info_restored.get("serverId") == state.server_id,
        "serverId changed across restore",
    )

    ctx.stop()
    run_cli(ctx.binary, ctx.env, ["healthcheck"], expect=None, timeout=10)
    log("healthcheck reports failure again after shutdown")

    # Secrets, tokens and note/body content must never appear in server logs.
    server_log = ctx.log_path.read_text(encoding="utf-8", errors="replace")
    for forbidden in (
        "alice",
        "bob",
        ALICE_PASSWORD,
        ALICE_NEW_PASSWORD,
        BOB_PASSWORD,
        state.alice_token,
        state.bob_token,
        state.second_token,
        WORKOUT_NOTE,
        WORKOUT_NAME,
    ):
        check(forbidden not in server_log, "sensitive value appeared in server logs")
    log("server logs contain no passwords, tokens, names or workout content")
