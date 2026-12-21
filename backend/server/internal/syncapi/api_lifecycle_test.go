package syncapi_test

import (
	"net/http"
	"testing"

	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
)

func TestGenerationPersistsAndResetRotates(t *testing.T) {
	h := newAPIHarness(t)
	if got := h.db.Stats().MaxOpenConnections; got != 1 {
		t.Fatalf("MaxOpenConnections = %d, want 1", got)
	}
	var journal string
	if err := h.db.QueryRow(`PRAGMA journal_mode`).Scan(&journal); err != nil {
		t.Fatalf("journal_mode query: %v", err)
	}
	if journal != "wal" {
		t.Fatalf("journal_mode = %q, want wal", journal)
	}

	gen1 := h.generation("alice")
	if gen1 == "" {
		t.Fatal("initial generation is empty")
	}
	if err := syncapi.Migrate(h.db); err != nil {
		t.Fatalf("second migrate: %v", err)
	}
	if genAgain := h.generation("alice"); genAgain != gen1 {
		t.Fatalf("generation changed after idempotent migrate: %q != %q", genAgain, gen1)
	}

	h.reopen()
	if genAfterRestart := h.generation("alice"); genAfterRestart != gen1 {
		t.Fatalf("generation changed after restart: %q != %q", genAfterRestart, gen1)
	}
	h.tb = t
	if err := syncapi.ResetGeneration(h.db); err != nil {
		t.Fatalf("reset generation: %v", err)
	}
	gen2 := h.generation("alice")
	if gen2 == "" || gen2 == gen1 {
		t.Fatalf("reset generation did not rotate: %q -> %q", gen1, gen2)
	}
	rec := h.request("alice", http.MethodGet, h.pullPath(gen1, 0, 16), nil)
	requireAPIError(t, rec, http.StatusConflict)
	rec = h.request("alice", http.MethodGet, h.pullPath(gen2, 0, 16), nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("pull with new generation = %d: %s", rec.Code, rec.Body.String())
	}
	code, _, _ := h.push("alice", gen1, testPushOperation{
		OpID: "op-old-gen", ID: "w-old-gen", BaseVersion: 0, Workout: makeWorkout("w-old-gen", 10, ""),
	})
	if code != http.StatusConflict {
		t.Fatalf("push with old generation = %d, want 409", code)
	}
	code, _, body := h.push("alice", gen2, testPushOperation{
		OpID: "op-new-gen", ID: "w-new-gen", BaseVersion: 0, Workout: makeWorkout("w-new-gen", 10, ""),
	})
	if code != http.StatusOK {
		t.Fatalf("push with new generation = %d: %s", code, body)
	}
}

func TestAuthAndMethodErrors(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	for _, tc := range []struct {
		method string
		path   string
	}{
		{http.MethodGet, "/v1/sync/summary"},
		{http.MethodPost, "/v1/sync/push"},
		{http.MethodGet, h.pullPath(gen, 0, 16)},
	} {
		rec := h.request("", tc.method, tc.path, nil)
		requireAPIError(t, rec, http.StatusUnauthorized)
	}
	rec := h.request("alice", http.MethodPost, "/v1/sync/summary", nil)
	requireAPIError(t, rec, http.StatusMethodNotAllowed)
	rec = h.request("alice", http.MethodGet, "/v1/sync/push", nil)
	requireAPIError(t, rec, http.StatusMethodNotAllowed)
	rec = h.request("alice", http.MethodPost, "/v1/sync/pull", nil)
	requireAPIError(t, rec, http.StatusMethodNotAllowed)
}
func TestReceiptsSurviveRestart(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	workout := makeWorkout("w-restart", 70, "before restart")
	code, resp, raw := h.push("alice", gen, testPushOperation{
		OpID: "persist-op", ID: "w-restart", BaseVersion: 0, Workout: workout,
	})
	if code != http.StatusOK || resp.Results[0].Version != 1 {
		t.Fatalf("initial push = %d %s", code, raw)
	}
	h.reopen()
	if got := h.generation("alice"); got != gen {
		t.Fatalf("generation changed across restart: %q != %q", got, gen)
	}
	code, retry, raw := h.push("alice", gen, testPushOperation{
		OpID: "persist-op", ID: "w-restart", BaseVersion: 0, Workout: workout,
	})
	if code != http.StatusOK || retry.Results[0].Version != 1 {
		t.Fatalf("retry after restart = %d %s", code, raw)
	}
	code, _, _ = h.push("alice", gen, testPushOperation{
		OpID: "persist-op", ID: "w-restart", BaseVersion: 0, Workout: makeWorkout("w-restart", 71, "changed"),
	})
	if code != http.StatusConflict {
		t.Fatalf("reuse after restart = %d, want 409", code)
	}
	all := h.pull("alice", gen, 0, 16)
	if len(all.Changes) != 1 || all.Changes[0].Version != 1 {
		t.Fatalf("restart duplicated change: %+v", all)
	}
}
