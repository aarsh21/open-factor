package syncapi_test

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"
)

func TestConcurrentPushesHandleRaces(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")

	// Many clients race different edits at base 0 for one workout.
	const racers = 8
	statuses := make([]int, racers)
	bodies := make([][]byte, racers)
	var wg sync.WaitGroup
	for i := 0; i < racers; i++ {
		wg.Add(1)
		go func(index int) {
			defer wg.Done()
			id := "race-workout"
			rec := h.request("alice", http.MethodPost, "/v1/sync/push", testPushRequest{
				Generation: gen,
				Operations: []testPushOperation{{
					OpID: fmt.Sprintf("race-op-%d", index), ID: id, BaseVersion: 0,
					Workout: makeWorkout(id, float64(100+index), fmt.Sprintf("racer %d", index)),
				}},
			})
			statuses[index] = rec.Code
			bodies[index] = rec.Body.Bytes()
		}(i)
	}
	wg.Wait()
	okCount, conflictCount := 0, 0
	for i, status := range statuses {
		if status != http.StatusOK {
			t.Fatalf("racer %d status = %d body=%s", i, status, bodies[i])
		}
		if strings.Contains(string(bodies[i]), `"status":"ok"`) {
			okCount++
		}
		if strings.Contains(string(bodies[i]), `"status":"conflict"`) {
			conflictCount++
		}
	}
	if okCount != 1 || conflictCount != racers-1 {
		t.Fatalf("race results ok=%d conflict=%d; bodies=%s", okCount, conflictCount, bodies)
	}
	if all := h.pull("alice", gen, 0, 16); len(all.Changes) != 1 || all.Changes[0].Version != 1 {
		t.Fatalf("race created wrong record state: %+v", all)
	}

	// Concurrent identical retries all succeed with the same version and one change.
	retryBodies := make([][]byte, racers)
	statuses = make([]int, racers)
	for i := 0; i < racers; i++ {
		wg.Add(1)
		go func(index int) {
			defer wg.Done()
			id := "retry-workout"
			rec := h.request("alice", http.MethodPost, "/v1/sync/push", testPushRequest{
				Generation: gen,
				Operations: []testPushOperation{{
					OpID: "retry-op", ID: id, BaseVersion: 0,
					Workout: makeWorkout(id, 42.5, "same"),
				}},
			})
			statuses[index] = rec.Code
			retryBodies[index] = rec.Body.Bytes()
		}(i)
	}
	wg.Wait()
	for i, status := range statuses {
		if status != http.StatusOK {
			t.Fatalf("retry racer %d status = %d body=%s", i, status, retryBodies[i])
		}
		var decoded map[string]any
		if err := json.Unmarshal(retryBodies[i], &decoded); err != nil {
			t.Fatal(err)
		}
		if !strings.Contains(string(retryBodies[i]), `"status":"ok"`) ||
			!strings.Contains(string(retryBodies[i]), `"version":1`) {
			t.Fatalf("retry racer %d response = %s", i, retryBodies[i])
		}
	}
}
