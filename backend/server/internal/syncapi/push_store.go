package syncapi

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
)

type pushResult struct {
	OpID    string          `json:"opId"`
	Status  string          `json:"status"`
	Version int64           `json:"version"`
	Workout json.RawMessage `json:"workout,omitempty"`
}

type pushResponse struct {
	Results []pushResult `json:"results"`
}

func applyPushOperations(ctx context.Context, tx *sql.Tx, accountID string, operations []pushOperation) ([]pushResult, *apiError, error) {
	results := make([]pushResult, 0, len(operations))
	for _, op := range operations {
		var fingerprint string
		var isConflict int
		var version int64
		var storedWorkout sql.NullString
		err := tx.QueryRowContext(
			ctx,
			`SELECT fingerprint, is_conflict, version, workout
			 FROM sync_receipts WHERE account_id = ? AND op_id = ?`,
			accountID, op.opID,
		).Scan(&fingerprint, &isConflict, &version, &storedWorkout)
		if err == nil {
			if fingerprint != op.fingerprint {
				return nil, &apiError{status: http.StatusConflict, code: "operation_id_reuse"}, nil
			}
			results = append(results, resultFromReceipt(op.opID, isConflict != 0, version, storedWorkout))
			continue
		}
		if !errors.Is(err, sql.ErrNoRows) {
			return nil, nil, err
		}

		var currentVersion int64
		var currentWorkout sql.NullString
		err = tx.QueryRowContext(
			ctx,
			`SELECT version, workout FROM sync_records WHERE account_id = ? AND workout_id = ?`,
			accountID, op.workoutID,
		).Scan(&currentVersion, &currentWorkout)
		if err != nil && !errors.Is(err, sql.ErrNoRows) {
			return nil, nil, err
		}
		if errors.Is(err, sql.ErrNoRows) {
			currentVersion = 0
			currentWorkout = sql.NullString{}
		}

		if op.baseVersion != currentVersion {
			conflict := resultFromStored(op.opID, "conflict", currentVersion, currentWorkout)
			var receiptWorkout any
			if currentWorkout.Valid {
				receiptWorkout = currentWorkout.String
			}
			if _, err := tx.ExecContext(
				ctx,
				`INSERT INTO sync_receipts (account_id, op_id, fingerprint, is_conflict, version, workout)
				 VALUES (?, ?, ?, 1, ?, ?)`,
				accountID, op.opID, op.fingerprint, currentVersion, receiptWorkout,
			); err != nil {
				return nil, nil, err
			}
			results = append(results, conflict)
			continue
		}

		newVersion := currentVersion + 1
		if _, err := tx.ExecContext(
			ctx,
			`INSERT INTO sync_accounts (account_id, last_pos) VALUES (?, 0)
			 ON CONFLICT(account_id) DO NOTHING`,
			accountID,
		); err != nil {
			return nil, nil, err
		}
		if _, err := tx.ExecContext(
			ctx,
			`UPDATE sync_accounts SET last_pos = last_pos + 1 WHERE account_id = ?`,
			accountID,
		); err != nil {
			return nil, nil, err
		}
		var position int64
		if err := tx.QueryRowContext(
			ctx,
			`SELECT last_pos FROM sync_accounts WHERE account_id = ?`,
			accountID,
		).Scan(&position); err != nil {
			return nil, nil, err
		}
		var storedWorkoutValue any
		if !op.delete {
			workout, err := keepUnsaidPartialReps(op.workoutCanonical, currentWorkout.String)
			if err != nil {
				return nil, nil, err
			}
			if len(workout) > maxWorkoutBytes {
				return nil, &apiError{status: http.StatusRequestEntityTooLarge, code: "payload_too_large"}, nil
			}
			storedWorkoutValue = string(workout)
		}
		if _, err := tx.ExecContext(
			ctx,
			`INSERT INTO sync_records (account_id, workout_id, version, workout, change_pos)
			 VALUES (?, ?, ?, ?, ?)
			 ON CONFLICT(account_id, workout_id) DO UPDATE SET
				version = excluded.version,
				workout = excluded.workout,
				change_pos = excluded.change_pos`,
			accountID, op.workoutID, newVersion, storedWorkoutValue, position,
		); err != nil {
			return nil, nil, err
		}
		if _, err := tx.ExecContext(
			ctx,
			`INSERT INTO sync_receipts (account_id, op_id, fingerprint, is_conflict, version, workout)
			 VALUES (?, ?, ?, 0, ?, NULL)`,
			accountID, op.opID, op.fingerprint, newVersion,
		); err != nil {
			return nil, nil, err
		}
		results = append(results, pushResult{
			OpID:    op.opID,
			Status:  "ok",
			Version: newVersion,
		})
	}
	return results, nil, nil
}
func resultFromStored(opID, status string, version int64, workout sql.NullString) pushResult {
	result := pushResult{OpID: opID, Status: status, Version: version}
	if status == "conflict" {
		if workout.Valid {
			result.Workout = json.RawMessage(append([]byte(nil), workout.String...))
		} else {
			result.Workout = json.RawMessage("null")
		}
	}
	return result
}

func resultFromReceipt(opID string, isConflict bool, version int64, workout sql.NullString) pushResult {
	if isConflict {
		return resultFromStored(opID, "conflict", version, workout)
	}
	return pushResult{OpID: opID, Status: "ok", Version: version}
}
