package syncapi_test

import (
	"encoding/json"
	"fmt"
	"net/http"
	"reflect"
	"strings"
	"testing"
)

func TestTwoClientsRoundTripReceiptsConflictsAndDeletes(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	rich := makeRichWorkout("w-rich")

	code, resp, raw := h.push("alice", gen, testPushOperation{
		OpID: "op-1", ID: "w-rich", BaseVersion: 0, Workout: rich,
	})
	if code != http.StatusOK || len(resp.Results) != 1 ||
		resp.Results[0].Status != "ok" || resp.Results[0].Version != 1 ||
		len(resp.Results[0].Workout) != 0 {
		t.Fatalf("first push = %d %s", code, raw)
	}

	// Retrying the same operation is idempotent and preserves the original receipt.
	code, retryResp, raw := h.push("alice", gen, testPushOperation{
		OpID: "op-1", ID: "w-rich", BaseVersion: 0, Workout: rich,
	})
	if code != http.StatusOK || !reflect.DeepEqual(retryResp, resp) {
		t.Fatalf("retry changed result: %d %s vs %s", code, raw, mustJSON(t, resp))
	}
	pull1 := h.pull("alice", gen, 0, 16)
	if len(pull1.Changes) != 1 || pull1.Changes[0].ID != "w-rich" ||
		pull1.Changes[0].Version != 1 || pull1.More {
		t.Fatalf("pull after push = %+v", pull1)
	}
	if got := apiDecodeJSON(t, pull1.Changes[0].Workout); !reflect.DeepEqual(got, apiNormalizeValue(t, rich)) {
		t.Fatalf("roundtrip workout diverged:\n got=%#v\nwant=%#v", got, apiNormalizeValue(t, rich))
	}
	cursor1 := pull1.Cursor
	if cursor1 <= 0 {
		t.Fatalf("cursor did not advance: %d", cursor1)
	}

	// Reuse with different content is rejected and changes nothing.
	code, _, _ = h.push("alice", gen, testPushOperation{
		OpID: "op-1", ID: "w-rich", BaseVersion: 0, Workout: makeWorkout("w-rich", 99, "different"),
	})
	if code != http.StatusConflict {
		t.Fatalf("op reuse status = %d, want 409", code)
	}
	if after := h.pull("alice", gen, cursor1, 16); len(after.Changes) != 0 || after.More || after.Cursor != cursor1 {
		t.Fatalf("rejected reuse changed pull state: %+v", after)
	}

	// A second client editing the same base gets a conflict with the server copy.
	clientBWorkout := apiCloneJSONMap(t, rich)
	clientBWorkout["name"] = "Client B edit"
	code, conflictResp, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-b-conflict", ID: "w-rich", BaseVersion: 0, Workout: clientBWorkout,
	})
	if code != http.StatusOK || len(conflictResp.Results) != 1 {
		t.Fatalf("stale push failed: %d %+v", code, conflictResp)
	}
	conflict := conflictResp.Results[0]
	if conflict.Status != "conflict" || conflict.Version != 1 ||
		!reflect.DeepEqual(apiDecodeJSON(t, conflict.Workout), apiNormalizeValue(t, rich)) {
		t.Fatalf("unexpected conflict result: %+v workout=%s", conflict, conflict.Workout)
	}
	if noChange := h.pull("alice", gen, cursor1, 16); len(noChange.Changes) != 0 {
		t.Fatalf("conflict must not append a change: %+v", noChange)
	}

	// The first client updates to version 2; CursorB's conflict receipt stays stable on retry.
	clientAUpdate := apiCloneJSONMap(t, rich)
	clientAUpdate["name"] = "Client A update"
	code, updateResp, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-a-update", ID: "w-rich", BaseVersion: 1, Workout: clientAUpdate,
	})
	if code != http.StatusOK || updateResp.Results[0].Status != "ok" || updateResp.Results[0].Version != 2 {
		t.Fatalf("update failed: %d %+v", code, updateResp)
	}
	code, conflictRetry, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-b-conflict", ID: "w-rich", BaseVersion: 0, Workout: clientBWorkout,
	})
	if code != http.StatusOK || !reflect.DeepEqual(conflictRetry, conflictResp) {
		t.Fatalf("conflict retry did not return original receipt: %d %+v", code, conflictRetry)
	}
	updatePull := h.pull("alice", gen, cursor1, 16)
	if len(updatePull.Changes) != 1 || updatePull.Changes[0].Version != 2 ||
		!reflect.DeepEqual(apiDecodeJSON(t, updatePull.Changes[0].Workout), apiNormalizeValue(t, clientAUpdate)) {
		t.Fatalf("pull after update = %+v", updatePull)
	}
	cursor2 := updatePull.Cursor
	if cursor2 <= cursor1 {
		t.Fatalf("cursor did not increase: %d -> %d", cursor1, cursor2)
	}

	// B resolves explicitly against the observed version.
	clientBMerged := apiCloneJSONMap(t, rich)
	clientBMerged["name"] = "Resolved"
	code, mergedResp, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-b-resolve", ID: "w-rich", BaseVersion: 2, Workout: clientBMerged,
	})
	if code != http.StatusOK || mergedResp.Results[0].Version != 3 {
		t.Fatalf("resolution failed: %d %+v", code, mergedResp)
	}
	cursor3 := h.pull("alice", gen, cursor2, 16).Cursor

	// Explicit null deletes and appears as a versioned deletion marker.
	code, deleteResp, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-delete", ID: "w-rich", BaseVersion: 3, Workout: nil,
	})
	if code != http.StatusOK || deleteResp.Results[0].Status != "ok" || deleteResp.Results[0].Version != 4 {
		t.Fatalf("delete failed: %d %+v", code, deleteResp)
	}
	deletePull := h.pull("alice", gen, cursor3, 16)
	if len(deletePull.Changes) != 1 || deletePull.Changes[0].Version != 4 ||
		strings.TrimSpace(string(deletePull.Changes[0].Workout)) != "null" {
		t.Fatalf("delete marker = %+v body=%s", deletePull, deletePull.Changes[0].Workout)
	}
	if deletePull.Cursor <= cursor3 {
		t.Fatalf("delete cursor not monotonic: %d -> %d", cursor3, deletePull.Cursor)
	}
	cursor4 := deletePull.Cursor

	// Stale edit after delete conflicts with a null workout.
	code, conflictDeleted, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-edit-deleted", ID: "w-rich", BaseVersion: 3, Workout: clientBMerged,
	})
	if code != http.StatusOK || conflictDeleted.Results[0].Status != "conflict" ||
		conflictDeleted.Results[0].Version != 4 ||
		strings.TrimSpace(string(conflictDeleted.Results[0].Workout)) != "null" {
		t.Fatalf("edit after delete = %d %+v", code, conflictDeleted)
	}

	// Compacted latest pull from zero has one deletion marker, not old versions.
	all := h.pull("alice", gen, 0, 100)
	if len(all.Changes) != 1 || all.Changes[0].Version != 4 ||
		strings.TrimSpace(string(all.Changes[0].Workout)) != "null" {
		t.Fatalf("compacted latest = %+v", all)
	}
	rec := h.request("alice", http.MethodGet, "/v1/sync/summary", nil)
	var summary struct {
		Count int64 `json:"count"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &summary); err != nil {
		t.Fatal(err)
	}
	if summary.Count != 0 {
		t.Fatalf("summary count after delete = %d, want 0", summary.Count)
	}

	// Deleting an already-deleted record advances the version and marker.
	code, deleteAgain, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-delete-again", ID: "w-rich", BaseVersion: 4, Workout: nil,
	})
	if code != http.StatusOK || deleteAgain.Results[0].Version != 5 {
		t.Fatalf("delete again = %d %+v", code, deleteAgain)
	}
	// Recreate after deletion using the deletion marker version.
	recreated := makeWorkout("w-rich", 40, "back")
	code, recreateResp, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-recreate", ID: "w-rich", BaseVersion: 5, Workout: recreated,
	})
	if code != http.StatusOK || recreateResp.Results[0].Version != 6 {
		t.Fatalf("recreate = %d %+v", code, recreateResp)
	}
	recreatedPull := h.pull("alice", gen, cursor4, 16)
	if len(recreatedPull.Changes) != 1 || recreatedPull.Changes[0].Version != 6 ||
		strings.TrimSpace(string(recreatedPull.Changes[0].Workout)) == "null" {
		t.Fatalf("pull after recreate = %+v", recreatedPull)
	}

	// Deleting a never-synced workout creates a tombstone so stale uploads cannot resurrect it.
	code, tombstone, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-tombstone", ID: "w-never", BaseVersion: 0, Workout: nil,
	})
	if code != http.StatusOK || tombstone.Results[0].Version != 1 {
		t.Fatalf("tombstone = %d %+v", code, tombstone)
	}
	code, staleCreate, _ := h.push("alice", gen, testPushOperation{
		OpID: "op-stale-create", ID: "w-never", BaseVersion: 0, Workout: makeWorkout("w-never", 10, ""),
	})
	if code != http.StatusOK || staleCreate.Results[0].Status != "conflict" ||
		staleCreate.Results[0].Version != 1 ||
		strings.TrimSpace(string(staleCreate.Results[0].Workout)) != "null" {
		t.Fatalf("stale create after tombstone = %d %+v", code, staleCreate)
	}

	// Decimal literals survive storage without rounding.
	rawWorkout := strings.Replace(
		string(mustJSON(t, makeWorkout("w-number", json.Number("52.50"), ""))),
		`"reps":8`,
		`"reps":8`,
		1,
	)
	pushBody := fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"op-number","id":"w-number","baseVersion":0,"workout":%s}]}`,
		gen, rawWorkout)
	rec = h.requestRaw("alice", http.MethodPost, "/v1/sync/push", []byte(pushBody))
	if rec.Code != http.StatusOK {
		t.Fatalf("number push status %d: %s", rec.Code, rec.Body.String())
	}
	numberPull := h.pull("alice", gen, 0, 100)
	foundNumber := false
	for _, change := range numberPull.Changes {
		if change.ID == "w-number" {
			foundNumber = true
			if !strings.Contains(string(change.Workout), `"weightKg":52.50`) {
				t.Fatalf("decimal literal was rounded or reformatted: %s", change.Workout)
			}
		}
	}
	if !foundNumber {
		t.Fatal("number workout not found in pull")
	}
}
