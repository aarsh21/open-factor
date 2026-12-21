package syncapi_test

import (
	"bytes"
	"fmt"
	"net/http"
	"strings"
	"testing"
)

func TestRequestAndWorkoutSizeLimits(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")

	largeWorkout := makeWorkout("w-big", 10, strings.Repeat("x", 300*1024))
	rec := h.request("alice", http.MethodPost, "/v1/sync/push", testPushRequest{
		Generation: gen,
		Operations: []testPushOperation{{
			OpID: "op-big-workout", ID: "w-big", BaseVersion: 0, Workout: largeWorkout,
		}},
	})
	requireAPIError(t, rec, http.StatusRequestEntityTooLarge)

	hugeBody := bytes.Repeat([]byte(" "), 1<<20) // > 1 MiB with JSON around it
	rec = h.requestRaw("alice", http.MethodPost, "/v1/sync/push", append([]byte(`{"x":"`), append(hugeBody, []byte(`"}`)...)...))
	requireAPIError(t, rec, http.StatusRequestEntityTooLarge)

	// Exactly one batch of 32 is accepted.
	ops := make([]testPushOperation, 0, 32)
	for i := 0; i < 32; i++ {
		id := fmt.Sprintf("batch-%02d", i)
		ops = append(ops, testPushOperation{
			OpID: "op-" + id, ID: id, BaseVersion: 0, Workout: makeWorkout(id, 10, ""),
		})
	}
	code, resp, raw := h.push("alice", gen, ops...)
	if code != http.StatusOK || len(resp.Results) != 32 {
		t.Fatalf("batch 32 push = %d %s", code, raw)
	}
}
