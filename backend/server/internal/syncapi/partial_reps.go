package syncapi

import (
	"encoding/json"
	"reflect"
	"strings"
)

type setKey struct{ entry, set string }

// keepUnsaidPartialReps returns incoming with what stored says about partial reps wherever incoming says nothing.
// An app from before the field leaves it out of everything it uploads, and no other phone may lose them, or hear that
// they were never taken out, because of that. Other reps are another set: its partial reps went with the old count.
func keepUnsaidPartialReps(incoming json.RawMessage, stored string) (json.RawMessage, error) {
	if !strings.Contains(stored, `"partialReps"`) {
		return incoming, nil
	}
	before, err := decodeJSONValue([]byte(stored))
	if err != nil {
		return nil, err
	}
	after, err := decodeJSONValue(incoming)
	if err != nil {
		return nil, err
	}
	known := map[setKey]map[string]any{}
	eachSet(before, func(key setKey, set map[string]any) {
		if _, said := set["partialReps"]; said {
			known[key] = set
		}
	})
	changed := false
	eachSet(after, func(key setKey, set map[string]any) {
		old, ok := known[key]
		if _, said := set["partialReps"]; said || !ok || !reflect.DeepEqual(old["reps"], set["reps"]) {
			return
		}
		set["partialReps"] = old["partialReps"]
		changed = true
	})
	if !changed {
		return incoming, nil
	}
	return marshalCompact(after)
}

// eachSet visits the sets of a workout that has been validated. A set's id is its own only within its exercise.
func eachSet(workout any, visit func(setKey, map[string]any)) {
	document, _ := workout.(map[string]any)
	entries, _ := document["exercises"].([]any)
	for _, entryValue := range entries {
		entry, _ := entryValue.(map[string]any)
		entryID, _ := entry["id"].(string)
		sets, _ := entry["sets"].([]any)
		for _, setValue := range sets {
			set, _ := setValue.(map[string]any)
			setID, _ := set["id"].(string)
			if set != nil {
				visit(setKey{entryID, setID}, set)
			}
		}
	}
}
