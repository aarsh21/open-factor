package syncapi

import (
	"database/sql"
	"net/http"
)

type errorResponse struct {
	Error string `json:"error"`
}

type apiError struct {
	status int
	code   string
}

func (e *apiError) Error() string { return e.code }

func writeJSON(w http.ResponseWriter, status int, value any) {
	body, err := marshalCompact(value)
	if err != nil {
		body = []byte(`{"error":"internal_error"}`)
		status = http.StatusInternalServerError
	}
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_, _ = w.Write(body)
}

func writeError(w http.ResponseWriter, status int, code string) {
	writeJSON(w, status, errorResponse{Error: code})
}

func internalError(w http.ResponseWriter) {
	writeError(w, http.StatusInternalServerError, "internal_error")
}

type syncAPI struct {
	db      *sql.DB
	account func(*http.Request) string
}

// Register wires the sync v1 endpoints onto mux. The account callback returns
// the authenticated account ID or an empty string, which this package rejects.
func Register(mux *http.ServeMux, db *sql.DB, account func(*http.Request) string) {
	if db != nil {
		db.SetMaxOpenConns(1)
		db.SetMaxIdleConns(1)
	}
	api := &syncAPI{db: db, account: account}
	mux.HandleFunc("/v1/sync/summary", api.handleSummary)
	mux.HandleFunc("/v1/sync/push", api.handlePush)
	mux.HandleFunc("/v1/sync/pull", api.handlePull)
}

func (a *syncAPI) authenticate(w http.ResponseWriter, r *http.Request) (string, bool) {
	if a.account == nil {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return "", false
	}
	accountID := a.account(r)
	if accountID == "" {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return "", false
	}
	return accountID, true
}
