// Package logging builds concise slog handlers for local text and JSON logs.
package logging

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.org/x/term"
)

const (
	ansiReset  = "\x1b[0m"
	ansiDim    = "\x1b[2m"
	ansiBold   = "\x1b[1m"
	ansiRed    = "\x1b[31m"
	ansiGreen  = "\x1b[32m"
	ansiYellow = "\x1b[33m"
	ansiCyan   = "\x1b[36m"
	ansiGray   = "\x1b[90m"
)

// Options configures the logger. Color nil means auto-detect from the writer.
type Options struct {
	Format string
	Level  slog.Level
	Color  *bool
}

// ParseLevel parses debug, info, warn or error.
func ParseLevel(s string) (slog.Level, error) {
	switch strings.ToLower(strings.TrimSpace(s)) {
	case "debug":
		return slog.LevelDebug, nil
	case "info":
		return slog.LevelInfo, nil
	case "warn", "warning":
		return slog.LevelWarn, nil
	case "error":
		return slog.LevelError, nil
	default:
		return 0, fmt.Errorf("invalid log level %q (want debug, info, warn or error)", s)
	}
}

// New creates a logger writing text or JSON records to w.
func New(w io.Writer, opts Options) (*slog.Logger, error) {
	if w == nil {
		return nil, fmt.Errorf("log writer must not be nil")
	}
	switch opts.Format {
	case "json":
		handler := slog.NewJSONHandler(w, &slog.HandlerOptions{
			Level:       opts.Level,
			ReplaceAttr: redactJSONAttr,
		})
		return slog.New(handler), nil
	case "", "text":
		color := IsTerminal(w) && os.Getenv("NO_COLOR") == ""
		if opts.Color != nil {
			color = *opts.Color
		}
		handler := &textHandler{
			w:     w,
			mu:    &sync.Mutex{},
			level: opts.Level,
			color: color,
		}
		return slog.New(handler), nil
	default:
		return nil, fmt.Errorf("invalid log format %q (want text or json)", opts.Format)
	}
}

// IsTerminal reports whether w is a terminal.
func IsTerminal(w io.Writer) bool {
	f, ok := w.(*os.File)
	if !ok {
		return false
	}
	return term.IsTerminal(int(f.Fd()))
}

func redactJSONAttr(groups []string, a slog.Attr) slog.Attr {
	if len(groups) == 0 && a.Key == slog.TimeKey {
		return a
	}
	if isSensitiveKey(a.Key) {
		return slog.String(a.Key, "[REDACTED]")
	}
	return a
}

func isSensitiveKey(key string) bool {
	k := strings.ToLower(key)
	for _, term := range []string{
		"password", "passwd", "token", "authorization", "secret",
		"cookie", "credential", "api_key", "apikey", "private_key",
	} {
		if strings.Contains(k, term) {
			return true
		}
	}
	return false
}

type textKV struct {
	key string
	val string
}

type textHandler struct {
	w     io.Writer
	mu    *sync.Mutex
	level slog.Level
	color bool
	attrs []textKV
	group []string
}

func (h *textHandler) Enabled(_ context.Context, level slog.Level) bool {
	return level >= h.level
}

