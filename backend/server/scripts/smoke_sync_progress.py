"""Smoke scenario: conflicts, deletions, validation and session revocation."""

from __future__ import annotations

from smoke_runtime import SmokeContext, SmokeState
from smoke_support import (
    ALICE_NEW_PASSWORD,
    WORKOUT_NOTE,
    assert_error_body,
    check,
    log,
    login,
    workout,
)


def run_sync_progress(ctx: SmokeContext, state: SmokeState) -> None:
    client = ctx.client
    generation = state.generation

    # Updating creates version 2; a stale baseVersion reports a conflict.
    update_op = {
        "opId": "smoke-op-2",
        "id": "smoke-workout-1",
        "baseVersion": 1,
        "workout": workout(82.5, WORKOUT_NOTE),
    }
    status, updated = client.request(
        "POST",
        "/v1/sync/push",
        {"generation": generation, "operations": [update_op]},
        token=state.alice_token,
    )
    check(
        status == 200
        and updated.get("results", [{}])[0].get("status") == "ok"
        and updated.get("results", [{}])[0].get("version") == 2,
        "version 2 update failed",
    )
    stale_op = {
        "opId": "smoke-op-stale",
        "id": "smoke-workout-1",
        "baseVersion": 1,
        "workout": workout(85.0, WORKOUT_NOTE),
    }
    status, stale = client.request(
        "POST",
        "/v1/sync/push",
        {"generation": generation, "operations": [stale_op]},
        token=state.alice_token,
    )
    check(status == 200 and isinstance(stale, dict), f"stale push returned {status}")
    stale_result = stale.get("results", [{}])[0]
    stale_workout = stale_result.get("workout")
    check(
        stale_result.get("opId") == "smoke-op-stale"
        and stale_result.get("status") == "conflict"
        and stale_result.get("version") == 2
        and isinstance(stale_workout, dict)
        and stale_workout.get("exercises", [{}])[0]
        .get("sets", [{}])[0]
        .get("weightKg")
        == 82.5,
        "stale push did not report the current server copy",
    )
    status, pull2 = client.request(
        "GET",
        f"/v1/sync/pull?generation={generation}&after={state.first_cursor}&limit=16",
        token=state.alice_token,
    )
    check(
        status == 200
        and len(pull2.get("changes", [])) == 1
        and pull2["changes"][0]["version"] == 2,
        "pull did not return only the new version after cursor",
    )
    cursor2 = pull2.get("cursor")
    check(
        isinstance(cursor2, int) and cursor2 > state.first_cursor,
        "cursor did not advance",
    )
    log("stale writes return a conflict without overwriting the server copy")

    # Explicit null deletes and is delivered as a deletion marker.
    delete_op = {
        "opId": "smoke-op-3",
        "id": "smoke-workout-1",
        "baseVersion": 2,
        "workout": None,
    }
    status, deleted = client.request(
        "POST",
        "/v1/sync/push",
        {"generation": generation, "operations": [delete_op]},
        token=state.alice_token,
    )
    check(
        status == 200
        and deleted.get("results", [{}])[0].get("status") == "ok"
        and deleted.get("results", [{}])[0].get("version") == 3,
        "deletion push failed",
    )
    status, pull3 = client.request(
        "GET",
        f"/v1/sync/pull?generation={generation}&after={cursor2}&limit=16",
        token=state.alice_token,
    )
    deletion = pull3.get("changes", [{}])[0]
    check(
        status == 200
        and len(pull3.get("changes", [])) == 1
        and deletion.get("id") == "smoke-workout-1"
        and deletion.get("version") == 3
        and deletion.get("workout") is None,
        "pull did not return the deletion marker",
    )
    log("explicit workout null deletes and pulls as a deletion marker")

    # Invalid generation and revocation behave as documented.
    status, bad_gen = client.request(
        "GET",
        "/v1/sync/pull?generation=not-the-generation&after=0&limit=16",
        token=state.alice_token,
    )
    check(status == 409, f"invalid pull generation returned {status}, expected 409")
    assert_error_body(status, bad_gen, "invalid pull generation")
    status, bad_cursor = client.request(
        "GET",
        f"/v1/sync/pull?generation={generation}&after=not-a-cursor&limit=16",
        token=state.alice_token,
    )
    check(status == 409, f"invalid pull cursor returned {status}, expected 409")
    assert_error_body(status, bad_cursor, "invalid pull cursor")
    status, bad_push = client.request(
        "POST",
        "/v1/sync/push",
        {"generation": "not-the-generation", "operations": [update_op]},
        token=state.alice_token,
    )
    check(status == 409, f"invalid push generation returned {status}, expected 409")
    assert_error_body(status, bad_push, "invalid push generation")

    second_login = login(client, "alice", ALICE_NEW_PASSWORD, "Smoke Phone 2")
    second_session = second_login["sessionId"]
    state.second_token = second_login["token"]
    status, _ = client.request(
        "DELETE", f"/v1/sessions/{second_session}", token=state.alice_token
    )
    check(status == 204, f"revoking device session returned {status}, expected 204")
    status, revoked = client.request(
        "GET", "/v1/sessions", token=state.second_token
    )
    assert_error_body(status, revoked, "revoked session token")
    log("device revocation invalidates only that session")
