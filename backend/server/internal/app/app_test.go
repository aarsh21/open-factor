package app

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
	"github.com/aarsh21/open-factor/backend/server/internal/store"
)

func envGetter(env map[string]string) func(string) string {
	return func(key string) string { return env[key] }
}

func TestUserCLIProvisioningAndPasswordChange(t *testing.T) {
	ctx := context.Background()
	dbPath := filepath.Join(t.TempDir(), "server.db")
	env := map[string]string{"OF_DB": dbPath}
	getenv := envGetter(env)

	var stdout, stderr bytes.Buffer
	code := Run(ctx, []string{"user", "add", "alice"}, strings.NewReader("initial-secret\n"), &stdout, &stderr, getenv)
	if code != 0 {
		t.Fatalf("user add code=%d stderr=%q", code, stderr.String())
	}
	if !strings.Contains(stdout.String(), "account added: alice") || stderr.Len() != 0 {
		t.Fatalf("user add output stdout=%q stderr=%q", stdout.String(), stderr.String())
	}

	stdout.Reset()
	stderr.Reset()
	code = Run(ctx, []string{"user", "add", "alice"}, strings.NewReader("another-secret\n"), &stdout, &stderr, getenv)
	if code != 1 || !strings.Contains(stderr.String(), "already exists") {
		t.Fatalf("duplicate add code=%d stderr=%q", code, stderr.String())
	}

	stdout.Reset()
	stderr.Reset()
	code = Run(ctx, []string{"user", "add", "bad name"}, strings.NewReader("secret\n"), &stdout, &stderr, getenv)
	if code != 1 || !strings.Contains(stderr.String(), "username") {
		t.Fatalf("invalid username code=%d stderr=%q", code, stderr.String())
	}

	stdout.Reset()
	stderr.Reset()
	code = Run(ctx, []string{"user", "add", "bob"}, strings.NewReader("\n"), &stdout, &stderr, getenv)
	if code != 1 || !strings.Contains(stderr.String(), "password") {
		t.Fatalf("empty password code=%d stderr=%q", code, stderr.String())
	}

	// Insert a session directly so the password change can be shown to revoke it.
	db, err := sql.Open("sqlite3", dbPath)
	if err != nil {
		t.Fatal(err)
	}
	var accountID, oldHash string
	if err := db.QueryRow(`SELECT id, password_hash FROM accounts WHERE username = 'alice'`).Scan(&accountID, &oldHash); err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(oldHash, "$argon2id$") {
		t.Fatalf("stored hash = %q", oldHash)
	}
	if _, err := db.Exec(`INSERT INTO sessions(id, account_id, token_hash, device, created_at, expires_at) VALUES ('ses_old', ?, 'deadbeef', 'Phone', 1, 9999999999999)`, accountID); err != nil {
		t.Fatal(err)
	}
	if err := db.Close(); err != nil {
		t.Fatal(err)
	}

	stdout.Reset()
	stderr.Reset()
	code = Run(ctx, []string{"user", "passwd", "alice"}, strings.NewReader("changed-secret\n"), &stdout, &stderr, getenv)
	if code != 0 || !strings.Contains(stdout.String(), "sessions revoked") {
		t.Fatalf("user passwd code=%d stdout=%q stderr=%q", code, stdout.String(), stderr.String())
	}
	db, err = sql.Open("sqlite3", dbPath)
	if err != nil {
		t.Fatal(err)
	}
	var newHash string
	var sessionCount int
	if err := db.QueryRow(`SELECT password_hash FROM accounts WHERE id = ?`, accountID).Scan(&newHash); err != nil {
		t.Fatal(err)
	}
	if err := db.QueryRow(`SELECT COUNT(*) FROM sessions WHERE account_id = ?`, accountID).Scan(&sessionCount); err != nil {
		t.Fatal(err)
	}
	db.Close()
	if newHash == oldHash || !strings.HasPrefix(newHash, "$argon2id$") {
		t.Fatalf("password hash not updated: old=%q new=%q", oldHash, newHash)
	}
	if sessionCount != 0 {
		t.Fatalf("sessions remain after password change: %d", sessionCount)
	}
	ok, err := auth.VerifyPassword(ctx, nil, newHash, "changed-secret")
	if err != nil || !ok {
		t.Fatalf("new password verification = %v, %v", ok, err)
	}

	stdout.Reset()
	stderr.Reset()
	code = Run(ctx, []string{"user", "passwd", "missing"}, strings.NewReader("whatever\n"), &stdout, &stderr, getenv)
	if code != 1 || !strings.Contains(stderr.String(), "does not exist") {
		t.Fatalf("missing passwd code=%d stderr=%q", code, stderr.String())
	}
}

