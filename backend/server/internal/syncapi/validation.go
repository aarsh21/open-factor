package syncapi

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math"
	"strconv"
	"strings"
)

var (
	errInvalidRequest  = errors.New("invalid request")
	errWorkoutTooLarge = errors.New("workout too large")
)

const (
	maxRequestBytes = 1 << 20
	maxWorkoutBytes = 256 << 10
	maxBatchOps     = 32
)

func decodeJSONValue(data []byte) (any, error) {
	dec := json.NewDecoder(bytes.NewReader(data))
	dec.UseNumber()
	var value any
	if err := dec.Decode(&value); err != nil {
		return nil, err
	}
	var trailing any
	if err := dec.Decode(&trailing); err == nil {
		return nil, fmt.Errorf("trailing JSON value")
	} else if !errors.Is(err, io.EOF) {
		return nil, err
	}
	return value, nil
}

func marshalCompact(value any) ([]byte, error) {
	var buf bytes.Buffer
	enc := json.NewEncoder(&buf)
	enc.SetEscapeHTML(false)
	if err := enc.Encode(value); err != nil {
		return nil, err
	}
	return bytes.TrimSuffix(buf.Bytes(), []byte("\n")), nil
}

func mapValue(value any) (map[string]any, bool) {
	m, ok := value.(map[string]any)
	return m, ok
}

func rejectUnknownFields(m map[string]any, allowed map[string]struct{}) error {
	for key := range m {
		if _, ok := allowed[key]; !ok {
			return fmt.Errorf("%w: unknown field %q", errInvalidRequest, key)
		}
	}
	return nil
}
func parseJSONInt64(value any) (int64, error) {
	number, ok := value.(json.Number)
	if !ok {
		return 0, fmt.Errorf("%w: expected integer", errInvalidRequest)
	}
	token := number.String()
	if strings.ContainsAny(token, ".eE") {
		return 0, fmt.Errorf("%w: expected integer", errInvalidRequest)
	}
	parsed, err := strconv.ParseInt(token, 10, 64)
	if err != nil {
		return 0, fmt.Errorf("%w: invalid integer", errInvalidRequest)
	}
	return parsed, nil
}

func parseJSONInt32(value any) (int32, error) {
	parsed, err := parseJSONInt64(value)
	if err != nil {
		return 0, err
	}
	if parsed < math.MinInt32 || parsed > math.MaxInt32 {
		return 0, fmt.Errorf("%w: integer out of range", errInvalidRequest)
	}
	return int32(parsed), nil
}

func parseJSONFloat(value any) (float64, error) {
	number, ok := value.(json.Number)
	if !ok {
		return 0, fmt.Errorf("%w: expected number", errInvalidRequest)
	}
	parsed, err := strconv.ParseFloat(number.String(), 64)
	if err != nil || math.IsNaN(parsed) || math.IsInf(parsed, 0) {
		return 0, fmt.Errorf("%w: invalid number", errInvalidRequest)
	}
	return parsed, nil
}
