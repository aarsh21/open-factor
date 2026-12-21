// Package app implements the openfactor executable commands.
package app

import (
	"context"
	"database/sql"
	"errors"
	"flag"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"strings"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
	"github.com/aarsh21/open-factor/backend/server/internal/config"
	"github.com/aarsh21/open-factor/backend/server/internal/httpapi"
	"github.com/aarsh21/open-factor/backend/server/internal/logging"
	"github.com/aarsh21/open-factor/backend/server/internal/store"
	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
)

// Run executes one CLI command and returns its process exit code.
func Run(ctx context.Context, args []string, stdin io.Reader, stdout, stderr io.Writer, getenv func(string) string) int {
	code, err := run(ctx, args, stdin, stdout, stderr, getenv)
	if err != nil {
		fmt.Fprintf(stderr, "openfactor: %v\n", err)
	}
	return code
}

func run(ctx context.Context, args []string, stdin io.Reader, stdout, stderr io.Writer, getenv func(string) string) (int, error) {
	command := "serve"
	rest := args
	if len(args) > 0 && !strings.HasPrefix(args[0], "-") {
		command = args[0]
		rest = args[1:]
	}
	switch command {
	case "serve":
		return runServe(ctx, rest, stdout, stderr, getenv)
	case "user":
		return runUser(ctx, rest, stdin, stdout, stderr, getenv)
	case "backup":
		return runBackup(ctx, rest, stdout, stderr, getenv)
	case "healthcheck":
		return runHealthcheck(ctx, rest, stdout, stderr, getenv)
	case "reset-generation":
		return runResetGeneration(ctx, rest, stdout, stderr, getenv)
	case "help":
		printUsage(stderr)
		return 0, nil
	default:
		printUsage(stderr)
		return 2, fmt.Errorf("unknown command %q", command)
	}
}

func printUsage(w io.Writer) {
	fmt.Fprint(w, `Usage: openfactor [command] [flags]

Commands:
  serve             Start the HTTP server (default)
  user add USER     Create an account, reading the password from stdin
  user passwd USER  Change a password and revoke its sessions
  backup DEST       Write a consistent online SQLite backup
  healthcheck       Check the local readiness endpoint
  reset-generation  Replace the sync generation after a restore

Environment: OF_ADDR, OF_DB, OF_LOG_FORMAT, OF_LOG_LEVEL
`)
}

func runServe(ctx context.Context, args []string, stdout, stderr io.Writer, getenv func(string) string) (int, error) {
	cfg := config.FromEnv(getenv)
	fs := flag.NewFlagSet("serve", flag.ContinueOnError)
	fs.SetOutput(stderr)
	fs.StringVar(&cfg.Addr, "addr", cfg.Addr, "listen address (default :8080)")
	fs.StringVar(&cfg.DBPath, "db", cfg.DBPath, "SQLite database path (default ./data/openfactor.db)")
	fs.StringVar(&cfg.LogFormat, "log-format", cfg.LogFormat, "log format: text or json")
	fs.StringVar(&cfg.LogLevel, "log-level", cfg.LogLevel, "log level: debug, info, warn or error")
	fs.Usage = func() {
		fmt.Fprintln(stderr, "Usage: openfactor serve [flags]")
		fs.PrintDefaults()
	}
	if err := fs.Parse(args); err != nil {
		if errors.Is(err, flag.ErrHelp) {
			return 0, nil
		}
		return 2, err
	}
	if fs.NArg() != 0 {
		return 2, fmt.Errorf("unexpected argument %q", fs.Arg(0))
	}
	if err := cfg.Validate(); err != nil {
		return 2, err
	}
	level, err := logging.ParseLevel(cfg.LogLevel)
	if err != nil {
		return 2, err
	}
	logger, err := logging.New(stderr, logging.Options{Format: cfg.LogFormat, Level: level})
	if err != nil {
		return 2, err
	}
	slog.SetDefault(logger)

	if err := serve(ctx, cfg, logger); err != nil {
		return 1, err
	}
	return 0, nil
}

func serve(ctx context.Context, cfg config.Config, logger *slog.Logger) error {
	db, err := store.Open(cfg.DBPath)
	if err != nil {
		return err
	}
	defer db.Close()

	if err := store.Migrate(ctx, db); err != nil {
		return err
	}
	if err := syncapi.Migrate(db); err != nil {
		return fmt.Errorf("sync schema migration: %w", err)
	}
	// syncapi configures its own preferred PRAGMAs; restore the server's FULL
	// durability contract after both migrations have run.
	if err := store.Configure(ctx, db); err != nil {
		return err
	}
	serverID, err := store.EnsureServerID(ctx, db)
	if err != nil {
		return err
	}
	authService, err := auth.NewService(db, auth.Options{Logger: logger})
	if err != nil {
		return err
	}
	if err := authService.Bootstrap(ctx, cfg.InitialAccount); err != nil {
		return fmt.Errorf("initialize first account: %w", err)
	}
	handler, err := httpapi.New(httpapi.Options{
		DB:       db,
		Auth:     authService,
		ServerID: serverID,
		Logger:   logger,
	})
	if err != nil {
		return err
	}

	listener, err := net.Listen("tcp", cfg.Addr)
	if err != nil {
		return fmt.Errorf("listen on %s: %w", cfg.Addr, err)
	}
	httpServer := &http.Server{
		Handler:           httpapi.TunnelOrigin(cfg.TunnelHost, handler),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      60 * time.Second,
		IdleTimeout:       120 * time.Second,
		MaxHeaderBytes:    64 << 10,
		ErrorLog:          slog.NewLogLogger(logger.Handler(), slog.LevelWarn),
	}

	errCh := make(chan error, 1)
	go func() {
		errCh <- httpServer.Serve(listener)
	}()
	logger.Info("listening", "addr", listener.Addr().String())

	select {
	case err := <-errCh:
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			return fmt.Errorf("serve: %w", err)
		}
		return nil
	case <-ctx.Done():
		logger.Info("shutting down")
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
		defer cancel()
		if err := httpServer.Shutdown(shutdownCtx); err != nil {
			_ = httpServer.Close()
			<-errCh
			return fmt.Errorf("graceful shutdown: %w", err)
		}
		if err := <-errCh; err != nil && !errors.Is(err, http.ErrServerClosed) {
			return fmt.Errorf("serve: %w", err)
		}
		logger.Info("stopped")
		return nil
	}
}

// prepareDatabase opens and migrates the database for operator commands.
func prepareDatabase(ctx context.Context, path string) (*sql.DB, error) {
	db, err := store.Open(path)
	if err != nil {
		return nil, err
	}
	if err := store.Migrate(ctx, db); err != nil {
		db.Close()
		return nil, err
	}
	if err := syncapi.Migrate(db); err != nil {
		db.Close()
		return nil, fmt.Errorf("sync schema migration: %w", err)
	}
	if err := store.Configure(ctx, db); err != nil {
		db.Close()
		return nil, err
	}
	if _, err := store.EnsureServerID(ctx, db); err != nil {
		db.Close()
		return nil, err
	}
	return db, nil
}
