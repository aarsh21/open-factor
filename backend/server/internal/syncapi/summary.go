package syncapi

import (
	"database/sql"
	"net/http"
)

type summaryResponse struct {
	Count      int64  `json:"count"`
	Generation string `json:"generation"`
}

func (a *syncAPI) handleSummary(w http.ResponseWriter, r *http.Request) {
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
	ctx := r.Context()
	tx, err := a.db.BeginTx(ctx, &sql.TxOptions{ReadOnly: true})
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
	var count int64
	if err := tx.QueryRowContext(
		ctx,
		`SELECT COUNT(*) FROM sync_records WHERE account_id = ? AND workout IS NOT NULL`,
		accountID,
	).Scan(&count); err != nil {
		internalError(w)
		return
	}
	if err := tx.Commit(); err != nil {
		internalError(w)
		return
	}
	writeJSON(w, http.StatusOK, summaryResponse{Count: count, Generation: generation})
}
