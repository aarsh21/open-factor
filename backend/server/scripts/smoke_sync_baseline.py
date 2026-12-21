"""Smoke scenario: first sync push, backup snapshot and account isolation."""

from __future__ import annotations

from smoke_runtime import SmokeContext, SmokeState, run_cli, verify_backup
from smoke_support import (
    WORKOUT_NOTE,
    assert_error_body,
    check,
    log,
    workout,
)


def run_sync_baseline(ctx: SmokeContext, state: SmokeState) -> None:
    client = ctx.client
    status, summary = client.request(
        "GET", "/v1/sync/summary", token=state.alice_token
    )
    check(status == 200 and isinstance(summary, dict), "alice summary failed")
    check(summary.get("count") == 0, "new account summary count is not zero")
    generation = summary.get("generation")
    check(isinstance(generation, str) and bool(generation), "summary generation is missing")
    state.generation = generation
    status, bob_summary = client.request(
        "GET", "/v1/sync/summary", token=state.bob_token
    )
    check(status == 200 and bob_summary.get("count") == 0, "bob summary failed")

    status, pull0 = client.request(
        "GET",
        f"/v1/sync/pull?generation={generation}&after=0&limit=16",
        token=state.alice_token,
    )
    check(status == 200 and isinstance(pull0, dict), "initial pull failed")
    check(pull0.get("changes") == [], "initial pull is not empty")
    check(pull0.get("more") is False, "initial pull should not have more pages")
    check(isinstance(pull0.get("cursor"), int), "initial pull cursor is missing")
    log("summary and empty initial pull start at count 0")

    first_op = {
        "opId": "smoke-op-1",
        "id": "smoke-workout-1",
        "baseVersion": 0,
        "workout": workout(80.5, WORKOUT_NOTE),
    }
    push_body = {"generation": generation, "operations": [first_op]}
    status, pushed = client.request(
        "POST", "/v1/sync/push", push_body, token=state.alice_token
    )
    check(status == 200 and isinstance(pushed, dict), f"first push returned {status}")
    results = pushed.get("results")
    check(
        isinstance(results, list)
        and len(results) == 1
        and results[0].get("opId") == "smoke-op-1"
        and results[0].get("status") == "ok"
        and results[0].get("version") == 1,
        "first push result is malformed",
    )

    # Retrying an identical operation must be idempotent.
    status, retried = client.request(
        "POST", "/v1/sync/push", push_body, token=state.alice_token
    )
    check(
        status == 200 and retried.get("results") == results,
        "idempotent retry changed the result",
    )
    status, summary = client.request(
        "GET", "/v1/sync/summary", token=state.alice_token
    )
    check(
        status == 200 and summary.get("count") == 1,
        "retry duplicated the workout",
    )
    log("push accepts a finished workout and is idempotent on retry")

    # Reusing an operation id with different content must fail.
    changed_op = {
        "opId": "smoke-op-1",
        "id": "smoke-workout-1",
        "baseVersion": 0,
        "workout": workout(81.5, WORKOUT_NOTE),
    }
    status, reused = client.request(
        "POST",
        "/v1/sync/push",
        {"generation": generation, "operations": [changed_op]},
        token=state.alice_token,
    )
    assert_error_body(status, reused, "reused operation id with different content")
    log("reusing an operation id with different content is rejected")

    status, pull1 = client.request(
        "GET",
        f"/v1/sync/pull?generation={generation}&after=0&limit=16",
        token=state.alice_token,
    )
    check(status == 200, f"pull after first push returned {status}")
    changes = pull1.get("changes")
    check(isinstance(changes, list) and len(changes) == 1, "pull after push has wrong length")
    change = changes[0]
    check(
        change.get("id") == "smoke-workout-1" and change.get("version") == 1,
        "pulled change identity/version is wrong",
    )
    pulled_workout = change.get("workout")
    check(
        isinstance(pulled_workout, dict)
        and pulled_workout.get("exercises", [{}])[0]
        .get("sets", [{}])[0]
        .get("weightKg")
        == 80.5
        and pulled_workout.get("exercises", [{}])[0].get("exerciseName")
        == "Barbell Bench Press"
        and pulled_workout.get("exercises", [{}])[0].get("notes") == WORKOUT_NOTE,
        "pulled workout fields changed",
    )
    cursor1 = pull1.get("cursor")
    check(isinstance(cursor1, int), "pull cursor is missing")
    state.first_cursor = cursor1
    check(pull1.get("more") is False, "single change should fit one page")
    log("pull returns the ordered workout with fields and order preserved")

    # Keep the original account-scoped state for the restore drill.
    run_cli(ctx.binary, ctx.env, ["backup", str(ctx.backup_path)])
    verify_backup(ctx.backup_path)
    run_cli(ctx.binary, ctx.env, ["backup", str(ctx.backup_path)], expect=None)
    run_cli(ctx.binary, ctx.env, ["backup", "--force", str(ctx.backup_path)])
    verify_backup(ctx.backup_path)
    log(
        "online backup produces an integrity-checked SQLite copy and refuses accidental overwrite"
    )

    # Another account cannot read or affect Alice's data or sessions.
    status, bob_pull = client.request(
        "GET",
        f"/v1/sync/pull?generation={generation}&after=0&limit=16",
        token=state.bob_token,
    )
    check(status == 200 and bob_pull.get("changes") == [], "bob can see alice changes")
    status, _ = client.request(
        "DELETE", f"/v1/sessions/{state.alice_session}", token=state.bob_token
    )
    check(status in (403, 404), f"cross-account session delete returned {status}")
    status, _ = client.request("GET", "/v1/sessions", token=state.alice_token)
    check(status == 200, "bob's delete attempt revoked alice's session")
    log("account isolation keeps summaries, changes and sessions separate")
