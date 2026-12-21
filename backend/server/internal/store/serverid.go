package store

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
)

// EnsureServerID returns the persistent random server identity, creating it
// atomically on first use.
func EnsureServerID(ctx context.Context, db *sql.DB) (string, error) {
	var id string
	err := db.QueryRowContext(ctx, `SELECT value FROM server_meta WHERE key = 'server_id'`).Scan(&id)
	if err == nil && id != "" {
		return id, nil
	}
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return "", fmt.Errorf("read server id: %w", err)
	}

	candidate, err := randomID("srv_", 16)
	if err != nil {
		return "", err
	}
	if _, err := db.ExecContext(ctx, `INSERT OR IGNORE INTO server_meta(key, value) VALUES ('server_id', ?)`, candidate); err != nil {
		return "", fmt.Errorf("store server id: %w", err)
	}
	if err := db.QueryRowContext(ctx, `SELECT value FROM server_meta WHERE key = 'server_id'`).Scan(&id); err != nil {
		return "", fmt.Errorf("read server id: %w", err)
	}
	if id == "" {
		return "", fmt.Errorf("server id is empty")
	}
	return id, nil
}
