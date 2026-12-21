package syncapi

import (
	"context"
	"crypto/rand"
	"database/sql"
	"encoding/hex"
	"errors"
	"fmt"
)

const generationMetaKey = "generation"

type queryer interface {
	ExecContext(context.Context, string, ...any) (sql.Result, error)
	QueryContext(context.Context, string, ...any) (*sql.Rows, error)
	QueryRowContext(context.Context, string, ...any) *sql.Row
}

// Migrate creates the sync schema and initializes the persistent server generation.
// It is safe to call repeatedly and configures SQLite for WAL with one connection.
func Migrate(db *sql.DB) error {
	if db == nil {
		return errors.New("syncapi: nil database")
	}
	db.SetMaxOpenConns(1)
	db.SetMaxIdleConns(1)

	if err := configureSQLite(db); err != nil {
		return err
	}

	tx, err := db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()

	statements := []string{
		`CREATE TABLE IF NOT EXISTS sync_meta (
			key TEXT PRIMARY KEY,
			value TEXT NOT NULL
		)`,
		`CREATE TABLE IF NOT EXISTS sync_accounts (
			account_id TEXT PRIMARY KEY,
			last_pos INTEGER NOT NULL DEFAULT 0
		)`,
		`CREATE TABLE IF NOT EXISTS sync_records (
			account_id TEXT NOT NULL,
			workout_id TEXT NOT NULL,
			version INTEGER NOT NULL CHECK (version >= 1),
			workout TEXT,
			change_pos INTEGER NOT NULL,
			PRIMARY KEY (account_id, workout_id)
		)`,
		`CREATE UNIQUE INDEX IF NOT EXISTS sync_records_account_pos
			ON sync_records (account_id, change_pos)`,
		`CREATE TABLE IF NOT EXISTS sync_receipts (
			account_id TEXT NOT NULL,
			op_id TEXT NOT NULL,
			fingerprint TEXT NOT NULL,
			is_conflict INTEGER NOT NULL CHECK (is_conflict IN (0, 1)),
			version INTEGER NOT NULL,
			workout TEXT,
			PRIMARY KEY (account_id, op_id)
		)`,
	}
	for _, stmt := range statements {
		if _, err := tx.Exec(stmt); err != nil {
			return err
		}
	}

	generation, err := newGeneration()
	if err != nil {
		return err
	}
	if _, err := tx.Exec(
		`INSERT OR IGNORE INTO sync_meta (key, value) VALUES (?, ?)`,
		generationMetaKey, generation,
	); err != nil {
		return err
	}
	return tx.Commit()
}

// ResetGeneration replaces the persistent sync generation. Existing records and
// receipts stay intact; clients holding the old generation must reconcile first.
func ResetGeneration(db *sql.DB) error {
	if db == nil {
		return errors.New("syncapi: nil database")
	}
	if err := Migrate(db); err != nil {
		return err
	}
	generation, err := newGeneration()
	if err != nil {
		return err
	}
	_, err = db.Exec(
		`INSERT INTO sync_meta (key, value) VALUES (?, ?)
		 ON CONFLICT(key) DO UPDATE SET value = excluded.value`,
		generationMetaKey, generation,
	)
	return err
}

func configureSQLite(db *sql.DB) error {
	if _, err := db.Exec(`PRAGMA busy_timeout = 5000`); err != nil {
		return err
	}
	if _, err := db.Exec(`PRAGMA synchronous = FULL`); err != nil {
		return err
	}
	if _, err := db.Exec(`PRAGMA foreign_keys = ON`); err != nil {
		return err
	}
	var mode string
	if err := db.QueryRow(`PRAGMA journal_mode = WAL`).Scan(&mode); err != nil {
		return err
	}
	if mode != "wal" && mode != "memory" {
		return fmt.Errorf("syncapi: could not enable WAL (journal_mode=%s)", mode)
	}
	return nil
}

func newGeneration() (string, error) {
	var bytes [16]byte
	if _, err := rand.Read(bytes[:]); err != nil {
		return "", err
	}
	return hex.EncodeToString(bytes[:]), nil
}

func readGeneration(ctx context.Context, q queryer) (string, error) {
	var generation string
	err := q.QueryRowContext(ctx, `SELECT value FROM sync_meta WHERE key = ?`, generationMetaKey).Scan(&generation)
	return generation, err
}
