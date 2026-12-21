package syncapi

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"net/http"
)

func readLimitedBody(w http.ResponseWriter, r *http.Request) ([]byte, *apiError) {
	if r.Body == nil {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	if r.ContentLength > maxRequestBytes {
		return nil, &apiError{status: http.StatusRequestEntityTooLarge, code: "payload_too_large"}
	}
	body := http.MaxBytesReader(w, r.Body, maxRequestBytes)
	data, err := io.ReadAll(body)
	if err != nil {
		var maxErr *http.MaxBytesError
		if errors.As(err, &maxErr) {
			return nil, &apiError{status: http.StatusRequestEntityTooLarge, code: "payload_too_large"}
		}
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	return data, nil
}

type pushOperation struct {
	opID             string
	workoutID        string
	baseVersion      int64
	delete           bool
	workoutCanonical []byte
	fingerprint      string
}

type parsedPush struct {
	generation string
	operations []pushOperation
}

func parsePushRequest(data []byte) (*parsedPush, *apiError) {
	value, err := decodeJSONValue(data)
	if err != nil {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	root, ok := mapValue(value)
	if !ok || root == nil {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	if err := rejectUnknownFields(root, map[string]struct{}{
		"generation": {},
		"operations": {},
	}); err != nil {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	generation, err := requireStringField(root, "generation", false)
	if err != nil {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	opsValue, present := root["operations"]
	if !present || opsValue == nil {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	rawOperations, ok := opsValue.([]any)
	if !ok {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}
	if len(rawOperations) > maxBatchOps {
		return nil, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
	}

	operations := make([]pushOperation, 0, len(rawOperations))
	for _, rawOperation := range rawOperations {
		opMap, ok := mapValue(rawOperation)
		if !ok || opMap == nil {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		if err := rejectUnknownFields(opMap, map[string]struct{}{
			"opId":        {},
			"id":          {},
			"baseVersion": {},
			"workout":     {},
		}); err != nil {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		opID, err := requireStringField(opMap, "opId", true)
		if err != nil {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		workoutID, err := requireStringField(opMap, "id", true)
		if err != nil {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		baseVersion, err := requireInt64Field(opMap, "baseVersion")
		if err != nil || baseVersion < 0 {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		workoutValue, present := opMap["workout"]
		if !present {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		op := pushOperation{
			opID:        opID,
			workoutID:   workoutID,
			baseVersion: baseVersion,
		}
		if workoutValue == nil {
			op.delete = true
		} else {
			canonical, canonicalID, err := validateWorkoutValue(workoutValue)
			if err != nil {
				if errors.Is(err, errWorkoutTooLarge) {
					return nil, &apiError{status: http.StatusRequestEntityTooLarge, code: "payload_too_large"}
				}
				return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_workout"}
			}
			if canonicalID != workoutID {
				return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
			}
			op.workoutCanonical = canonical
		}
		fingerprint, err := computeFingerprint(op)
		if err != nil {
			return nil, &apiError{status: http.StatusUnprocessableEntity, code: "invalid_operation"}
		}
		op.fingerprint = fingerprint
		operations = append(operations, op)
	}
	return &parsedPush{generation: generation, operations: operations}, nil
}
func computeFingerprint(op pushOperation) (string, error) {
	workout := json.RawMessage("null")
	if !op.delete {
		workout = json.RawMessage(op.workoutCanonical)
	}
	content := struct {
		ID          string          `json:"id"`
		BaseVersion int64           `json:"baseVersion"`
		Workout     json.RawMessage `json:"workout"`
	}{
		ID:          op.workoutID,
		BaseVersion: op.baseVersion,
		Workout:     workout,
	}
	data, err := marshalCompact(content)
	if err != nil {
		return "", err
	}
	sum := sha256.Sum256(data)
	return hex.EncodeToString(sum[:]), nil
}
