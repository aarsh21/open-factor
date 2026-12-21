package store

import (
	"context"
	"database/sql"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestOpenSQLiteSettings(t *testing.T) {
	path := filepath.Join(t.TempDir(), "nested", "openfactor.db")
	db, err := Open(path)
	if err != nil {
		t.Fatalf("open: %v", err)
	}
	t.Cleanup(func() { _ = db.Close() })

	if got := db.Stats().MaxOpenConnections; got != 1 {
		t.Fatalf("MaxOpenConnections = %d, want 1", got)
	}
	var journal string
	if err := db.QueryRow(`PRAGMA journal_mode`).Scan(&journal); err != nil {
		t.Fatal(err)
	}
	if journal != "wal" {
		t.Fatalf("journal_mode = %q, want wal", journal)
	}
	var synchronous, busyTimeout, cacheSize, foreignKeys int
	if err := db.QueryRow(`PRAGMA synchronous`).Scan(&synchronous); err != nil {
		t.Fatal(err)
	}
	if err := db.QueryRow(`PRAGMA busy_timeout`).Scan(&busyTimeout); err != nil {
		t.Fatal(err)
	}
	if err := db.QueryRow(`PRAGMA cache_size`).Scan(&cacheSize); err != nil {
		t.Fatal(err)
	}
	if err := db.QueryRow(`PRAGMA foreign_keys`).Scan(&foreignKeys); err != nil {
		t.Fatal(err)
	}
	if synchronous != 2 {
		t.Fatalf("synchronous = %d, want 2 (FULL)", synchronous)
	}
	if busyTimeout != BusyTimeoutMS {
		t.Fatalf("busy_timeout = %d, want %d", busyTimeout, BusyTimeoutMS)
	}
	if cacheSize != CacheSizeKiB {
		t.Fatalf("cache_size = %d, want %d", cacheSize, CacheSizeKiB)
	}
	if foreignKeys != 1 {
		t.Fatalf("foreign_keys = %d, want 1", foreignKeys)
	}
	info, err := os.Stat(path)
	if err != nil {
		t.Fatal(err)
	}
	if perm := info.Mode().Perm(); perm != 0o600 {
		t.Fatalf("database mode = %o, want 600", perm)
	}
}

func TestConfigureRestoresFullSynchronous(t *testing.T) {
	path := filepath.Join(t.TempDir(), "test.db")
	db, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	ctx := context.Background()
	if _, err := db.ExecContext(ctx, `PRAGMA synchronous = NORMAL`); err != nil {
		t.Fatal(err)
	}
	if err := Configure(ctx, db); err != nil {
		t.Fatalf("configure: %v", err)
	}
	var synchronous int
	if err := db.QueryRowContext(ctx, `PRAGMA synchronous`).Scan(&synchronous); err != nil {
		t.Fatal(err)
	}
	if synchronous != 2 {
		t.Fatalf("synchronous = %d, want 2", synchronous)
	}
}

func TestMigrateAndServerIDPersist(t *testing.T) {
	ctx := context.Background()
	path := filepath.Join(t.TempDir(), "test.db")
	db, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	if err := Migrate(ctx, db); err != nil {
		t.Fatalf("migrate: %v", err)
	}
	if err := Migrate(ctx, db); err != nil {
		t.Fatalf("second migrate: %v", err)
	}
	id1, err := EnsureServerID(ctx, db)
	if err != nil {
		t.Fatal(err)
	}
	id2, err := EnsureServerID(ctx, db)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(id1, "srv_") || id1 != id2 {
		t.Fatalf("server ids = %q, %q", id1, id2)
	}
	if err := db.Close(); err != nil {
		t.Fatal(err)
	}

	db2, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer db2.Close()
	if err := Migrate(ctx, db2); err != nil {
		t.Fatal(err)
	}
	id3, err := EnsureServerID(ctx, db2)
	if err != nil {
		t.Fatal(err)
	}
	if id3 != id1 {
		t.Fatalf("server id changed across restart: %q -> %q", id1, id3)
	}
}

func TestBackupIsConsistentOnlineAndSafe(t *testing.T) {
	ctx := context.Background()
	dir := t.TempDir()
	path := filepath.Join(dir, "live.db")
	db, err := Open(path)
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	if err := Migrate(ctx, db); err != nil {
		t.Fatal(err)
	}
	if _, err := db.ExecContext(ctx, `INSERT INTO accounts(id, username, password_hash, created_at, updated_at) VALUES ('acc_1', 'alice', '$argon2id$fake', 1, 1)`); err != nil {
		t.Fatal(err)
	}

	destDir := filepath.Join(dir, "backups")
	dest := filepath.Join(destDir, "snapshot.db")
	if err := Backup(ctx, db, dest, false); err != nil {
		t.Fatalf("backup: %v", err)
	}
	info, err := os.Stat(dest)
	if err != nil {
		t.Fatal(err)
	}
	if perm := info.Mode().Perm(); perm != 0o600 {
		t.Fatalf("backup mode = %o, want 600", perm)
	}
	assertBackupUser(t, dest, "alice")
	if _, err := db.ExecContext(ctx, `INSERT INTO accounts(id, username, password_hash, created_at, updated_at) VALUES ('acc_2', 'bob', '$argon2id$fake', 2, 2)`); err != nil {
		t.Fatal(err)
	}
	if err := Backup(ctx, db, dest, false); err == nil {
		t.Fatal("backup overwrote existing destination without force")
	}
	if err := Backup(ctx, db, dest, true); err != nil {
		t.Fatalf("forced backup: %v", err)
	}
	assertBackupUser(t, dest, "alice")
	assertBackupUser(t, dest, "bob")

	// Quoted destination names must be escaped safely.
	quoted := filepath.Join(destDir, "it's a backup.db")
	if err := Backup(ctx, db, quoted, false); err != nil {
		t.Fatalf("quoted destination backup: %v", err)
	}
	assertBackupUser(t, quoted, "bob")

	if err := Backup(ctx, db, path, false); err == nil {
		t.Fatal("backup accepted the live database path")
	}
	if err := Backup(ctx, db, path+"-wal", false); err == nil {
		t.Fatal("backup accepted the live WAL path")
	}
	entries, err := os.ReadDir(destDir)
	if err != nil {
		t.Fatal(err)
	}
	for _, entry := range entries {
		if strings.Contains(entry.Name(), ".tmp-") {
			t.Fatalf("temporary backup left behind: %s", entry.Name())
		}
	}
}

func assertBackupUser(t *testing.T, path, username string) {
	t.Helper()
	escaped := (&url.URL{Path: path}).EscapedPath()
	db, err := sql.Open("sqlite3", "file:"+escaped+"?mode=ro")
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	var count int
	if err := db.QueryRow(`SELECT COUNT(*) FROM accounts WHERE username = ?`, username).Scan(&count); err != nil {
		t.Fatalf("query backup %s: %v", path, err)
	}
	if count != 1 {
		t.Fatalf("backup %s missing user %s (count=%d)", path, username, count)
	}
	var integrity string
	if err := db.QueryRow(`PRAGMA integrity_check`).Scan(&integrity); err != nil || integrity != "ok" {
		t.Fatalf("backup integrity = %q, %v", integrity, err)
	}
}
