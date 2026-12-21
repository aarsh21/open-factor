package syncapi_test

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
	_ "github.com/mattn/go-sqlite3"
)

func fixtureContentPath(t *testing.T) string {
	t.Helper()
	dir, err := os.Getwd()
	if err != nil {
		t.Fatal(err)
	}
	for {
		candidate := filepath.Join(dir, "contracts", "sync", "v1", "examples", "workout.json")
		if _, err := os.Stat(candidate); err == nil {
			return candidate
		}
		parent := filepath.Dir(dir)
		if parent == dir {
			t.Fatal("contracts/sync/v1/examples/workout.json not found from test working directory")
		}
		dir = parent
	}
}

func loadJSON(t *testing.T, raw []byte) any {
	t.Helper()
	decoder := json.NewDecoder(bytes.NewReader(raw))
	decoder.UseNumber()
	var value any
	if err := decoder.Decode(&value); err != nil {
		t.Fatalf("decode JSON: %v\n%s", err, raw)
	}
	return value
}

func normalizeNumbers(value any) any {
	switch typed := value.(type) {
	case map[string]any:
		normalized := make(map[string]any, len(typed))
		for key, item := range typed {
			normalized[key] = normalizeNumbers(item)
		}
		return normalized
	case []any:
		normalized := make([]any, len(typed))
		for index, item := range typed {
			normalized[index] = normalizeNumbers(item)
		}
		return normalized
	case json.Number:
		number, err := typed.Float64()
		if err != nil {
			panic(fmt.Sprintf("invalid JSON number %q: %v", typed, err))
		}
		return number
	default:
		return value
	}
}

func decodeJSON(t *testing.T, raw []byte) any {
	t.Helper()
	return normalizeNumbers(loadJSON(t, raw))
}

func cloneJSONMap(t *testing.T, source map[string]any) map[string]any {
	t.Helper()
	raw, err := json.Marshal(source)
	if err != nil {
		t.Fatal(err)
	}
	cloned, ok := decodeJSON(t, raw).(map[string]any)
	if !ok {
		t.Fatal("fixture is not a JSON object")
	}
	return cloned
}

func request(t *testing.T, handler http.Handler, method, path string, body any) *httptest.ResponseRecorder {
	t.Helper()
	var reader *bytes.Reader
	if body == nil {
		reader = bytes.NewReader(nil)
	} else {
		raw, err := json.Marshal(body)
		if err != nil {
			t.Fatalf("marshal request body: %v", err)
		}
		reader = bytes.NewReader(raw)
	}
	req := httptest.NewRequest(method, path, reader)
	req.Header.Set("Authorization", "Bearer test-token")
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	recorder := httptest.NewRecorder()
	handler.ServeHTTP(recorder, req)
	return recorder
}

func requireStatus(t *testing.T, recorder *httptest.ResponseRecorder, want int) []byte {
	t.Helper()
	if recorder.Code != want {
		t.Fatalf("status = %d, want %d; body = %s", recorder.Code, want, recorder.Body.String())
	}
	return recorder.Body.Bytes()
}

func requireErrorBody(t *testing.T, recorder *httptest.ResponseRecorder) {
	t.Helper()
	if recorder.Code < 400 {
		t.Fatalf("status = %d, want non-2xx; body = %s", recorder.Code, recorder.Body.String())
	}
	var body map[string]any
	if err := json.Unmarshal(recorder.Body.Bytes(), &body); err != nil {
		t.Fatalf("error response is not JSON: %v; body = %s", err, recorder.Body.String())
	}
	code, ok := body["error"].(string)
	if !ok || strings.TrimSpace(code) == "" {
		t.Fatalf("error response missing machine code: %s", recorder.Body.String())
	}
}

type summaryResponse struct {
	Count      int    `json:"count"`
	Generation string `json:"generation"`
}

type pushRequest struct {
	Generation string          `json:"generation"`
	Operations []pushOperation `json:"operations"`
}

type pushOperation struct {
	OpID        string `json:"opId"`
	ID          string `json:"id"`
	BaseVersion int    `json:"baseVersion"`
	Workout     any    `json:"workout"`
}

type pushResponse struct {
	Results []pushResult `json:"results"`
}

type pushResult struct {
	OpID    string          `json:"opId"`
	Status  string          `json:"status"`
	Version int             `json:"version"`
	Workout json.RawMessage `json:"workout"`
}

type pullResponse struct {
	Changes []pullChange `json:"changes"`
	Cursor  int64        `json:"cursor"`
	More    bool         `json:"more"`
}

type pullChange struct {
	ID      string          `json:"id"`
	Version int             `json:"version"`
	Workout json.RawMessage `json:"workout"`
}

func newContractHarness(t *testing.T) (*sql.DB, *http.ServeMux) {
	t.Helper()
	dbPath := filepath.Join(t.TempDir(), "sync-contract.db")
	db, err := sql.Open("sqlite3", dbPath)
	if err != nil {
		t.Fatalf("open sqlite: %v", err)
	}
	t.Cleanup(func() { _ = db.Close() })
	if err := syncapi.Migrate(db); err != nil {
		t.Fatalf("migrate: %v", err)
	}

	mux := http.NewServeMux()
	const accountID = "account-contract-1"
	syncapi.Register(mux, db, func(r *http.Request) string {
		if r.Header.Get("Authorization") == "Bearer test-token" {
			return accountID
		}
		return ""
	})
	return db, mux
}
