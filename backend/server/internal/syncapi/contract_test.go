package syncapi_test

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/url"
	"os"
	"reflect"
	"strings"
	"testing"
)

func TestSyncAPIContractWithFinishedWorkoutFixture(t *testing.T) {
	fixtureRaw, err := os.ReadFile(fixtureContentPath(t))
	if err != nil {
		t.Fatal(err)
	}
	fixture := decodeJSON(t, fixtureRaw)
	fixtureMap, ok := fixture.(map[string]any)
	if !ok {
		t.Fatal("workout fixture must be a JSON object")
	}
	fixtureID, _ := fixtureMap["id"].(string)
	if fixtureID == "" {
		t.Fatal("workout fixture must have a nonempty id")
	}
	exercises, _ := fixtureMap["exercises"].([]any)
	if len(exercises) == 0 {
		t.Fatal("workout fixture must contain session exercises")
	}
	for index, rawExercise := range exercises {
		exercise, ok := rawExercise.(map[string]any)
		if !ok {
			t.Fatalf("exercise %d is not an object", index)
		}
		name, _ := exercise["exerciseName"].(string)
		if name == "" {
			t.Fatalf("fixture exercise %d must include optional exerciseName", index)
		}
	}

	db, mux := newContractHarness(t)
	defer db.Close()

	// Summary is stable and starts empty on a fresh database.
	summaryRecorder := request(t, mux, http.MethodGet, "/v1/sync/summary", nil)
	var initialSummary summaryResponse
	if err := json.Unmarshal(requireStatus(t, summaryRecorder, http.StatusOK), &initialSummary); err != nil {
		t.Fatal(err)
	}
	if initialSummary.Count != 0 {
		t.Fatalf("initial summary count = %d, want 0", initialSummary.Count)
	}
	if strings.TrimSpace(initialSummary.Generation) == "" {
		t.Fatal("initial summary generation is empty")
	}
	summaryAgain := request(t, mux, http.MethodGet, "/v1/sync/summary", nil)
	var stableSummary summaryResponse
	if err := json.Unmarshal(requireStatus(t, summaryAgain, http.StatusOK), &stableSummary); err != nil {
		t.Fatal(err)
	}
	if stableSummary.Generation != initialSummary.Generation {
		t.Fatalf("generation changed without restore/reset: %q -> %q", initialSummary.Generation, stableSummary.Generation)
	}
	generation := initialSummary.Generation

	pullPath := func(after int64, limit int) string {
		query := url.Values{}
		query.Set("generation", generation)
		query.Set("after", fmt.Sprintf("%d", after))
		query.Set("limit", fmt.Sprintf("%d", limit))
		return "/v1/sync/pull?" + query.Encode()
	}

	// First pull from 0 has no changes.
	firstPullRecorder := request(t, mux, http.MethodGet, pullPath(0, 16), nil)
	var firstPull pullResponse
	if err := json.Unmarshal(requireStatus(t, firstPullRecorder, http.StatusOK), &firstPull); err != nil {
		t.Fatal(err)
	}
	if len(firstPull.Changes) != 0 || firstPull.More {
		t.Fatalf("fresh pull = %+v, want empty page", firstPull)
	}
	if firstPull.Cursor < 0 {
		t.Fatalf("fresh cursor = %d, want non-negative", firstPull.Cursor)
	}
	cursorBeforePush := firstPull.Cursor

	// Push the real fixture including optional exerciseName on every SessionExercise.
	pushFirst := request(t, mux, http.MethodPost, "/v1/sync/push", pushRequest{
		Generation: generation,
		Operations: []pushOperation{{
			OpID:        "op-contract-1",
			ID:          fixtureID,
			BaseVersion: 0,
			Workout:     fixture,
		}},
	})
	var firstPushResponse pushResponse
	if err := json.Unmarshal(requireStatus(t, pushFirst, http.StatusOK), &firstPushResponse); err != nil {
		t.Fatal(err)
	}
	if len(firstPushResponse.Results) != 1 {
		t.Fatalf("push results = %d, want 1", len(firstPushResponse.Results))
	}
	firstResult := firstPushResponse.Results[0]
	if firstResult.OpID != "op-contract-1" || firstResult.Status != "ok" || firstResult.Version != 1 {
		t.Fatalf("unexpected first push result: %+v", firstResult)
	}

	// Summary count reflects the stored workout and generation stays stable.
	afterPushSummaryRecorder := request(t, mux, http.MethodGet, "/v1/sync/summary", nil)
	var afterPushSummary summaryResponse
	if err := json.Unmarshal(requireStatus(t, afterPushSummaryRecorder, http.StatusOK), &afterPushSummary); err != nil {
		t.Fatal(err)
	}
	if afterPushSummary.Count != 1 || afterPushSummary.Generation != generation {
		t.Fatalf("summary after push = %+v, want count=1 generation=%q", afterPushSummary, generation)
	}

	// Expected one real change with the fixture preserved, including exerciseName.
	pullAfterPush := request(t, mux, http.MethodGet, pullPath(cursorBeforePush, 16), nil)
	var afterPushPull pullResponse
	if err := json.Unmarshal(requireStatus(t, pullAfterPush, http.StatusOK), &afterPushPull); err != nil {
		t.Fatal(err)
	}
	if len(afterPushPull.Changes) != 1 || afterPushPull.More {
		t.Fatalf("pull after push = %+v, want one change page", afterPushPull)
	}
	firstChange := afterPushPull.Changes[0]
	if firstChange.ID != fixtureID || firstChange.Version != 1 {
		t.Fatalf("unexpected change envelope: id=%q version=%d", firstChange.ID, firstChange.Version)
	}
	if got := decodeJSON(t, firstChange.Workout); !reflect.DeepEqual(got, fixture) {
		t.Fatalf("pulled workout diverged from fixture:\n got: %#v\nwant: %#v", got, fixture)
	}
	if afterPushPull.Cursor <= cursorBeforePush {
		t.Fatalf("cursor after push = %d, want > previous cursor %d", afterPushPull.Cursor, cursorBeforePush)
	}
	cursorAfterFirstChange := afterPushPull.Cursor

	// A stale base reports a conflict envelope carrying the current stored workout.
	conflictingWorkout := cloneJSONMap(t, fixtureMap)
	conflictingWorkout["name"] = "Conflicting local edit"
	conflictRecorder := request(t, mux, http.MethodPost, "/v1/sync/push", pushRequest{
		Generation: generation,
		Operations: []pushOperation{{
			OpID:        "op-contract-conflict",
			ID:          fixtureID,
			BaseVersion: 0,
			Workout:     conflictingWorkout,
		}},
	})
	var conflictPush pushResponse
	if err := json.Unmarshal(requireStatus(t, conflictRecorder, http.StatusOK), &conflictPush); err != nil {
		t.Fatal(err)
	}
	if len(conflictPush.Results) != 1 {
		t.Fatalf("conflict results = %d, want 1", len(conflictPush.Results))
	}
	conflictResult := conflictPush.Results[0]
	if conflictResult.OpID != "op-contract-conflict" || conflictResult.Status != "conflict" || conflictResult.Version != 1 {
		t.Fatalf("unexpected conflict result: %+v", conflictResult)
	}
	if got := decodeJSON(t, conflictResult.Workout); !reflect.DeepEqual(got, fixture) {
		t.Fatalf("conflict workout diverged from stored fixture:\n got: %#v\nwant: %#v", got, fixture)
	}

	// Reusing an operation ID with different content is rejected.
	reusedOpRecorder := request(t, mux, http.MethodPost, "/v1/sync/push", pushRequest{
		Generation: generation,
		Operations: []pushOperation{{
			OpID:        "op-contract-1",
			ID:          fixtureID,
			BaseVersion: 1,
			Workout:     conflictingWorkout,
		}},
	})
	requireErrorBody(t, reusedOpRecorder)

	// Push an update; an old pull cursor must still observe it (push never advances pull cursor).
	updatedWorkout := cloneJSONMap(t, fixtureMap)
	updatedWorkout["name"] = "Upper body strength (updated)"
	updatePush := request(t, mux, http.MethodPost, "/v1/sync/push", pushRequest{
		Generation: generation,
		Operations: []pushOperation{{
			OpID:        "op-contract-2",
			ID:          fixtureID,
			BaseVersion: 1,
			Workout:     updatedWorkout,
		}},
	})
	var updatePushResponse pushResponse
	if err := json.Unmarshal(requireStatus(t, updatePush, http.StatusOK), &updatePushResponse); err != nil {
		t.Fatal(err)
	}
	if len(updatePushResponse.Results) != 1 {
		t.Fatalf("update results = %d, want 1", len(updatePushResponse.Results))
	}
	updateResult := updatePushResponse.Results[0]
	if updateResult.Status != "ok" || updateResult.Version != 2 {
		t.Fatalf("unexpected update result: %+v", updateResult)
	}

	updatePull := request(t, mux, http.MethodGet, pullPath(cursorAfterFirstChange, 16), nil)
	var updatePullResponse pullResponse
	if err := json.Unmarshal(requireStatus(t, updatePull, http.StatusOK), &updatePullResponse); err != nil {
		t.Fatal(err)
	}
	if len(updatePullResponse.Changes) != 1 || updatePullResponse.More {
		t.Fatalf("pull after update = %+v, want one change", updatePullResponse)
	}
	updateChange := updatePullResponse.Changes[0]
	if updateChange.ID != fixtureID || updateChange.Version != 2 {
		t.Fatalf("unexpected update change envelope: %+v", updateChange)
	}
	if got := decodeJSON(t, updateChange.Workout); !reflect.DeepEqual(got, updatedWorkout) {
		t.Fatalf("pulled update diverged:\n got: %#v\nwant: %#v", got, updatedWorkout)
	}
	if updatePullResponse.Cursor <= cursorAfterFirstChange {
		t.Fatalf("cursor after update = %d, want > %d", updatePullResponse.Cursor, cursorAfterFirstChange)
	}
	cursorAfterUpdate := updatePullResponse.Cursor

	// Explicit workout:null deletes and yields a null deletion marker.
	deletePush := request(t, mux, http.MethodPost, "/v1/sync/push", pushRequest{
		Generation: generation,
		Operations: []pushOperation{{
			OpID:        "op-contract-3",
			ID:          fixtureID,
			BaseVersion: 2,
			Workout:     nil,
		}},
	})
	var deletePushResponse pushResponse
	if err := json.Unmarshal(requireStatus(t, deletePush, http.StatusOK), &deletePushResponse); err != nil {
		t.Fatal(err)
	}
	if len(deletePushResponse.Results) != 1 {
		t.Fatalf("delete results = %d, want 1", len(deletePushResponse.Results))
	}
	deleteResult := deletePushResponse.Results[0]
	if deleteResult.Status != "ok" || deleteResult.Version != 3 {
		t.Fatalf("unexpected delete result: %+v", deleteResult)
	}

	deletePull := request(t, mux, http.MethodGet, pullPath(cursorAfterUpdate, 16), nil)
	var deletePullResponse pullResponse
	if err := json.Unmarshal(requireStatus(t, deletePull, http.StatusOK), &deletePullResponse); err != nil {
		t.Fatal(err)
	}
	if len(deletePullResponse.Changes) != 1 || deletePullResponse.More {
		t.Fatalf("pull after delete = %+v, want one deletion marker", deletePullResponse)
	}
	deleteChange := deletePullResponse.Changes[0]
	if deleteChange.ID != fixtureID || deleteChange.Version != 3 {
		t.Fatalf("unexpected deletion change envelope: %+v", deleteChange)
	}
	if strings.TrimSpace(string(deleteChange.Workout)) != "null" {
		t.Fatalf("deletion marker workout = %s, want null", deleteChange.Workout)
	}

	// Invalid generation/cursor values are HTTP 409 failures with a machine code.
	badGenerationQuery := url.Values{}
	badGenerationQuery.Set("generation", generation+"-wrong")
	badGenerationQuery.Set("after", "0")
	badGenerationQuery.Set("limit", "16")
	badGenerationRecorder := request(t, mux, http.MethodGet, "/v1/sync/pull?"+badGenerationQuery.Encode(), nil)
	if badGenerationRecorder.Code != http.StatusConflict {
		t.Fatalf("invalid generation status = %d, want 409; body = %s", badGenerationRecorder.Code, badGenerationRecorder.Body.String())
	}
	requireErrorBody(t, badGenerationRecorder)

	badCursorQuery := url.Values{}
	badCursorQuery.Set("generation", generation)
	badCursorQuery.Set("after", "not-a-cursor")
	badCursorQuery.Set("limit", "16")
	badCursorRecorder := request(t, mux, http.MethodGet, "/v1/sync/pull?"+badCursorQuery.Encode(), nil)
	if badCursorRecorder.Code != http.StatusConflict {
		t.Fatalf("invalid cursor status = %d, want 409; body = %s", badCursorRecorder.Code, badCursorRecorder.Body.String())
	}
	requireErrorBody(t, badCursorRecorder)
}
