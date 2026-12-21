package app

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"strings"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
	"github.com/aarsh21/open-factor/backend/server/internal/config"
	"github.com/aarsh21/open-factor/backend/server/internal/store"
	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
)

func runUser(ctx context.Context, args []string, stdin io.Reader, stdout, stderr io.Writer, getenv func(string) string) (int, error) {
	if len(args) == 0 {
		fmt.Fprintln(stderr, "Usage: openfactor user <add|passwd> [flags] USERNAME")
		return 2, fmt.Errorf("missing user subcommand")
	}
	subcommand := args[0]
	rest := args[1:]
	if subcommand != "add" && subcommand != "passwd" {
		return 2, fmt.Errorf("unknown user subcommand %q", subcommand)
	}
	cfg := config.FromEnv(getenv)
	fs := flag.NewFlagSet("user "+subcommand, flag.ContinueOnError)
	fs.SetOutput(stderr)
	fs.StringVar(&cfg.DBPath, "db", cfg.DBPath, "SQLite database path (default ./data/openfactor.db)")
	fs.Usage = func() {
		fmt.Fprintf(stderr, "Usage: openfactor user %s [flags] USERNAME\n", subcommand)
		fs.PrintDefaults()
	}
	if err := fs.Parse(rest); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return 0, nil
		}
		return 2, err
	}
	if fs.NArg() != 1 {
		return 2, fmt.Errorf("usage: openfactor user %s [flags] USERNAME", subcommand)
	}
	username := fs.Arg(0)
	if err := auth.ValidateUsername(username); err != nil {
		return 1, err
	}

	prompt := "Password: "
	if subcommand == "passwd" {
		prompt = "New password: "
	}
	password, err := readPassword(stdin, stderr, prompt, true)
	if err != nil {
		return 1, err
	}
	if err := auth.ValidatePassword(password); err != nil {
		return 1, err
	}

	db, err := prepareDatabase(ctx, cfg.DBPath)
	if err != nil {
		return 1, err
	}
	defer db.Close()
	service, err := auth.NewService(db, auth.Options{})
	if err != nil {
		return 1, err
	}
	if subcommand == "add" {
		if _, err := service.AddAccount(ctx, username, password); err != nil {
			return 1, err
		}
		fmt.Fprintf(stdout, "account added: %s\n", username)
		return 0, nil
	}
	if err := service.SetPassword(ctx, username, password); err != nil {
		return 1, err
	}
	fmt.Fprintf(stdout, "password updated for %s; sessions revoked\n", username)
	return 0, nil
}

func runBackup(ctx context.Context, args []string, stdout, stderr io.Writer, getenv func(string) string) (int, error) {
	cfg := config.FromEnv(getenv)
	fs := flag.NewFlagSet("backup", flag.ContinueOnError)
	fs.SetOutput(stderr)
	fs.StringVar(&cfg.DBPath, "db", cfg.DBPath, "SQLite database path (default ./data/openfactor.db)")
	force := fs.Bool("force", false, "replace an existing backup destination")
	fs.Usage = func() {
		fmt.Fprintln(stderr, "Usage: openfactor backup [flags] DEST")
		fs.PrintDefaults()
	}
	if err := fs.Parse(args); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return 0, nil
		}
		return 2, err
	}
	if fs.NArg() != 1 {
		return 2, fmt.Errorf("usage: openfactor backup [flags] DEST")
	}
	dest := fs.Arg(0)
	if !isMemoryDatabase(cfg.DBPath) {
		if _, err := os.Stat(cfg.DBPath); errors.Is(err, os.ErrNotExist) {
			return 1, fmt.Errorf("database does not exist: %s", cfg.DBPath)
		} else if err != nil {
			return 1, fmt.Errorf("inspect database: %w", err)
		}
	}
	db, err := store.Open(cfg.DBPath)
	if err != nil {
		return 1, err
	}
	defer db.Close()
	if err := store.Backup(ctx, db, dest, *force); err != nil {
		return 1, err
	}
	fmt.Fprintf(stdout, "backup written: %s\n", dest)
	return 0, nil
}

