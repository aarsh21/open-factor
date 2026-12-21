package syncapi

import (
	"net/http"
)

func (a *syncAPI) handlePush(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		w.Header().Set("Allow", http.MethodPost)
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
	data, apiErr := readLimitedBody(w, r)
	if apiErr != nil {
		writeError(w, apiErr.status, apiErr.code)
		return
	}
	parsed, apiErr := parsePushRequest(data)
	if apiErr != nil {
		writeError(w, apiErr.status, apiErr.code)
		return
	}

	ctx := r.Context()
	tx, err := a.db.BeginTx(ctx, nil)
	if err != nil {
		internalError(w)
		return
	}
	defer tx.Rollback()

	generation, err := readGeneration(ctx, tx)
	if err != nil {
		internalError(w)
		return
	}
	if generation != parsed.generation {
		writeError(w, http.StatusConflict, "invalid_generation")
		return
	}
	results, apiErr, err := applyPushOperations(ctx, tx, accountID, parsed.operations)
	if err != nil {
		internalError(w)
		return
	}
	if apiErr != nil {
		writeError(w, apiErr.status, apiErr.code)
		return
	}
	if err := tx.Commit(); err != nil {
		internalError(w)
		return
	}
	writeJSON(w, http.StatusOK, pushResponse{Results: results})
}
