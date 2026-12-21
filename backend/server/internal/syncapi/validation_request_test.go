package syncapi_test

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"testing"
)

func TestValidationRejectsMalformedPushAndPullRequests(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")

	// Malformed and structurally invalid requests.
	for _, tc := range []struct {
		name string
		raw  string
		want int
	}{
		{"malformed JSON", `{"generation":`, http.StatusBadRequest},
		{"trailing JSON", `{"generation":"x","operations":[]} {}`, http.StatusBadRequest},
		{"top-level array", `[]`, http.StatusBadRequest},
		{"unknown top-level field", fmt.Sprintf(`{"generation":%q,"operations":[],"extra":1}`, gen), http.StatusBadRequest},
		{"operations not array", fmt.Sprintf(`{"generation":%q,"operations":{}}`, gen), http.StatusBadRequest},
		{"too many operations", fmt.Sprintf(`{"generation":%q,"operations":[%s]}`,
			gen, strings.TrimSuffix(strings.Repeat(fmt.Sprintf(`{"opId":"o","id":"i","baseVersion":0,"workout":null},`), 33), ",")), http.StatusBadRequest},
		{"operation unknown field", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"o","id":"i","baseVersion":0,"workout":null,"x":1}]}`, gen), http.StatusUnprocessableEntity},
		{"operation missing workout", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"o","id":"i","baseVersion":0}]}`, gen), http.StatusUnprocessableEntity},
		{"negative baseVersion", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"o","id":"i","baseVersion":-1,"workout":null}]}`, gen), http.StatusUnprocessableEntity},
		{"fractional baseVersion", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"o","id":"i","baseVersion":1.5,"workout":null}]}`, gen), http.StatusUnprocessableEntity},
		{"blank opId", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":" ","id":"i","baseVersion":0,"workout":null}]}`, gen), http.StatusUnprocessableEntity},
		{"blank workout id", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"o","id":" ","baseVersion":0,"workout":null}]}`, gen), http.StatusUnprocessableEntity},
		{"workout id mismatch", fmt.Sprintf(`{"generation":%q,"operations":[{"opId":"o","id":"other","baseVersion":0,"workout":%s}]}`,
			gen, mustJSON(t, makeWorkout("mismatch", 10, ""))), http.StatusUnprocessableEntity},
	} {
		t.Run(tc.name, func(t *testing.T) {
			rec := h.requestRaw("alice", http.MethodPost, "/v1/sync/push", []byte(tc.raw))
			requireAPIError(t, rec, tc.want)
		})
	}

	// Bad pull parameters.
	basePull := "/v1/sync/pull"
	for _, tc := range []struct {
		name string
		path string
		want int
	}{
		{"missing generation", basePull + "?after=0&limit=16", http.StatusConflict},
		{"empty generation", basePull + "?generation=&after=0&limit=16", http.StatusConflict},
		{"wrong generation", basePull + "?generation=wrong&after=0&limit=16", http.StatusConflict},
		{"missing after", basePull + "?generation=" + gen + "&limit=16", http.StatusConflict},
		{"negative after", basePull + "?generation=" + gen + "&after=-1&limit=16", http.StatusConflict},
		{"fractional after", basePull + "?generation=" + gen + "&after=1.5&limit=16", http.StatusConflict},
		{"non-numeric after", basePull + "?generation=" + gen + "&after=nope&limit=16", http.StatusConflict},
		{"zero limit", basePull + "?generation=" + gen + "&after=0&limit=0", http.StatusBadRequest},
		{"negative limit", basePull + "?generation=" + gen + "&after=0&limit=-1", http.StatusBadRequest},
		{"string limit", basePull + "?generation=" + gen + "&after=0&limit=ten", http.StatusBadRequest},
	} {
		t.Run(tc.name, func(t *testing.T) {
			rec := h.request("alice", http.MethodGet, tc.path, nil)
			requireAPIError(t, rec, tc.want)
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
