package syncapi

import (
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
	"strconv"
)

const (
	defaultPullLimit = 16
	maxPullLimit     = 100
)

type pullChange struct {
	ID      string          `json:"id"`
	Version int64           `json:"version"`
	Workout json.RawMessage `json:"workout"`
}

type pullResponse struct {
	Changes []pullChange `json:"changes"`
	Cursor  int64        `json:"cursor"`
	More    bool         `json:"more"`
}

func parseUnsignedInt64(raw string) (int64, bool) {
	if raw == "" {
		return 0, false
	}
	for i := 0; i < len(raw); i++ {
		if raw[i] < '0' || raw[i] > '9' {
			return 0, false
		}
	}
	parsed, err := strconv.ParseInt(raw, 10, 64)
	if err != nil {
		return 0, false
	}
	return parsed, true
}
func parsePullParams(r *http.Request) (string, int64, int, *apiError) {
	query := r.URL.Query()
	generation := query.Get("generation")
	if generation == "" {
		return "", 0, 0, &apiError{status: http.StatusConflict, code: "invalid_generation"}
	}
	values, present := query["after"]
	if !present || len(values) != 1 {
		return "", 0, 0, &apiError{status: http.StatusConflict, code: "invalid_cursor"}
	}
	after, ok := parseUnsignedInt64(values[0])
	if !ok {
		return "", 0, 0, &apiError{status: http.StatusConflict, code: "invalid_cursor"}
	}
	limit := defaultPullLimit
	if values, present := query["limit"]; present {
		if len(values) != 1 {
			return "", 0, 0, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
		}
		parsed, ok := parseUnsignedInt64(values[0])
		if !ok || parsed <= 0 {
			return "", 0, 0, &apiError{status: http.StatusBadRequest, code: "invalid_request"}
		}
		if parsed > maxPullLimit {
			parsed = maxPullLimit
		}
		limit = int(parsed)
	}
	return generation, after, limit, nil
}
func (a *syncAPI) handlePull(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		w.Header().Set("Allow", http.MethodGet)
		writeError(w, http.StatusMethodNotAllowed, "method_not_allowed")
		return
	}
	accountID, ok := a.authenticate(w, r)
	if !ok {
		return
	}
	if a.db == nil {
		internalError(w)
		return
	}
	generation, after, limit, apiErr := parsePullParams(r)
	if apiErr != nil {
		writeError(w, apiErr.status, apiErr.code)
		return
	}

	ctx := r.Context()
	tx, err := a.db.BeginTx(ctx, &sql.TxOptions{ReadOnly: true})
	if err != nil {
		internalError(w)
		return
	}
	defer tx.Rollback()

	currentGeneration, err := readGeneration(ctx, tx)
	if err != nil {
		internalError(w)
		return
	}
	if currentGeneration != generation {
		writeError(w, http.StatusConflict, "invalid_generation")
		return
	}
	var lastPosition int64
	err = tx.QueryRowContext(
		ctx,
		`SELECT last_pos FROM sync_accounts WHERE account_id = ?`,
		accountID,
	).Scan(&lastPosition)
	if errors.Is(err, sql.ErrNoRows) {
		lastPosition = 0
	} else if err != nil {
		internalError(w)
		return
	}
	if after > lastPosition {
		writeError(w, http.StatusConflict, "invalid_cursor")
		return
	}

	rows, err := tx.QueryContext(
		ctx,
		`SELECT workout_id, version, workout, change_pos
		 FROM sync_records
		 WHERE account_id = ? AND change_pos > ?
		 ORDER BY change_pos ASC
		 LIMIT ?`,
		accountID, after, limit+1,
	)
	if err != nil {
		internalError(w)
		return
	}
	defer rows.Close()

	changes := make([]pullChange, 0, limit)
	cursor := after
	more := false
	count, payloadBytes := 0, 0
	for rows.Next() {
		var workoutID string
		var version int64
		var workout sql.NullString
		var position int64
		if err := rows.Scan(&workoutID, &version, &workout, &position); err != nil {
			rows.Close()
			internalError(w)
			return
		}
		// A page of 100 large workouts would otherwise retain tens of MiB while
		// encoding. The cursor stays on the last record actually returned.
		payloadBytes += len(workout.String) + len(workoutID)
		if count >= limit || (count > 0 && payloadBytes > maxRequestBytes) {
			more = true
			break
		}
		change := pullChange{
			ID:      workoutID,
			Version: version,
			Workout: json.RawMessage("null"),
		}
		if workout.Valid {
			change.Workout = json.RawMessage(append([]byte(nil), workout.String...))
		}
		changes = append(changes, change)
		cursor = position
		count++
	}
	if err := rows.Err(); err != nil {
		internalError(w)
		return
	}
	rows.Close()
	// Do not pin the sole SQLite connection behind a slow HTTP client.
	if err := tx.Commit(); err != nil {
		internalError(w)
		return
	}
	writeJSON(w, http.StatusOK, pullResponse{Changes: changes, Cursor: cursor, More: more})
}
