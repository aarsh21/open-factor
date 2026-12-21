package syncapi

import (
	"fmt"
	"math"
)

func validateWorkoutValue(value any) ([]byte, string, error) {
	m, ok := mapValue(value)
	if !ok || m == nil {
		return nil, "", fmt.Errorf("%w: workout must be an object", errInvalidRequest)
	}
	if err := rejectUnknownFields(m, workoutFields); err != nil {
		return nil, "", err
	}

	id, err := requireStringField(m, "id", true)
	if err != nil {
		return nil, "", err
	}
	if _, err := requireStringField(m, "name", false); err != nil {
		return nil, "", err
	}
	startedAt, err := requireInt64Field(m, "startedAt")
	if err != nil || startedAt < 0 {
		return nil, "", fmt.Errorf("%w: invalid startedAt", errInvalidRequest)
	}
	finishedValue, hasFinished := m["finishedAt"]
	if !hasFinished || finishedValue == nil {
		return nil, "", fmt.Errorf("%w: finishedAt is required", errInvalidRequest)
	}
	finishedAt, err := parseJSONInt64(finishedValue)
	if err != nil || finishedAt < 0 || finishedAt < startedAt {
		return nil, "", fmt.Errorf("%w: invalid finishedAt", errInvalidRequest)
	}

	restUntil, err := requireInt64Field(m, "restUntil")
	if err != nil || restUntil < 0 {
		return nil, "", fmt.Errorf("%w: invalid restUntil", errInvalidRequest)
	}
	for _, key := range []string{
		"programId", "selectedExerciseId", "programDayId", "gymId", "routineId",
	} {
		if err := optionalNullableStringField(m, key, true); err != nil {
			return nil, "", err
		}
	}
	if err := optionalNullableInt64Field(m, "pausedAt", 0); err != nil {
		return nil, "", err
	}
	pausedDurationMs, err := requireInt64Field(m, "pausedDurationMs")
	if err != nil || pausedDurationMs < 0 {
		return nil, "", fmt.Errorf("%w: invalid pausedDurationMs", errInvalidRequest)
	}
	if err := optionalNullableInt32Field(m, "programCycle", math.MinInt32, math.MaxInt32); err != nil {
		return nil, "", err
	}

	if err := validateEffortPrompts(m); err != nil {
		return nil, "", err
	}
	if err := validateExercises(m); err != nil {
		return nil, "", err
	}
	if _, err := requireStringField(m, "notes", false); err != nil {
		return nil, "", err
	}

	canonical, err := marshalCompact(m)
	if err != nil {
		return nil, "", fmt.Errorf("%w: invalid workout encoding", errInvalidRequest)
	}
	if len(canonical) > maxWorkoutBytes {
		return nil, "", errWorkoutTooLarge
	}
	return canonical, id, nil
}

func validateEffortPrompts(workout map[string]any) error {
	value, ok := workout["effortPrompts"]
	if !ok {
		return nil
	}
	if value == nil {
		return fmt.Errorf("%w: effortPrompts must be an array", errInvalidRequest)
	}
	prompts, ok := value.([]any)
	if !ok {
		return fmt.Errorf("%w: effortPrompts must be an array", errInvalidRequest)
	}
	for _, promptValue := range prompts {
		prompt, ok := mapValue(promptValue)
		if !ok || prompt == nil {
			return fmt.Errorf("%w: effort prompt must be an object", errInvalidRequest)
		}
		if err := rejectUnknownFields(prompt, effortPromptFields); err != nil {
			return err
		}
		if _, err := requireStringField(prompt, "exerciseId", true); err != nil {
			return err
		}
		if _, err := requireBoolField(prompt, "afterRest"); err != nil {
			return err
		}
	}
	return nil
}
