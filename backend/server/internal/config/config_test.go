package config

import "testing"

func TestFromEnvDefaultsAndOverrides(t *testing.T) {
	cfg := FromEnv(func(string) string { return "" })
	if cfg.Addr != DefaultAddr || cfg.DBPath != DefaultDB || cfg.LogFormat != DefaultLogFormat || cfg.LogLevel != DefaultLogLevel {
		t.Fatalf("unexpected defaults: %+v", cfg)
	}
	if err := cfg.Validate(); err != nil {
		t.Fatalf("default config invalid: %v", err)
	}
	env := map[string]string{
		"OF_ADDR":       "127.0.0.1:9000",
		"OF_DB":         "/tmp/custom.db",
		"OF_LOG_FORMAT": "JSON",
		"OF_LOG_LEVEL":  "DEBUG",
	}
	cfg = FromEnv(func(k string) string { return env[k] })
	if cfg.Addr != "127.0.0.1:9000" || cfg.DBPath != "/tmp/custom.db" || cfg.LogFormat != "json" || cfg.LogLevel != "debug" {
		t.Fatalf("unexpected env config: %+v", cfg)
	}
	if err := cfg.Validate(); err != nil {
		t.Fatalf("env config invalid: %v", err)
	}
	cfg.LogFormat = "xml"
	if err := cfg.Validate(); err == nil {
		t.Fatal("invalid format validated")
	}
	cfg.LogFormat = "json"
	cfg.LogLevel = "loud"
	if err := cfg.Validate(); err == nil {
		t.Fatal("invalid level validated")
	}
}
