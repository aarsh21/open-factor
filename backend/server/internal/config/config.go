// Package config holds the server's environment-backed defaults.
package config

import (
	"fmt"
	"net"
	"strings"
)

const (
	DefaultAddr      = ":8080"
	DefaultDB        = "./data/openfactor.db"
	DefaultLogFormat = "text"
	DefaultLogLevel  = "info"
)

// Config is the runtime configuration shared by the server and operator tools.
type Config struct {
	InitialAccount string
	Addr           string
	DBPath         string
	LogFormat      string
	LogLevel       string
	TunnelHost     string
}

// FromEnv reads configuration from OF_ADDR, OF_DB, OF_LOG_FORMAT and
// OF_LOG_LEVEL. Empty values fall back to the local defaults.
func FromEnv(getenv func(string) string) Config {
	if getenv == nil {
		getenv = func(string) string { return "" }
	}
	return Config{
		InitialAccount: getenv("OF_INITIAL_ACCOUNT"),
		TunnelHost:     strings.ToLower(strings.TrimSpace(getenv("OF_TUNNEL_HOST"))),
		Addr:           envOr(getenv, "OF_ADDR", DefaultAddr),
		DBPath:         envOr(getenv, "OF_DB", DefaultDB),
		LogFormat:      strings.ToLower(envOr(getenv, "OF_LOG_FORMAT", DefaultLogFormat)),
		LogLevel:       strings.ToLower(envOr(getenv, "OF_LOG_LEVEL", DefaultLogLevel)),
	}
}

func envOr(getenv func(string) string, key, fallback string) string {
	if v := strings.TrimSpace(getenv(key)); v != "" {
		return v
	}
	return fallback
}

// Validate checks values that would otherwise fail later or unsafely.
func (c Config) Validate() error {
	if strings.TrimSpace(c.Addr) == "" {
		return fmt.Errorf("address must not be empty")
	}
	if _, _, err := net.SplitHostPort(c.Addr); err != nil {
		return fmt.Errorf("invalid address %q: %w", c.Addr, err)
	}
	if strings.TrimSpace(c.DBPath) == "" {
		return fmt.Errorf("database path must not be empty")
	}
	if strings.ContainsAny(c.TunnelHost, "/:?#@\\ \r\n\t") {
		return fmt.Errorf("OF_TUNNEL_HOST must be a hostname without protocol or port")
	}
	switch c.LogFormat {
	case "text", "json":
	default:
		return fmt.Errorf("invalid log format %q (want text or json)", c.LogFormat)
	}
	switch c.LogLevel {
	case "debug", "info", "warn", "error":
	default:
		return fmt.Errorf("invalid log level %q (want debug, info, warn or error)", c.LogLevel)
	}
	return nil
}
