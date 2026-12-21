// Package store opens the single SQLite database and owns its server schema,
// server identity and online backup.
package store

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	_ "github.com/mattn/go-sqlite3"
)

const (
	// BusyTimeoutMS is how long a statement waits for another process (for
	// example an operator CLI command) to release the SQLite write lock.
	BusyTimeoutMS = 5000
	// CacheSizeKiB bounds the page cache in KiB (negative means KiB).
	CacheSizeKiB = -2000
)

// Open opens the database with one connection, WAL and full durability.
// Paths other than ":memory:" and SQLite file URIs have their parent created.
func Open(path string) (*sql.DB, error) {
	if strings.TrimSpace(path) == "" {
		return nil, fmt.Errorf("database path must not be empty")
	}
	dsn, err := dsnFor(path)
	if err != nil {
		return nil, err
	}

	db, err := sql.Open("sqlite3", dsn)
	if err != nil {
		return nil, fmt.Errorf("open sqlite database: %w", err)
	}
	db.SetMaxOpenConns(1)
	db.SetMaxIdleConns(1)
	db.SetConnMaxLifetime(0)
	db.SetConnMaxIdleTime(0)

	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	if err := db.PingContext(ctx); err != nil {
		db.Close()
		return nil, fmt.Errorf("ping sqlite database: %w", err)
	}
	if err := Configure(ctx, db); err != nil {
		db.Close()
		return nil, err
	}
	return db, nil
}

// Configure enforces the required connection settings (WAL, FULL sync,
// bounded cache, busy timeout, foreign keys) after any other schema migration.
func Configure(ctx context.Context, db *sql.DB) error {
	pragmas := []string{
		fmt.Sprintf("PRAGMA busy_timeout = %d", BusyTimeoutMS),
		"PRAGMA journal_mode = WAL",
		"PRAGMA synchronous = FULL",
		fmt.Sprintf("PRAGMA cache_size = %d", CacheSizeKiB),
		"PRAGMA foreign_keys = ON",
	}
	for _, stmt := range pragmas {
		if _, err := db.ExecContext(ctx, stmt); err != nil {
			return fmt.Errorf("%s: %w", stmt, err)
		}
	}
	var mode string
	if err := db.QueryRowContext(ctx, `PRAGMA journal_mode`).Scan(&mode); err != nil {
		return fmt.Errorf("read journal mode: %w", err)
	}
	if mode != "wal" && mode != "memory" {
		return fmt.Errorf("could not enable WAL (journal_mode=%s)", mode)
	}
	return nil
}

func dsnFor(path string) (string, error) {
	params := url.Values{}
	params.Set("_journal_mode", "WAL")
	params.Set("_synchronous", "FULL")
	params.Set("_cache_size", strconv.Itoa(CacheSizeKiB))
	params.Set("_busy_timeout", strconv.Itoa(BusyTimeoutMS))
	params.Set("_foreign_keys", "on")
	params.Set("_txlock", "immediate")
	encoded := params.Encode()

	if path == ":memory:" {
		return "file::memory:?" + encoded, nil
	}
	if strings.HasPrefix(path, "file:") {
		if strings.Contains(path, "?") {
			return path + "&" + encoded, nil
		}
		return path + "?" + encoded, nil
	}

	abs, err := filepath.Abs(path)
	if err != nil {
		return "", fmt.Errorf("resolve database path: %w", err)
	}
	dir := filepath.Dir(abs)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", fmt.Errorf("create database directory: %w", err)
	}
	file, err := os.Stat(abs)
	if errors.Is(err, os.ErrNotExist) {
		f, createErr := os.OpenFile(abs, os.O_RDWR|os.O_CREATE, 0o600)
		if createErr != nil {
			return "", fmt.Errorf("create database file: %w", createErr)
		}
		if closeErr := f.Close(); closeErr != nil {
			return "", fmt.Errorf("close database file: %w", closeErr)
		}
		if chmodErr := os.Chmod(abs, 0o600); chmodErr != nil {
			return "", fmt.Errorf("secure database file: %w", chmodErr)
		}
	} else if err != nil {
		return "", fmt.Errorf("inspect database file: %w", err)
	} else if file.IsDir() {
		return "", fmt.Errorf("database path %q is a directory", path)
	}
	escaped := (&url.URL{Path: abs}).EscapedPath()
	return "file:" + escaped + "?" + encoded, nil
}