func TestBackupCLI(t *testing.T) {
	ctx := context.Background()
	dir := t.TempDir()
	dbPath := filepath.Join(dir, "server.db")
	getenv := envGetter(map[string]string{"OF_DB": dbPath})
	var stdout, stderr bytes.Buffer
	if code := Run(ctx, []string{"user", "add", "alice"}, strings.NewReader("secret\n"), &stdout, &stderr, getenv); code != 0 {
		t.Fatalf("provision db code=%d stderr=%q", code, stderr.String())
	}
	dest := filepath.Join(dir, "backups", "backup.db")
	stdout.Reset()
	stderr.Reset()
	if code := Run(ctx, []string{"backup", dest}, nil, &stdout, &stderr, getenv); code != 0 {
		t.Fatalf("backup code=%d stderr=%q", code, stderr.String())
	}
	db, err := sql.Open("sqlite3", dest)
	if err != nil {
		t.Fatal(err)
	}
	var count int
	if err := db.QueryRow(`SELECT COUNT(*) FROM accounts`).Scan(&count); err != nil {
		t.Fatal(err)
	}
	db.Close()
	if count != 1 {
		t.Fatalf("backup accounts count = %d", count)
	}

	stdout.Reset()
	stderr.Reset()
	if code := Run(ctx, []string{"backup", dest}, nil, &stdout, &stderr, getenv); code != 1 || !strings.Contains(stderr.String(), "already exists") {
		t.Fatalf("existing backup code=%d stderr=%q", code, stderr.String())
	}
	stdout.Reset()
	stderr.Reset()
	if code := Run(ctx, []string{"backup", "-force", dest}, nil, &stdout, &stderr, getenv); code != 0 {
		t.Fatalf("forced backup code=%d stderr=%q", code, stderr.String())
	}
	stdout.Reset()
	stderr.Reset()
	if code := Run(ctx, []string{"backup", "-db", filepath.Join(dir, "missing.db"), dest}, nil, &stdout, &stderr, getenv); code != 1 || !strings.Contains(stderr.String(), "does not exist") {
		t.Fatalf("missing db backup code=%d stderr=%q", code, stderr.String())
	}
}

func TestResetGenerationCLI(t *testing.T) {
	ctx := context.Background()
	dbPath := filepath.Join(t.TempDir(), "server.db")
	getenv := envGetter(map[string]string{"OF_DB": dbPath})
	var stdout, stderr bytes.Buffer
	if code := Run(ctx, []string{"user", "add", "alice"}, strings.NewReader("secret\n"), &stdout, &stderr, getenv); code != 0 {
		t.Fatalf("provision db code=%d stderr=%q", code, stderr.String())
	}
	readState := func() (generation, serverID string, synchronous int) {
		db, err := store.Open(dbPath)
		if err != nil {
			t.Fatal(err)
		}
		defer db.Close()
		if err := db.QueryRow(`SELECT value FROM sync_meta WHERE key = 'generation'`).Scan(&generation); err != nil {
			t.Fatal(err)
		}
		if err := db.QueryRow(`SELECT value FROM server_meta WHERE key = 'server_id'`).Scan(&serverID); err != nil {
			t.Fatal(err)
		}
		if err := db.QueryRow(`PRAGMA synchronous`).Scan(&synchronous); err != nil {
			t.Fatal(err)
		}
		return generation, serverID, synchronous
	}
	beforeGen, beforeID, _ := readState()
	stdout.Reset()
	stderr.Reset()
	if code := Run(ctx, []string{"reset-generation"}, nil, &stdout, &stderr, getenv); code != 0 {
		t.Fatalf("reset-generation code=%d stderr=%q", code, stderr.String())
	}
	afterGen, afterID, synchronous := readState()
	if afterGen == beforeGen || afterGen == "" {
		t.Fatalf("generation did not change: %q -> %q", beforeGen, afterGen)
	}
	if afterID != beforeID {
		t.Fatalf("server id changed: %q -> %q", beforeID, afterID)
	}
	if synchronous != 2 {
		t.Fatalf("synchronous after reset = %d, want 2 (FULL)", synchronous)
	}
}

func TestHealthcheckCLIAndURL(t *testing.T) {
	if got, err := readinessURL(":8080"); err != nil || got != "http://127.0.0.1:8080/readyz" {
		t.Fatalf("readinessURL(:8080) = %q, %v", got, err)
	}
	if got, err := readinessURL("0.0.0.0:9000"); err != nil || got != "http://127.0.0.1:9000/readyz" {
		t.Fatalf("readinessURL(0.0.0.0:9000) = %q, %v", got, err)
	}
	if _, err := readinessURL("bad"); err == nil {
		t.Fatal("bad address accepted")
	}

	ts := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/readyz" {
			w.WriteHeader(http.StatusOK)
			return
		}
		w.WriteHeader(http.StatusServiceUnavailable)
	}))
	defer ts.Close()
	var stdout, stderr bytes.Buffer
	ctx := context.Background()
	if code := Run(ctx, []string{"healthcheck", "-url", ts.URL + "/readyz"}, nil, &stdout, &stderr, nil); code != 0 || stdout.Len() != 0 || stderr.Len() != 0 {
		t.Fatalf("healthcheck ok code=%d stdout=%q stderr=%q", code, stdout.String(), stderr.String())
	}
	stderr.Reset()
	if code := Run(ctx, []string{"healthcheck", "-url", ts.URL + "/fail"}, nil, &stdout, &stderr, nil); code != 1 || !strings.Contains(stderr.String(), "503") {
		t.Fatalf("healthcheck fail code=%d stderr=%q", code, stderr.String())
	}
}

