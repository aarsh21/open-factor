"""Shared protocol helpers and assertions for the Open Factor smoke test."""

from __future__ import annotations

import json
import urllib.error
import urllib.request
from typing import Any

ALICE_PASSWORD = "smoke-passphrase-1234"
ALICE_NEW_PASSWORD = "smoke-passphrase-5678"
BOB_PASSWORD = "smoke-bob-passphrase-1234"
WORKOUT_NOTE = "Synthetic private note never logged"
WORKOUT_NAME = "Synthetic smoke workout"


class SmokeFailure(Exception):
    pass


def check(condition: bool, message: str) -> None:
    if not condition:
        raise SmokeFailure(message)


def log(message: str) -> None:
    print(f"ok - {message}", flush=True)


class Client:
    def __init__(self, base_url: str) -> None:
        self.base_url = base_url

    def request(
        self,
        method: str,
        path: str,
        body: Any = None,
        token: str | None = None,
    ) -> tuple[int, Any]:
        data = None
        headers = {"Accept": "application/json"}
        if body is not None:
            data = json.dumps(body, separators=(",", ":")).encode("utf-8")
            headers["Content-Type"] = "application/json"
        if token:
            headers["Authorization"] = f"Bearer {token}"
        req = urllib.request.Request(
            self.base_url + path, data=data, headers=headers, method=method
        )
        try:
            with urllib.request.urlopen(req, timeout=10) as response:
                status = response.status
                raw = response.read()
        except urllib.error.HTTPError as error:
            status = error.code
            raw = error.read()
        parsed: Any = None
        if raw:
            try:
                parsed = json.loads(raw.decode("utf-8"))
            except (UnicodeDecodeError, json.JSONDecodeError):
                parsed = raw.decode("utf-8", "replace")
        return status, parsed


def workout(weight_kg: float, note: str) -> dict[str, Any]:
    """A finished workout document matching Kotlin DataCodec.workoutDocument."""
    return {
        "id": "smoke-workout-1",
        "name": WORKOUT_NAME,
        "startedAt": 1_700_000_000_000,
        "finishedAt": 1_700_000_600_000,
        "restUntil": 0,
        "programId": None,
        "selectedExerciseId": None,
        "pausedAt": None,
        "pausedDurationMs": 0,
        "programDayId": None,
        "programCycle": None,
        "gymId": None,
        "routineId": None,
        "effortPrompts": [],
        "exercises": [
            {
                "id": "smoke-exercise-1",
                "exerciseId": "barbell-bench-press",
                "exerciseName": "Barbell Bench Press",
                "sets": [
                    {
                        "id": "smoke-set-1",
                        "weightKg": weight_kg,
                        "reps": 5,
                        "rir": 2,
                        "completed": True,
                        "warmup": False,
                        "targetRepsMin": 5,
                        "targetRepsMax": 5,
                        "targetRir": 2,
                        "assistanceKg": None,
                        "durationSeconds": None,
                        "distanceMeters": None,
                        "kind": "STANDARD",
                        "side": None,
                        "pairId": None,
                        "segmentOf": None,
                    }
                ],
                "notes": note,
                "restSeconds": 120,
                "supersetId": None,
                "reviewedEffortSetIds": [],
                "lastNoteDismissed": False,
            }
        ],
        "notes": note,
    }


def assert_error_body(status: int, payload: Any, context: str) -> None:
    check(400 <= status < 600, f"{context}: expected error status, got {status}")
    check(
        isinstance(payload, dict) and isinstance(payload.get("error"), str),
        f"{context}: expected JSON error object, got {payload!r}",
    )


def login(client: Client, username: str, password: str, device: str) -> dict[str, Any]:
    status_code, body = client.request(
        "POST",
        "/v1/sessions",
        {"username": username, "password": password, "device": device},
    )
    check(
        status_code in (200, 201),
        f"login for {username} returned {status_code}",
    )
    check(isinstance(body, dict), "login response is not an object")
    for field in ("token", "sessionId", "accountId"):
        check(
            isinstance(body.get(field), str) and bool(body.get(field)),
            f"login response missing {field}",
        )
    return body