func isMemoryDatabase(path string) bool {
	return path == ":memory:" || strings.HasPrefix(path, "file:")
}

func runResetGeneration(ctx context.Context, args []string, stdout, stderr io.Writer, getenv func(string) string) (int, error) {
	cfg := config.FromEnv(getenv)
	fs := flag.NewFlagSet("reset-generation", flag.ContinueOnError)
	fs.SetOutput(stderr)
	fs.StringVar(&cfg.DBPath, "db", cfg.DBPath, "SQLite database path (default ./data/openfactor.db)")
	fs.Usage = func() {
		fmt.Fprintln(stderr, "Usage: openfactor reset-generation [flags]")
		fs.PrintDefaults()
	}
	if err := fs.Parse(args); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return 0, nil
		}
		return 2, err
	}
	if fs.NArg() != 0 {
		return 2, fmt.Errorf("reset-generation takes no arguments")
	}
	db, err := prepareDatabase(ctx, cfg.DBPath)
	if err != nil {
		return 1, err
	}
	defer db.Close()
	if err := syncapi.ResetGeneration(db); err != nil {
		return 1, fmt.Errorf("reset sync generation: %w", err)
	}
	if err := store.Configure(ctx, db); err != nil {
		return 1, err
	}
	fmt.Fprintln(stdout, "sync generation reset")
	return 0, nil
}

func runHealthcheck(ctx context.Context, args []string, stdout, stderr io.Writer, getenv func(string) string) (int, error) {
	cfg := config.FromEnv(getenv)
	fs := flag.NewFlagSet("healthcheck", flag.ContinueOnError)
	fs.SetOutput(stderr)
	addr := fs.String("addr", cfg.Addr, "server listen address (default :8080)")
	targetURL := fs.String("url", "", "explicit readiness URL")
	timeout := fs.Duration("timeout", 3*time.Second, "request timeout")
	fs.Usage = func() {
		fmt.Fprintln(stderr, "Usage: openfactor healthcheck [flags]")
		fs.PrintDefaults()
	}
	if err := fs.Parse(args); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return 0, nil
		}
		return 2, err
	}
	if fs.NArg() != 0 {
		return 2, fmt.Errorf("healthcheck takes no arguments")
	}
	if *timeout <= 0 {
		return 2, fmt.Errorf("timeout must be positive")
	}
	target := strings.TrimSpace(*targetURL)
	if target == "" {
		var err error
		target, err = readinessURL(*addr)
		if err != nil {
			return 2, err
		}
	}
	requestCtx, cancel := context.WithTimeout(ctx, *timeout)
	defer cancel()
	req, err := http.NewRequestWithContext(requestCtx, http.MethodGet, target, nil)
	if err != nil {
		return 2, fmt.Errorf("build healthcheck request: %w", err)
	}
	client := &http.Client{Timeout: *timeout}
	resp, err := client.Do(req)
	if err != nil {
		return 1, fmt.Errorf("healthcheck failed: %w", err)
	}
	defer resp.Body.Close()
	_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 4096))
	if resp.StatusCode != http.StatusOK {
		return 1, fmt.Errorf("healthcheck failed: status %d", resp.StatusCode)
	}
	return 0, nil
}

func readinessURL(addr string) (string, error) {
	addr = strings.TrimSpace(addr)
	if strings.HasPrefix(addr, "http://") || strings.HasPrefix(addr, "https://") {
		return strings.TrimRight(addr, "/") + "/readyz", nil
	}
	host, port, err := net.SplitHostPort(addr)
	if err != nil {
		return "", fmt.Errorf("invalid address %q: %w", addr, err)
	}
	if host == "" || host == "0.0.0.0" || host == "::" || host == "[::]" {
		host = "127.0.0.1"
	}
	return "http://" + net.JoinHostPort(host, port) + "/readyz", nil
}
