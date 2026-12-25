package syncapi_test

import (
	"encoding/json"
	"net/http"
	"testing"
)

func TestValidationRejectsInvalidWorkoutFields(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	valid := makeRichWorkout("w-validate")

	workoutCases := []struct {
		name   string
		mutate func(map[string]any)
	}{
		{"unknown workout private field", func(w map[string]any) { w["preferences"] = map[string]any{} }},
		{"unknown nested exercise field", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["custom"] = true
		}},
		{"unknown nested set field", func(w map[string]any) {
			set := w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)
			set["photo"] = "x"
		}},
		{"missing workout ID", func(w map[string]any) { delete(w, "id") }},
		{"blank workout ID", func(w map[string]any) { w["id"] = "   " }},
		{"missing name", func(w map[string]any) { delete(w, "name") }},
		{"bad name type", func(w map[string]any) { w["name"] = 7 }},
		{"missing startedAt", func(w map[string]any) { delete(w, "startedAt") }},
		{"fractional startedAt", func(w map[string]any) { w["startedAt"] = json.Number("1767225600000.5") }},
		{"negative startedAt", func(w map[string]any) { w["startedAt"] = int64(-1) }},
		{"missing finishedAt", func(w map[string]any) { delete(w, "finishedAt") }},
		{"null finishedAt", func(w map[string]any) { w["finishedAt"] = nil }},
		{"string finishedAt", func(w map[string]any) { w["finishedAt"] = "1767229200000" }},
		{"finished before start", func(w map[string]any) { w["finishedAt"] = int64(1) }},
		{"missing restUntil", func(w map[string]any) { delete(w, "restUntil") }},
		{"null restUntil", func(w map[string]any) { w["restUntil"] = nil }},
		{"negative pausedDurationMs", func(w map[string]any) { w["pausedDurationMs"] = int64(-1) }},
		{"missing exercises", func(w map[string]any) { delete(w, "exercises") }},
		{"null exercises", func(w map[string]any) { w["exercises"] = nil }},
		{"missing notes", func(w map[string]any) { delete(w, "notes") }},
		{"null notes", func(w map[string]any) { w["notes"] = nil }},
		{"null effortPrompts", func(w map[string]any) { w["effortPrompts"] = nil }},
		{"effort prompt missing afterRest", func(w map[string]any) {
			w["effortPrompts"] = []any{map[string]any{"exerciseId": "entry-bench"}}
		}},
		{"effort prompt blank exerciseId", func(w map[string]any) {
			w["effortPrompts"] = []any{map[string]any{"exerciseId": "", "afterRest": false}}
		}},
		{"duplicate exercise ID", func(w map[string]any) {
			ex := w["exercises"].([]any)
			ex[1].(map[string]any)["id"] = ex[0].(map[string]any)["id"]
		}},
		{"exercise missing sets", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any), "sets")
		}},
		{"exercise missing notes", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any), "notes")
		}},
		{"exercise missing reviewed IDs", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any), "reviewedEffortSetIds")
		}},
		{"duplicate reviewed effort ID", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["reviewedEffortSetIds"] = []any{"a", "a"}
		}},
		{"blank reviewed effort ID", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["reviewedEffortSetIds"] = []any{""}
		}},
		{"null lastNoteDismissed", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["lastNoteDismissed"] = nil
		}},
		{"bad exerciseName type", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["exerciseName"] = 5
		}},
		{"bad restSeconds", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["restSeconds"] = -1
		}},
		{"blank supersetId", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["supersetId"] = " "
		}},
		{"duplicate set ID", func(w map[string]any) {
			sets := w["exercises"].([]any)[1].(map[string]any)["sets"].([]any)
			sets[1].(map[string]any)["id"] = sets[0].(map[string]any)["id"]
		}},
		{"missing weightKg", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any), "weightKg")
		}},
		{"missing reps", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any), "reps")
		}},
		{"string weightKg", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["weightKg"] = "20"
		}},
		{"negative weightKg", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["weightKg"] = -1
		}},
		{"weightKg beyond limit", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["weightKg"] = 5000.1
		}},
		{"fractional reps", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["reps"] = 8.5
		}},
		{"reps out of range", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["reps"] = 10000
		}},
		{"rir out of range", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["rir"] = 11
		}},
		{"partialReps out of range", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["partialReps"] = 0
		}},
		{"targetRir out of range", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["targetRir"] = 11
		}},
		{"negative duration", func(w map[string]any) {
			w["exercises"].([]any)[2].(map[string]any)["sets"].([]any)[0].(map[string]any)["durationSeconds"] = -0.1
		}},
		{"negative distance", func(w map[string]any) {
			w["exercises"].([]any)[2].(map[string]any)["sets"].([]any)[0].(map[string]any)["distanceMeters"] = -0.1
		}},
		{"missing completed", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any), "completed")
		}},
		{"null warmup", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["warmup"] = nil
		}},
		{"missing kind", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any), "kind")
		}},
		{"unknown kind", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["kind"] = "DROP"
		}},
		{"unknown side", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[1].(map[string]any)["side"] = "MIDDLE"
		}},
		{"right set missing pairId", func(w map[string]any) {
			delete(w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[2].(map[string]any), "pairId")
		}},
		{"left set without right", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"] = []any{
				map[string]any{"id": "lonely", "weightKg": 1, "reps": 1, "completed": true, "warmup": false, "kind": "STANDARD", "side": "LEFT"},
			}
		}},
		{"mismatched pair kind", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[2].(map[string]any)["kind"] = "MYO"
		}},
		{"missing Myo root", func(w map[string]any) {
			w["exercises"].([]any)[1].(map[string]any)["sets"].([]any)[1].(map[string]any)["segmentOf"] = "missing"
		}},
		{"bad Myo root kind", func(w map[string]any) {
			w["exercises"].([]any)[1].(map[string]any)["sets"].([]any)[0].(map[string]any)["kind"] = "STANDARD"
		}},
		{"null pairId", func(w map[string]any) {
			w["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[2].(map[string]any)["pairId"] = nil
		}},
	}
	for _, tc := range workoutCases {
		t.Run(tc.name, func(t *testing.T) {
			candidate := apiCloneJSONMap(t, valid)
			tc.mutate(candidate)
			rec := h.request("alice", http.MethodPost, "/v1/sync/push", testPushRequest{
				Generation: gen,
				Operations: []testPushOperation{{
					OpID: "op-" + tc.name, ID: "w-validate", BaseVersion: 0, Workout: candidate,
				}},
			})
			requireAPIError(t, rec, http.StatusUnprocessableEntity)
		})
	}

	rec := h.request("alice", http.MethodGet, "/v1/sync/summary", nil)
	var summary struct {
		Count int64 `json:"count"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &summary); err != nil {
		t.Fatal(err)
	}
	if summary.Count != 0 {
		t.Fatalf("rejected inputs mutated summary count: %d", summary.Count)
	}
}
