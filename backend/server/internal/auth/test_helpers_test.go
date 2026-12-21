package auth

import (
	"context"
	"database/sql"
	"io"
	"log/slog"
	"path/filepath"
	"testing"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
	"github.com/aarsh21/open-factor/backend/server/internal/store"
)

func openTestDB(t *testing.T) *sql.DB {
	t.Helper()
	db, err := store.Open(filepath.Join(t.TempDir(), "test.db"))
	if err != nil {
		t.Fatalf("open db: %v", err)
	}
	t.Cleanup(func() { _ = db.Close() })
	if err := store.Migrate(context.Background(), db); err != nil {
		t.Fatalf("migrate: %v", err)
	}
	return db
}

func newTestService(t *testing.T, db *sql.DB, mutate func(*Options)) *Service {
	t.Helper()
	opts := Options{
		Params:                fastParams,
		LoginIPLimiter:        ratelimit.New(100000, 100000, time.Minute, 100),
		LoginUserLimiter:      ratelimit.New(100000, 100000, time.Minute, 100),
		Logger:                slog.New(slog.NewTextHandler(io.Discard, nil)),
		MaxSessionsPerAccount: 100,
	}
	if mutate != nil {
		mutate(&opts)
	}
	svc, err := NewService(db, opts)
	if err != nil {
		t.Fatalf("new service: %v", err)
	}
	return svc
}
