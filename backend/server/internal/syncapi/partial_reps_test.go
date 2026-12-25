package syncapi_test

import (
	"net/http"
	"strings"
	"testing"
)

func TestCarriedPartialRepsCountTowardsTheSizeOfAWorkout(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	push := func(op string, base int64, partials any, notes int) (int, []byte) {
		workout := makeWorkout("w", 100, strings.Repeat("n", notes))
		if partials != nil {
			workout["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)["partialReps"] = partials
		}
		code, _, raw := h.push("alice", gen, testPushOperation{OpID: op, ID: "w", BaseVersion: base, Workout: workout})
		return code, raw
	}
	if code, raw := push("counted", 0, 3, 0); code != http.StatusOK {
		t.Fatalf("push = %d %s", code, raw)
	}
	room := 256<<10 - len(mustJSON(t, makeWorkout("w", 100, "")))
	if code, raw := push("just fits without them", 1, nil, room); code != http.StatusRequestEntityTooLarge {
		t.Fatalf("push = %d %s", code, raw)
	}
	page := h.pull("alice", gen, 0, 16)
	if len(page.Changes) != 1 || page.Changes[0].Version != 1 {
		t.Fatalf("the refused upload changed something: %+v", page)
	}
	if code, raw := push("shorter", 1, nil, room-100); code != http.StatusOK {
		t.Fatalf("push = %d %s", code, raw)
	}
}

func TestAnUploadThatSaysNothingAboutPartialRepsKeepsThem(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	version, cursor := int64(0), int64(0)
	// Uploads what change makes of the workout and returns the set every other phone then sees.
	push := func(op string, change func(workout, set map[string]any)) map[string]any {
		t.Helper()
		workout := makeWorkout("w", 100, op)
		change(workout, workout["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any))
		for range 2 { // The second one is a retry, and is no reuse of the operation.
			code, resp, raw := h.push("alice", gen, testPushOperation{OpID: op, ID: "w", BaseVersion: version, Workout: workout})
			if code != http.StatusOK || resp.Results[0].Status != "ok" || resp.Results[0].Version != version+1 {
				t.Fatalf("%s = %d %s", op, code, raw)
			}
		}
		version++
		page := h.pull("alice", gen, cursor, 16)
		cursor = page.Cursor
		stored := apiDecodeJSON(t, page.Changes[0].Workout).(map[string]any)
		if stored["notes"] != op {
			t.Fatalf("%s: the rest of the upload was not stored: %v", op, stored["notes"])
		}
		return stored["exercises"].([]any)[0].(map[string]any)["sets"].([]any)[0].(map[string]any)
	}
	want := func(set map[string]any, said bool, value any) {
		t.Helper()
		got, ok := set["partialReps"]
		if ok != said || (value == nil) != (got == nil) || (value != nil && string(mustJSON(t, got)) != string(mustJSON(t, value))) {
			t.Fatalf("partialReps = %v (said %v), want %v (said %v)", got, ok, value, said)
		}
	}
	silent := func(_, _ map[string]any) {}
	want(push("never counted", silent), false, nil)
	want(push("counted", func(_, set map[string]any) { set["partialReps"] = 3 }), true, 3)
	want(push("older app renames", func(w, _ map[string]any) { w["name"] = "Renamed" }), true, 3)
	want(push("taken out", func(_, set map[string]any) { set["partialReps"] = nil }), true, nil)
	want(push("older app after that", silent), true, nil)
	want(push("counted again", func(_, set map[string]any) { set["partialReps"] = 2 }), true, 2)
	want(push("other reps", func(_, set map[string]any) { set["reps"] = 9 }), false, nil)
	want(push("counted once more", func(_, set map[string]any) { set["partialReps"] = 4 }), true, 4)
	want(push("another exercise", func(w, _ map[string]any) {
		w["exercises"].([]any)[0].(map[string]any)["id"] = "someone-else"
	}), false, nil)
}
