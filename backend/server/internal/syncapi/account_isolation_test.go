package syncapi_test

import (
	"encoding/json"
	"net/http"
	"strings"
	"testing"
)

func TestAccountIsolation(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	code, resp, raw := h.push("alice", gen, testPushOperation{
		OpID: "shared-op", ID: "shared-workout", BaseVersion: 0,
		Workout: makeWorkout("shared-workout", 50, "alice"),
	})
	if code != http.StatusOK || resp.Results[0].Version != 1 {
		t.Fatalf("alice push = %d %s", code, raw)
	}
	code, bobResp, raw := h.push("bob", gen, testPushOperation{
		OpID: "shared-op", ID: "shared-workout", BaseVersion: 0,
		Workout: makeWorkout("shared-workout", 90, "bob"),
	})
	if code != http.StatusOK || bobResp.Results[0].Version != 1 {
		t.Fatalf("bob push with same op/workout IDs = %d %s", code, raw)
	}
	if len(h.pull("alice", gen, 0, 16).Changes) != 1 || len(h.pull("bob", gen, 0, 16).Changes) != 1 {
		t.Fatal("each account must see its own record")
	}
	alicePull := h.pull("alice", gen, 0, 16)
	bobPull := h.pull("bob", gen, 0, 16)
	if !strings.Contains(string(alicePull.Changes[0].Workout), `"weightKg":50`) ||
		!strings.Contains(string(bobPull.Changes[0].Workout), `"weightKg":90`) {
		t.Fatalf("account records crossed: alice=%s bob=%s", alicePull.Changes[0].Workout, bobPull.Changes[0].Workout)
	}
	code, _, raw = h.push("bob", gen, testPushOperation{
		OpID: "bob-delete", ID: "shared-workout", BaseVersion: 1, Workout: nil,
	})
	if code != http.StatusOK || !strings.Contains(string(raw), `"version":2`) {
		t.Fatalf("bob delete failed: %d %s", code, raw)
	}
	alicePull = h.pull("alice", gen, 0, 16)
	if len(alicePull.Changes) != 1 || alicePull.Changes[0].Version != 1 ||
		strings.TrimSpace(string(alicePull.Changes[0].Workout)) == "null" {
		t.Fatalf("bob delete affected alice: %+v", alicePull)
	}
	rec := h.request("alice", http.MethodGet, "/v1/sync/summary", nil)
	var summary struct {
		Count int64 `json:"count"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &summary); err != nil {
		t.Fatal(err)
	}
	if summary.Count != 1 {
		t.Fatalf("alice summary count = %d, want 1", summary.Count)
	}
	rec = h.request("bob", http.MethodGet, "/v1/sync/summary", nil)
	if err := json.Unmarshal(rec.Body.Bytes(), &summary); err != nil {
		t.Fatal(err)
	}
	if summary.Count != 0 {
		t.Fatalf("bob summary count = %d, want 0", summary.Count)
	}
}
