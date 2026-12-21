package store

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"net/url"
	"os"
	"path/filepath"
	"strings"
)

// Backup writes a consistent online SQLite snapshot to dest using VACUUM INTO.
// It refuses to overwrite dest unless overwrite is true and never writes over
// the live database files.
func Backup(ctx context.Context, db *sql.DB, dest string, overwrite bool) error {
	if strings.TrimSpace(dest) == "" {
		return fmt.Errorf("backup destination must not be empty")
	}
	absDest, err := filepath.Abs(dest)
	if err != nil {
		return fmt.Errorf("resolve backup destination: %w", err)
	}
	if active, err := activeDatabasePath(ctx, db); err == nil && active != "" {
		absActive, absErr := filepath.Abs(active)
		if absErr == nil {
			for _, live := range []string{absActive, absActive + "-wal", absActive + "-shm"} {
				if absDest == live {
					return fmt.Errorf("backup destination must not be the live database %q", dest)
				}
			}
		}
	}
	if info, err := os.Stat(absDest); err == nil {
		if info.IsDir() {
			return fmt.Errorf("backup destination %q is a directory", dest)
		}
		if !overwrite {
			return fmt.Errorf("backup destination %q already exists", dest)
		}
	} else if !errors.Is(err, os.ErrNotExist) {
		return fmt.Errorf("inspect backup destination: %w", err)
	}

	dir := filepath.Dir(absDest)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return fmt.Errorf("create backup directory: %w", err)
	}
	suffix, err := randomID("", 8)
	if err != nil {
		return err
	}
	tmp := filepath.Join(dir, "."+filepath.Base(absDest)+".tmp-"+suffix)
	defer os.Remove(tmp)

	quoted := strings.ReplaceAll(tmp, "'", "''")
	if strings.ContainsRune(tmp, '\x00') {
		return fmt.Errorf("backup destination contains NUL")
	}
	if _, err := db.ExecContext(ctx, "VACUUM INTO '"+quoted+"'"); err != nil {
		return fmt.Errorf("write sqlite snapshot: %w", err)
	}
	if err := os.Chmod(tmp, 0o600); err != nil {
		return fmt.Errorf("secure backup file: %w", err)
	}
	if err := validateSnapshot(ctx, tmp); err != nil {
		return err
	}
	if f, err := os.OpenFile(tmp, os.O_RDONLY, 0); err == nil {
		syncErr := f.Sync()
		closeErr := f.Close()
		if syncErr != nil {
			return fmt.Errorf("sync backup file: %w", syncErr)
		}
		if closeErr != nil {
			return fmt.Errorf("close backup file: %w", closeErr)
		}
	} else {
		return fmt.Errorf("open backup file: %w", err)
	}

	if overwrite {
		if err := os.Rename(tmp, absDest); err != nil {
			return fmt.Errorf("replace backup destination: %w", err)
		}
	} else {
		if err := os.Link(tmp, absDest); err != nil {
			if errors.Is(err, os.ErrExist) {
				return fmt.Errorf("backup destination %q already exists", dest)
			}
			return fmt.Errorf("publish backup file: %w", err)
		}
		if err := os.Remove(tmp); err != nil {
			return fmt.Errorf("remove temporary backup: %w", err)
		}
	}
	if dirFile, err := os.Open(dir); err == nil {
		_ = dirFile.Sync()
		_ = dirFile.Close()
	}
	return nil
}

func activeDatabasePath(ctx context.Context, db *sql.DB) (string, error) {
	rows, err := db.QueryContext(ctx, `PRAGMA database_list`)
	if err != nil {
		return "", err
	}
	defer rows.Close()
	for rows.Next() {
		var seq int
		var name, file string
		if err := rows.Scan(&seq, &name, &file); err != nil {
			return "", err
		}
		if name == "main" {
			return file, nil
		}
	}
	return "", rows.Err()
}

func validateSnapshot(ctx context.Context, path string) error {
	escaped := (&url.URL{Path: path}).EscapedPath()
	db, err := sql.Open("sqlite3", "file:"+escaped+"?mode=ro&_busy_timeout=5000")
	if err != nil {
		return fmt.Errorf("open backup snapshot: %w", err)
	}
	defer db.Close()
	var result string
	if err := db.QueryRowContext(ctx, `PRAGMA integrity_check`).Scan(&result); err != nil {
		return fmt.Errorf("check backup integrity: %w", err)
	}
	if !strings.EqualFold(result, "ok") {
		return fmt.Errorf("backup integrity check failed: %s", result)
	}
	return nil
}