type syncBuffer struct {
	mu  sync.Mutex
	buf bytes.Buffer
}

func (b *syncBuffer) Write(p []byte) (int, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.Write(p)
}

func (b *syncBuffer) String() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	return b.buf.String()
}

func TestServeGracefulShutdownAndJSONLogs(t *testing.T) {
	dir := t.TempDir()
	dbPath := filepath.Join(dir, "server.db")
	env := map[string]string{
		"OF_ADDR":       "127.0.0.1:0",
		"OF_DB":         dbPath,
		"OF_LOG_FORMAT": "json",
		"OF_LOG_LEVEL":  "info",
	}
	logs := &syncBuffer{}
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	done := make(chan int, 1)
	go func() {
		done <- Run(ctx, []string{"serve"}, nil, io.Discard, logs, envGetter(env))
	}()

	var addr string
	deadline := time.Now().Add(5 * time.Second)
	for time.Now().Before(deadline) {
		for _, line := range strings.Split(logs.String(), "\n") {
			if strings.TrimSpace(line) == "" {
				continue
			}
			var record map[string]any
			if err := json.Unmarshal([]byte(line), &record); err == nil && record["msg"] == "listening" {
				if value, ok := record["addr"].(string); ok {
					addr = value
				}
			}
		}
		if addr != "" {
			break
		}
		time.Sleep(10 * time.Millisecond)
	}
	if addr == "" {
		cancel()
		select {
		case <-done:
		case <-time.After(2 * time.Second):
		}
		t.Fatalf("server did not log listening address: %s", logs.String())
	}

	client := &http.Client{Timeout: time.Second}
	resp, err := client.Get("http://" + addr + "/healthz")
	if err != nil {
		t.Fatalf("health request: %v\nlogs: %s", err, logs.String())
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("health status = %d", resp.StatusCode)
	}
	infoResp, err := client.Get("http://" + addr + "/v1/info")
	if err != nil {
		t.Fatal(err)
	}
	var info map[string]any
	if err := json.NewDecoder(infoResp.Body).Decode(&info); err != nil {
		t.Fatal(err)
	}
	infoResp.Body.Close()
	if infoResp.StatusCode != http.StatusOK || info["version"] != float64(1) {
		t.Fatalf("info status=%d body=%#v", infoResp.StatusCode, info)
	}

	cancel()
	select {
	case code := <-done:
		if code != 0 {
			t.Fatalf("serve exit code = %d logs=%s", code, logs.String())
		}
	case <-time.After(5 * time.Second):
		t.Fatal("serve did not shut down promptly")
	}
	raw := logs.String()
	if !strings.Contains(raw, `"msg":"shutting down"`) || !strings.Contains(raw, `"msg":"stopped"`) {
		t.Fatalf("missing shutdown logs: %s", raw)
	}
	if strings.Contains(raw, "/healthz") {
		t.Fatalf("health request was logged: %s", raw)
	}
	if _, err := os.Stat(dbPath); err != nil {
		t.Fatalf("database not created: %v", err)
	}
}

func TestCLIValidation(t *testing.T) {
	var stdout, stderr bytes.Buffer
	if code := Run(context.Background(), []string{"nope"}, nil, &stdout, &stderr, nil); code != 2 {
		t.Fatalf("unknown command code = %d, want 2", code)
	}
	stdout.Reset()
	stderr.Reset()
	if code := Run(context.Background(), []string{"serve", "-addr", "bad"}, nil, &stdout, &stderr, nil); code != 2 {
		t.Fatalf("bad address code = %d, want 2", code)
	}
	stdout.Reset()
	stderr.Reset()
	env := map[string]string{"OF_LOG_FORMAT": "xml"}
	if code := Run(context.Background(), []string{"serve"}, nil, &stdout, &stderr, envGetter(env)); code != 2 {
		t.Fatalf("bad log format code = %d, want 2", code)
	}
	stdout.Reset()
	stderr.Reset()
	env = map[string]string{"OF_LOG_LEVEL": "loud"}
	if code := Run(context.Background(), []string{"serve"}, nil, &stdout, &stderr, envGetter(env)); code != 2 {
		t.Fatalf("bad log level code = %d, want 2", code)
	}
}
