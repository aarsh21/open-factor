# Open Factor sync v1

All API traffic uses HTTPS and JSON. Use Authorization: Bearer <token> except for login, info and health. Failures are non-2xx {"error":"machine_code"}. Never log bodies, Authorization, query strings, names or exercise details. IDs are strings (not necessarily UUIDs), timestamps epoch ms. Maximum HTTP request 1 MiB, one workout JSON object up to 256 KiB; maximum batch of 32 operations. Supported API version is 1.

- GET /healthz and /readyz: 200 when alive and ready respectively.
- GET /v1/info -> {"serverId":"string","version":1}. Stable random persistent serverId.
- POST /v1/sessions {"username":"...","password":"...","device":"Pixel"} -> {"token":"...","sessionId":"...","accountId":"..."}.
- GET /v1/sessions -> {"sessions":[{"id":"...","device":"Pixel","createdAt":123}]}. DELETE /v1/sessions/{id} -> 204, account-scoped.
- GET /v1/sync/summary -> {"count":42,"generation":"..."}. Generation is stable until a restore/reset. Check before initial merge and require re-consent on mismatch.
- POST /v1/sync/push {"generation":"...","operations":[{"opId":"...","id":"workout-id","baseVersion":0,"workout":{...}}]} -> {"results":[{"opId":"...","status":"ok","version":1}]}. Explicit workout:null deletes. 0 means never synced. Reject reuse of operation ID with different content. On stale base report {"opId":"...","status":"conflict","version":2,"workout":{...}} (null when deleted). Preserve both copies until explicit resolution unless identical. Push never advances pull cursor.
- GET /v1/sync/pull?generation=...&after=0&limit=16 -> {"changes":[{"id":"...","version":1,"workout":{...}}],"cursor":123,"more":false}. Return latest record per workout (including null deletion markers), ordered by strictly increasing account change position after given cursor, paginate and bound memory. Invalid generation/cursor HTTP 409. First pull from 0, no missing item implies a deletion.

Workout v1 = existing Kotlin DataCodec.workoutDocument of FINISHED workout (finishedAt required, non-null) with optional string `exerciseName` in each session exercise as a display fallback. Fields from DataCodec only, never full AppData. Entries, sets, workout IDs nonempty and unique within their respective collections. Use kg, meters, seconds for measured values. Preserve arrays in order, optional nulls and numbers without rounding. Never upload pending drafts, photos, Health Connect, or preferences. First sync opt-in includes existing and future history.
