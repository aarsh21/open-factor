package httpapi_test

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
	"github.com/aarsh21/open-factor/backend/server/internal/httpapi"
	"github.com/aarsh21/open-factor/backend/server/internal/logging"
	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
	"github.com/aarsh21/open-factor/backend/server/internal/store"
	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
)

var testArgonParams = auth.Params{
	Memory:      1024,
	Iterations:  1,
	Parallelism: 1,
	SaltLength:  16,
	KeyLength:   32,
}

type testEnv struct {
	db     *sql.DB
	auth   *auth.Service
	server *httpapi.Server
	logs   *bytes.Buffer
}

func newTestEnv(t *testing.T, mutateAuth func(*auth.Options), mutateHTTP func(*httpapi.Options)) *testEnv {
	t.Helper()
	ctx := context.Background()
	db, err := store.Open(filepath.Join(t.TempDir(), "test.db"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = db.Close() })
	if err := store.Migrate(ctx, db); err != nil {
		t.Fatal(err)
	}
	if err := syncapi.Migrate(db); err != nil {
		t.Fatal(err)
	}
	if err := store.Configure(ctx, db); err != nil {
		t.Fatal(err)
	}
	serverID, err := store.EnsureServerID(ctx, db)
	if err != nil {
		t.Fatal(err)
	}
	logs := &bytes.Buffer{}
	logger, err := logging.New(logs, logging.Options{Format: "json", Level: slog.LevelDebug})
	if err != nil {
		t.Fatal(err)
	}
	authOpts := auth.Options{
		Params:           testArgonParams,
		LoginIPLimiter:   ratelimit.New(100000, 100000, time.Minute, 100),
		LoginUserLimiter: ratelimit.New(100000, 100000, time.Minute, 100),
		Logger:           logger,
	}
	if mutateAuth != nil {
		mutateAuth(&authOpts)
	}
	authService, err := auth.NewService(db, authOpts)
	if err != nil {
		t.Fatal(err)
	}
	httpOpts := httpapi.Options{
		DB:       db,
		Auth:     authService,
		ServerID: serverID,
		Logger:   logger,
	}
	if mutateHTTP != nil {
		mutateHTTP(&httpOpts)
	}
	handler, err := httpapi.New(httpOpts)
	if err != nil {
		t.Fatal(err)
	}
	return &testEnv{db: db, auth: authService, server: handler, logs: logs}
}

func (e *testEnv) addAccount(t *testing.T, username, password string) string {
	t.Helper()
	id, err := e.auth.AddAccount(context.Background(), username, password)
	if err != nil {
		t.Fatalf("add account %s: %v", username, err)
	}
	return id
}

func doRequest(t *testing.T, handler http.Handler, method, target, body, token string) *httptest.ResponseRecorder {
	t.Helper()
	var reader io.Reader
	if body != "" {
		reader = strings.NewReader(body)
	}
	req := httptest.NewRequest(method, target, reader)
	if body != "" {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	rec := httptest.NewRecorder()
	handler.ServeHTTP(rec, req)
	return rec
}

func decodeError(t *testing.T, rec *httptest.ResponseRecorder, status int, code string) {
	t.Helper()
	if rec.Code != status {
		t.Fatalf("status = %d, want %d; body=%s", rec.Code, status, rec.Body.String())
	}
	if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "application/json") {
		t.Fatalf("Content-Type = %q, want application/json", ct)
	}
	var body map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil {
		t.Fatalf("error body is not JSON: %v; body=%s", err, rec.Body.String())
	}
	if len(body) != 1 || body["error"] != code {
		t.Fatalf("error body = %#v, want error=%q", body, code)
	}
}

func login(t *testing.T, env *testEnv, username, password, device string) map[string]string {
	t.Helper()
	payload, _ := json.Marshal(map[string]string{
		"username": username,
		"password": password,
		"device":   device,
	})
	rec := doRequest(t, env.server, http.MethodPost, "/v1/sessions", string(payload), "")
	if rec.Code != http.StatusOK {
		t.Fatalf("login status = %d body=%s", rec.Code, rec.Body.String())
	}
	var result map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &result); err != nil {
		t.Fatal(err)
	}
	return result
}

func parseLogLines(t *testing.T, raw string) []map[string]any {
	t.Helper()
	var records []map[string]any
	for _, line := range strings.Split(strings.TrimSpace(raw), "\n") {
		if strings.TrimSpace(line) == "" {
			continue
		}
		var record map[string]any
		if err := json.Unmarshal([]byte(line), &record); err != nil {
			t.Fatalf("invalid log line %q: %v", line, err)
		}
		records = append(records, record)
	}
	return records
}
