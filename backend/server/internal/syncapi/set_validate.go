package syncapi

import (
	"fmt"
	"math"
)

type setLink struct {
	id        string
	side      *string
	pairID    *string
	segmentOf *string
	kind      string
	warmup    bool
}

func optionalNullableStringPointer(m map[string]any, key string) (*string, error) {
	value, ok := m[key]
	if !ok || value == nil {
		return nil, nil
	}
	s, ok := value.(string)
	if !ok {
		return nil, fmt.Errorf("%w: %s must be a string or null", errInvalidRequest, key)
	}
	return &s, nil
}

func validateSets(exercise map[string]any) error {
	value, ok := exercise["sets"]
	if !ok || value == nil {
		return fmt.Errorf("%w: sets is required", errInvalidRequest)
	}
	sets, ok := value.([]any)
	if !ok {
		return fmt.Errorf("%w: sets must be an array", errInvalidRequest)
	}
	links := make([]setLink, 0, len(sets))
	byID := make(map[string]setLink, len(sets))
	for _, setValue := range sets {
		set, ok := mapValue(setValue)
		if !ok || set == nil {
			return fmt.Errorf("%w: set must be an object", errInvalidRequest)
		}
		if err := rejectUnknownFields(set, loggedSetFields); err != nil {
			return err
		}
		id, err := requireStringField(set, "id", true)
		if err != nil {
			return err
		}
		if _, exists := byID[id]; exists {
			return fmt.Errorf("%w: duplicate set id", errInvalidRequest)
		}
		if err := validateSetFields(set); err != nil {
			return err
		}
		side, err := optionalNullableStringPointer(set, "side")
		if err != nil {
			return err
		}
		if side != nil && *side != "LEFT" && *side != "RIGHT" {
			return fmt.Errorf("%w: invalid set side", errInvalidRequest)
		}
		pairID, err := optionalNullableStringPointer(set, "pairId")
		if err != nil {
			return err
		}
		segmentOf, err := optionalNullableStringPointer(set, "segmentOf")
		if err != nil {
			return err
		}
		kindValue, hasKind := set["kind"]
		if !hasKind || kindValue == nil {
			return fmt.Errorf("%w: kind is required", errInvalidRequest)
		}
		kind, ok := kindValue.(string)
		if !ok || (kind != "STANDARD" && kind != "MYO" && kind != "FAILURE") {
			return fmt.Errorf("%w: invalid set kind", errInvalidRequest)
		}
		warmup, err := requireBoolField(set, "warmup")
		if err != nil {
			return err
		}
		link := setLink{
			id:        id,
			side:      side,
			pairID:    pairID,
			segmentOf: segmentOf,
			kind:      kind,
			warmup:    warmup,
		}
		links = append(links, link)
		byID[id] = link
	}
	return validateSetLinks(links, byID)
}

func validateSetFields(set map[string]any) error {
	weightValue, hasWeight := set["weightKg"]
	if !hasWeight {
		return fmt.Errorf("%w: weightKg is required", errInvalidRequest)
	}
	if weightValue != nil {
		if err := optionalNullableFloatField(set, "weightKg", 0, 5000); err != nil {
			return err
		}
	}
	repsValue, hasReps := set["reps"]
	if !hasReps {
		return fmt.Errorf("%w: reps is required", errInvalidRequest)
	}
	if repsValue != nil {
		if _, _, err := optionalNullableIntValue(set, "reps", 0, 9999); err != nil {
			return err
		}
	}
	if _, _, err := optionalNullableIntValue(set, "rir", 0, 10); err != nil {
		return err
	}
	if _, _, err := optionalNullableIntValue(set, "partialReps", 1, 999); err != nil {
		return err
	}
	if _, err := requireBoolField(set, "completed"); err != nil {
		return err
	}
	if _, _, err := optionalNullableIntValue(set, "targetRepsMin", 0, math.MaxInt32); err != nil {
		return err
	}
	if _, _, err := optionalNullableIntValue(set, "targetRepsMax", 0, math.MaxInt32); err != nil {
		return err
	}
	if _, _, err := optionalNullableIntValue(set, "targetRir", 0, 10); err != nil {
		return err
	}
	if err := optionalNullableFloatField(set, "assistanceKg", 0, 5000); err != nil {
		return err
	}
	if err := optionalNullableFloatField(set, "durationSeconds", 0, math.MaxFloat64); err != nil {
		return err
	}
	if err := optionalNullableFloatField(set, "distanceMeters", 0, math.MaxFloat64); err != nil {
		return err
	}
	for _, key := range []string{"pairId", "segmentOf"} {
		if err := optionalNullableStringField(set, key, true); err != nil {
			return err
		}
	}
	return nil
}
