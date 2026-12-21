package syncapi

import (
	"fmt"
	"math"
	"strings"
)

func validateExercises(workout map[string]any) error {
	value, ok := workout["exercises"]
	if !ok || value == nil {
		return fmt.Errorf("%w: exercises is required", errInvalidRequest)
	}
	exercises, ok := value.([]any)
	if !ok {
		return fmt.Errorf("%w: exercises must be an array", errInvalidRequest)
	}
	seen := make(map[string]struct{}, len(exercises))
	for _, exerciseValue := range exercises {
		exercise, ok := mapValue(exerciseValue)
		if !ok || exercise == nil {
			return fmt.Errorf("%w: session exercise must be an object", errInvalidRequest)
		}
		id, err := validateSessionExercise(exercise)
		if err != nil {
			return err
		}
		if _, exists := seen[id]; exists {
			return fmt.Errorf("%w: duplicate session exercise id", errInvalidRequest)
		}
		seen[id] = struct{}{}
	}
	return nil
}

func validateSessionExercise(exercise map[string]any) (string, error) {
	if err := rejectUnknownFields(exercise, sessionExerciseFields); err != nil {
		return "", err
	}
	id, err := requireStringField(exercise, "id", true)
	if err != nil {
		return "", err
	}
	if _, err := requireStringField(exercise, "exerciseId", true); err != nil {
		return "", err
	}
	if err := optionalNullableStringField(exercise, "exerciseName", false); err != nil {
		return "", err
	}
	if _, err := requireStringField(exercise, "notes", false); err != nil {
		return "", err
	}
	if err := optionalNullableInt32Field(exercise, "restSeconds", 0, math.MaxInt32); err != nil {
		return "", err
	}
	if err := optionalNullableStringField(exercise, "supersetId", true); err != nil {
		return "", err
	}
	if err := optionalNonNullBoolField(exercise, "lastNoteDismissed"); err != nil {
		return "", err
	}
	if err := validateReviewedEffortSetIDs(exercise); err != nil {
		return "", err
	}
	if err := validateSets(exercise); err != nil {
		return "", err
	}
	return id, nil
}

func validateReviewedEffortSetIDs(exercise map[string]any) error {
	value, ok := exercise["reviewedEffortSetIds"]
	if !ok || value == nil {
		return fmt.Errorf("%w: reviewedEffortSetIds is required", errInvalidRequest)
	}
	items, ok := value.([]any)
	if !ok {
		return fmt.Errorf("%w: reviewedEffortSetIds must be an array", errInvalidRequest)
	}
	seen := make(map[string]struct{}, len(items))
	for _, item := range items {
		id, ok := item.(string)
		if !ok || strings.TrimSpace(id) == "" {
			return fmt.Errorf("%w: reviewedEffortSetIds entries must be nonempty strings", errInvalidRequest)
		}
		if _, exists := seen[id]; exists {
			return fmt.Errorf("%w: duplicate reviewedEffortSetIds entry", errInvalidRequest)
		}
		seen[id] = struct{}{}
	}
	return nil
}
