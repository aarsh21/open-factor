package syncapi_test

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/url"
	"path/filepath"
	"testing"

	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
	_ "github.com/mattn/go-sqlite3"
)

type apiHarness struct {
	tb   testing.TB
	path string
	db   *sql.DB
	mux  *http.ServeMux
}

func newAPIHarness(tb testing.TB) *apiHarness {
	tb.Helper()
	path := filepath.Join(tb.TempDir(), "sync.db")
	h := &apiHarness{tb: tb, path: path}
	h.open()
	tb.Cleanup(func() {
		if h.db != nil {
			_ = h.db.Close()
		}
	})
	return h
}

func (h *apiHarness) open() {
	h.tb.Helper()
	db, err := sql.Open("sqlite3", h.path)
	if err != nil {
		h.tb.Fatalf("open sqlite: %v", err)
	}
	if err := syncapi.Migrate(db); err != nil {
		h.tb.Fatalf("migrate: %v", err)
	}
	mux := http.NewServeMux()
	syncapi.Register(mux, db, func(r *http.Request) string {
		return r.Header.Get("X-Test-Account")
	})
	h.db = db
	h.mux = mux
}

func (h *apiHarness) reopen() {
	if h.db != nil {
		if err := h.db.Close(); err != nil {
			h.tb.Fatalf("close sqlite: %v", err)
		}
	}
	h.open()
}

func (h *apiHarness) request(account, method, path string, body any) *httptest.ResponseRecorder {
	h.tb.Helper()
	var raw []byte
	var err error
	if body != nil {
		raw, err = json.Marshal(body)
		if err != nil {
			h.tb.Fatalf("marshal request: %v", err)
		}
	}
	return h.requestRaw(account, method, path, raw)
}

func (h *apiHarness) requestRaw(account, method, path string, raw []byte) *httptest.ResponseRecorder {
	h.tb.Helper()
	req := httptest.NewRequest(method, path, bytes.NewReader(raw))
	if account != "" {
		req.Header.Set("X-Test-Account", account)
	}
	if raw != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	rec := httptest.NewRecorder()
	h.mux.ServeHTTP(rec, req)
	return rec
}

func (h *apiHarness) generation(account string) string {
	h.tb.Helper()
	rec := h.request(account, http.MethodGet, "/v1/sync/summary", nil)
	if rec.Code != http.StatusOK {
		h.tb.Fatalf("summary status %d: %s", rec.Code, rec.Body.String())
	}
	var summary struct {
		Count      int64  `json:"count"`
		Generation string `json:"generation"`
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &summary); err != nil {
		h.tb.Fatalf("decode summary: %v", err)
	}
	return summary.Generation
}

type testPushOperation struct {
	OpID        string `json:"opId"`
	ID          string `json:"id"`
	BaseVersion int64  `json:"baseVersion"`
	Workout     any    `json:"workout"`
}

type testPushRequest struct {
	Generation string              `json:"generation"`
	Operations []testPushOperation `json:"operations"`
}

type testPushResult struct {
	OpID    string          `json:"opId"`
	Status  string          `json:"status"`
	Version int64           `json:"version"`
	Workout json.RawMessage `json:"workout"`
}

type testPushResponse struct {
	Results []testPushResult `json:"results"`
}

func (h *apiHarness) push(account, generation string, ops ...testPushOperation) (int, testPushResponse, []byte) {
	h.tb.Helper()
	rec := h.request(account, http.MethodPost, "/v1/sync/push", testPushRequest{
		Generation: generation,
		Operations: ops,
	})
	var decoded testPushResponse
	if rec.Code == http.StatusOK {
		if err := json.Unmarshal(rec.Body.Bytes(), &decoded); err != nil {
			h.tb.Fatalf("decode push response: %v body=%s", err, rec.Body.String())
		}
	}
	return rec.Code, decoded, rec.Body.Bytes()
}

func (h *apiHarness) pullPath(generation string, after int64, limit int) string {
	query := url.Values{}
	query.Set("generation", generation)
	query.Set("after", fmt.Sprintf("%d", after))
	if limit > 0 {
		query.Set("limit", fmt.Sprintf("%d", limit))
	}
	return "/v1/sync/pull?" + query.Encode()
}

type testPullChange struct {
	ID      string          `json:"id"`
	Version int64           `json:"version"`
	Workout json.RawMessage `json:"workout"`
}

type testPullResponse struct {
	Changes []testPullChange `json:"changes"`
	Cursor  int64            `json:"cursor"`
	More    bool             `json:"more"`
}

func (h *apiHarness) pull(account, generation string, after int64, limit int) testPullResponse {
	h.tb.Helper()
	rec := h.request(account, http.MethodGet, h.pullPath(generation, after, limit), nil)
	if rec.Code != http.StatusOK {
		h.tb.Fatalf("pull status %d: %s", rec.Code, rec.Body.String())
	}
	var decoded testPullResponse
	if err := json.Unmarshal(rec.Body.Bytes(), &decoded); err != nil {
		h.tb.Fatalf("decode pull: %v body=%s", err, rec.Body.String())
	}
	if decoded.Changes == nil {
		h.tb.Fatalf("pull changes must be a JSON array, got %s", rec.Body.String())
	}
	return decoded
}
