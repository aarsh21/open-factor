package syncapi

import (
	"fmt"
	"strings"
)

func requireStringField(m map[string]any, key string, nonBlank bool) (string, error) {
	value, ok := m[key]
	if !ok || value == nil {
		return "", fmt.Errorf("%w: missing %s", errInvalidRequest, key)
	}
	s, ok := value.(string)
	if !ok {
		return "", fmt.Errorf("%w: %s must be a string", errInvalidRequest, key)
	}
	if nonBlank && strings.TrimSpace(s) == "" {
		return "", fmt.Errorf("%w: %s must be nonempty", errInvalidRequest, key)
	}
	return s, nil
}

func optionalNullableStringField(m map[string]any, key string, nonBlank bool) error {
	value, ok := m[key]
	if !ok || value == nil {
		return nil
	}
	s, ok := value.(string)
	if !ok {
		return fmt.Errorf("%w: %s must be a string or null", errInvalidRequest, key)
	}
	if nonBlank && strings.TrimSpace(s) == "" {
		return fmt.Errorf("%w: %s must not be blank", errInvalidRequest, key)
	}
	return nil
}

func optionalNonNullStringField(m map[string]any, key string) error {
	value, ok := m[key]
	if !ok {
		return nil
	}
	if value == nil {
		return fmt.Errorf("%w: %s must be a string", errInvalidRequest, key)
	}
	if _, ok := value.(string); !ok {
		return fmt.Errorf("%w: %s must be a string", errInvalidRequest, key)
	}
	return nil
}
func requireInt64Field(m map[string]any, key string) (int64, error) {
	value, ok := m[key]
	if !ok || value == nil {
		return 0, fmt.Errorf("%w: missing %s", errInvalidRequest, key)
	}
	parsed, err := parseJSONInt64(value)
	if err != nil {
		return 0, fmt.Errorf("%w: %s must be an integer", errInvalidRequest, key)
	}
	return parsed, nil
}

func optionalNonNullInt64Field(m map[string]any, key string, min int64) error {
	value, ok := m[key]
	if !ok {
		return nil
	}
	if value == nil {
		return fmt.Errorf("%w: %s must be an integer", errInvalidRequest, key)
	}
	parsed, err := parseJSONInt64(value)
	if err != nil || parsed < min {
		return fmt.Errorf("%w: invalid %s", errInvalidRequest, key)
	}
	return nil
}

func optionalNullableInt64Field(m map[string]any, key string, min int64) error {
	value, ok := m[key]
	if !ok || value == nil {
		return nil
	}
	parsed, err := parseJSONInt64(value)
	if err != nil || parsed < min {
		return fmt.Errorf("%w: invalid %s", errInvalidRequest, key)
	}
	return nil
}

func optionalNullableInt32Field(m map[string]any, key string, min, max int64) error {
	value, ok := m[key]
	if !ok || value == nil {
		return nil
	}
	parsed, err := parseJSONInt32(value)
	if err != nil || int64(parsed) < min || int64(parsed) > max {
		return fmt.Errorf("%w: invalid %s", errInvalidRequest, key)
	}
	return nil
}

func requireBoolField(m map[string]any, key string) (bool, error) {
	value, ok := m[key]
	if !ok || value == nil {
		return false, fmt.Errorf("%w: missing %s", errInvalidRequest, key)
	}
	parsed, ok := value.(bool)
	if !ok {
		return false, fmt.Errorf("%w: %s must be a boolean", errInvalidRequest, key)
	}
	return parsed, nil
}

func optionalNonNullBoolField(m map[string]any, key string) error {
	value, ok := m[key]
	if !ok {
		return nil
	}
	if value == nil {
		return fmt.Errorf("%w: %s must be a boolean", errInvalidRequest, key)
	}
	if _, ok := value.(bool); !ok {
		return fmt.Errorf("%w: %s must be a boolean", errInvalidRequest, key)
	}
	return nil
}

func optionalNullableBoolField(m map[string]any, key string) error {
	value, ok := m[key]
	if !ok || value == nil {
		return nil
	}
	if _, ok := value.(bool); !ok {
		return fmt.Errorf("%w: %s must be a boolean or null", errInvalidRequest, key)
	}
	return nil
}

func optionalNullableFloatField(m map[string]any, key string, min, max float64) error {
	value, ok := m[key]
	if !ok || value == nil {
		return nil
	}
	parsed, err := parseJSONFloat(value)
	if err != nil || parsed < min || parsed > max {
		return fmt.Errorf("%w: invalid %s", errInvalidRequest, key)
	}
	return nil
}

func optionalNullableIntValue(m map[string]any, key string, min, max int64) (int64, bool, error) {
	value, ok := m[key]
	if !ok || value == nil {
		return 0, false, nil
	}
	parsed, err := parseJSONInt64(value)
	if err != nil || parsed < min || parsed > max {
		return 0, false, fmt.Errorf("%w: invalid %s", errInvalidRequest, key)
	}
	return parsed, true, nil
}
