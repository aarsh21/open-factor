package logging

import (
	"bytes"
	"encoding/json"
	"log/slog"
	"strings"
	"testing"
)

func TestJSONLogsRedactSecrets(t *testing.T) {
	var buf bytes.Buffer
	logger, err := New(&buf, Options{Format: "json", Level: slog.LevelInfo})
	if err != nil {
		t.Fatal(err)
	}
	logger.Info("login", "request_id", "abc123", "route", "/v1/sessions", "password", "hunter2", "token", "ofs_secret", "authorization", "Bearer xyz")
	line := strings.TrimSpace(buf.String())
	for _, secret := range []string{"hunter2", "ofs_secret", "Bearer xyz"} {
		if strings.Contains(line, secret) {
			t.Fatalf("log leaked %q: %s", secret, line)
		}
	}
	var record map[string]any
	if err := json.Unmarshal([]byte(line), &record); err != nil {
		t.Fatalf("invalid json log: %v\n%s", err, line)
	}
	if record["msg"] != "login" || record["request_id"] != "abc123" || record["password"] != "[REDACTED]" || record["token"] != "[REDACTED]" || record["authorization"] != "[REDACTED]" {
		t.Fatalf("unexpected record: %#v", record)
	}
	if _, ok := record["time"]; !ok {
		t.Fatalf("missing time: %#v", record)
	}
	// Debug is suppressed at info.
	buf.Reset()
	logger.Debug("hidden")
	if buf.Len() != 0 {
		t.Fatalf("debug logged at info: %q", buf.String())
	}
}

func TestTextLogsConciseAndColor(t *testing.T) {
	var plain bytes.Buffer
	noColor := false
	logger, err := New(&plain, Options{Format: "text", Level: slog.LevelDebug, Color: &noColor})
	if err != nil {
		t.Fatal(err)
	}
	logger.With("component", "http").WithGroup("req").Info("request complete", "route", "/v1/info", "status", 200, "password", "secret")
	line := strings.TrimSpace(plain.String())
	if strings.Contains(line, "\x1b[") {
		t.Fatalf("non-tty log has ANSI escapes: %q", line)
	}
	for _, want := range []string{"INFO", "request complete", "component=http", "req.route=/v1/info", "req.status=200", "req.password=\"[REDACTED]\""} {
		if !strings.Contains(line, want) {
			t.Fatalf("text log %q missing %q", line, want)
		}
	}
	if strings.Contains(line, "secret") || strings.Contains(line, "msg=") || strings.Contains(line, "level=") {
		t.Fatalf("text log is not concise or leaked a secret: %q", line)
	}

	var colored bytes.Buffer
	yesColor := true
	colorLogger, err := New(&colored, Options{Format: "text", Level: slog.LevelInfo, Color: &yesColor})
	if err != nil {
		t.Fatal(err)
	}
	colorLogger.Warn("careful", "code", "x")
	if !strings.Contains(colored.String(), "\x1b[") {
		t.Fatalf("colored log has no ANSI: %q", colored.String())
	}
}

func TestParseLevelAndFormatValidation(t *testing.T) {
	for input, want := range map[string]slog.Level{
		"debug": slog.LevelDebug,
		"INFO":  slog.LevelInfo,
		"warn":  slog.LevelWarn,
		"error": slog.LevelError,
	} {
		got, err := ParseLevel(input)
		if err != nil || got != want {
			t.Fatalf("ParseLevel(%q) = %v, %v; want %v", input, got, err, want)
		}
	}
	if _, err := ParseLevel("loud"); err == nil {
		t.Fatal("invalid level accepted")
	}
	if _, err := New(&bytes.Buffer{}, Options{Format: "xml"}); err == nil {
		t.Fatal("invalid format accepted")
	}
}