func (h *textHandler) Handle(_ context.Context, r slog.Record) error {
	var attrs []textKV
	attrs = append(attrs, h.attrs...)
	r.Attrs(func(a slog.Attr) bool {
		attrs = appendTextAttr(attrs, h.group, a)
		return true
	})

	var b strings.Builder
	ts := r.Time
	if ts.IsZero() {
		ts = time.Now()
	}
	ts = ts.Local()
	if h.color {
		b.WriteString(ansiDim)
	}
	b.WriteString(ts.Format("15:04:05.000"))
	if h.color {
		b.WriteString(ansiReset)
	}
	b.WriteByte(' ')

	levelText := strings.ToUpper(r.Level.String())
	if len(levelText) < 5 {
		levelText += strings.Repeat(" ", 5-len(levelText))
	}
	if h.color {
		b.WriteString(levelColor(r.Level))
		b.WriteString(levelText)
		b.WriteString(ansiReset)
	} else {
		b.WriteString(levelText)
	}
	b.WriteByte(' ')

	msg := r.Message
	if msg == "" {
		msg = "-"
	}
	if h.color {
		b.WriteString(ansiBold)
		b.WriteString(quoteText(msg))
		b.WriteString(ansiReset)
	} else {
		b.WriteString(quoteText(msg))
	}

	for _, kv := range attrs {
		b.WriteByte(' ')
		if h.color {
			b.WriteString(ansiGray)
			b.WriteString(kv.key)
			b.WriteString(ansiReset)
			b.WriteByte('=')
			b.WriteString(kv.val)
		} else {
			b.WriteString(kv.key)
			b.WriteByte('=')
			b.WriteString(kv.val)
		}
	}
	b.WriteByte('\n')

	h.mu.Lock()
	defer h.mu.Unlock()
	_, err := io.WriteString(h.w, b.String())
	return err
}

func levelColor(l slog.Level) string {
	switch {
	case l >= slog.LevelError:
		return ansiRed
	case l >= slog.LevelWarn:
		return ansiYellow
	case l >= slog.LevelInfo:
		return ansiGreen
	default:
		return ansiCyan
	}
}

func (h *textHandler) WithAttrs(attrs []slog.Attr) slog.Handler {
	nh := *h
	nh.attrs = append([]textKV{}, h.attrs...)
	for _, a := range attrs {
		nh.attrs = appendTextAttr(nh.attrs, h.group, a)
	}
	return &nh
}

func (h *textHandler) WithGroup(name string) slog.Handler {
	if name == "" {
		return h
	}
	nh := *h
	nh.group = append(append([]string{}, h.group...), name)
	return &nh
}

func appendTextAttr(dst []textKV, groups []string, a slog.Attr) []textKV {
	a.Value = a.Value.Resolve()
	if a.Equal(slog.Attr{}) {
		return dst
	}
	if a.Value.Kind() == slog.KindGroup {
		next := groups
		if a.Key != "" {
			next = append(append([]string{}, groups...), a.Key)
		}
		for _, child := range a.Value.Group() {
			dst = appendTextAttr(dst, next, child)
		}
		return dst
	}
	key := a.Key
	if len(groups) > 0 {
		key = strings.Join(append(append([]string{}, groups...), key), ".")
	}
	if key == "" {
		key = "attr"
	}
	if isSensitiveKey(key) {
		return append(dst, textKV{key: sanitizeKey(key), val: "\"[REDACTED]\""})
	}
	return append(dst, textKV{key: sanitizeKey(key), val: formatValue(a.Value)})
}

func sanitizeKey(key string) string {
	if key == "" {
		return "attr"
	}
	var b strings.Builder
	for _, r := range key {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || strings.ContainsRune("._-", r) {
			b.WriteRune(r)
		} else {
			b.WriteByte('_')
		}
	}
	return b.String()
}

func formatValue(v slog.Value) string {
	switch v.Kind() {
	case slog.KindString:
		return quoteText(v.String())
	case slog.KindBool:
		return strconv.FormatBool(v.Bool())
	case slog.KindInt64:
		return strconv.FormatInt(v.Int64(), 10)
	case slog.KindUint64:
		return strconv.FormatUint(v.Uint64(), 10)
	case slog.KindFloat64:
		return strconv.FormatFloat(v.Float64(), 'f', -1, 64)
	case slog.KindDuration:
		return v.Duration().String()
	case slog.KindTime:
		return v.Time().Format(time.RFC3339Nano)
	default:
		return quoteText(fmt.Sprint(v.Any()))
	}
}

func quoteText(s string) string {
	if s == "" {
		return `""`
	}
	if strings.ContainsAny(s, " \t\r\n\"=") {
		return strconv.Quote(s)
	}
	return s
}
