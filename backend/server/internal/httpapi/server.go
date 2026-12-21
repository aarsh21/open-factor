// Package httpapi wires the public HTTP server, auth endpoints and middleware.
package httpapi

import (
	"database/sql"
	"fmt"
	"log/slog"
	"math"
	"net/http"
	"runtime/debug"
	"strings"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
	"github.com/aarsh21/open-factor/backend/server/internal/syncapi"
)

const (
	// MaxRequestBytes is the contract-wide request limit (1 MiB).
	MaxRequestBytes         int64 = 1 << 20
	defaultGeneralPerMinute       = 600
	defaultGeneralBurst           = 200
)

// Options configures the HTTP handler.
type Options struct {
	DB             *sql.DB
	Auth           *auth.Service
	ServerID       string
	Logger         *slog.Logger
	GeneralLimiter *ratelimit.Limiter
	MaxBodyBytes   int64
}

// Server is the complete HTTP handler: routing, middleware and logging.
type Server struct {
	mux            *http.ServeMux
	db             *sql.DB
	auth           *auth.Service
	serverID       string
	logger         *slog.Logger
	generalLimiter *ratelimit.Limiter
	maxBodyBytes   int64
	syncSlots      chan struct{}
}

// New builds the server handler and registers auth and sync routes.
func New(opts Options) (*Server, error) {
	if opts.DB == nil {
		return nil, fmt.Errorf("http server requires a database")
	}
	if opts.Auth == nil {
		return nil, fmt.Errorf("http server requires an auth service")
	}
	if strings.TrimSpace(opts.ServerID) == "" {
		return nil, fmt.Errorf("http server requires a server id")
	}
	logger := opts.Logger
	if logger == nil {
		logger = slog.Default()
	}
	limiter := opts.GeneralLimiter
	if limiter == nil {
		limiter = ratelimit.New(defaultGeneralPerMinute, defaultGeneralBurst, 30*time.Minute, 20_000)
	}
	maxBody := opts.MaxBodyBytes
	if maxBody <= 0 {
		maxBody = MaxRequestBytes
	}
	s := &Server{
		mux:            http.NewServeMux(),
		db:             opts.DB,
		auth:           opts.Auth,
		serverID:       opts.ServerID,
		logger:         logger,
		generalLimiter: limiter,
		maxBodyBytes:   maxBody,
		syncSlots:      make(chan struct{}, 2),
	}
	s.mux.HandleFunc("GET /healthz", s.handleHealthz)
	s.mux.HandleFunc("GET /readyz", s.handleReadyz)
	s.mux.HandleFunc("GET /v1/info", s.handleInfo)
	s.mux.HandleFunc("POST /v1/sessions", s.handleCreateSession)
	s.mux.HandleFunc("GET /v1/sessions", s.handleListSessions)
	s.mux.HandleFunc("DELETE /v1/sessions/{id}", s.handleDeleteSession)
	syncapi.Register(s.mux, opts.DB, opts.Auth.AccountID)
	return s, nil
}

func (s *Server) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	start := time.Now()
	requestID := newRequestID()
	r = withRequestID(r, requestID)
	w.Header().Set("X-Request-Id", requestID)

	sw := &responseWriter{ResponseWriter: w}
	route := "unmatched"

	defer func() {
		if recovered := recover(); recovered != nil {
			if recovered == http.ErrAbortHandler {
				panic(recovered)
			}
			s.logger.Error("panic recovered",
				"request_id", requestID,
				"route", route,
				"panic_type", fmt.Sprintf("%T", recovered),
				"stack", string(debug.Stack()),
			)
			if !sw.wroteHeader {
				sw.Header().Del("Content-Length")
				writeError(sw, http.StatusInternalServerError, "internal_error")
			}
		}
		status := sw.statusCode()
		if (route == "/healthz" || route == "/readyz") && status < 400 {
			return
		}
		latency := math.Round((float64(time.Since(start).Microseconds())/1000.0)*1000) / 1000
		attrs := []any{
			"request_id", requestID,
			"method", r.Method,
			"route", route,
			"status", status,
			"latency_ms", latency,
		}
		switch {
		case status >= 500:
			s.logger.Error("request", attrs...)
		case status >= 400:
			s.logger.Warn("request", attrs...)
		default:
			s.logger.Info("request", attrs...)
		}
	}()

	header := sw.Header()
	header.Set("X-Content-Type-Options", "nosniff")
	header.Set("Referrer-Policy", "no-referrer")
	header.Set("Cache-Control", "no-store")
	header.Set("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'")

	matchedHandler, pattern := s.mux.Handler(r)
	if pattern != "" {
		route = routePattern(pattern)
	}

	if route != "/healthz" && route != "/readyz" {
		if allowed, retryAfter := s.generalLimiter.Allow(clientIP(r)); !allowed {
			setRetryAfter(header, retryAfter)
			writeError(sw, http.StatusTooManyRequests, "rate_limited")
			return
		}
	}

	if r.Body != nil {
		r.Body = http.MaxBytesReader(sw, r.Body, s.maxBodyBytes)
	}

	if pattern == "" {
		s.serveUnmatched(sw, r, matchedHandler)
		return
	}
	// Bound simultaneous JSON working sets independently of connection count.
	if route == "/v1/sync/push" || route == "/v1/sync/pull" {
		select {
		case s.syncSlots <- struct{}{}:
			defer func() { <-s.syncSlots }()
		default:
			header.Set("Retry-After", "1")
			writeError(sw, http.StatusServiceUnavailable, "busy")
			return
		}
	}
	s.mux.ServeHTTP(sw, r)
}

func (s *Server) serveUnmatched(w *responseWriter, r *http.Request, h http.Handler) {
	probe := &probeWriter{header: make(http.Header)}
	h.ServeHTTP(probe, r)
	switch probe.status {
	case http.StatusMethodNotAllowed:
		if allow := probe.header.Get("Allow"); allow != "" {
			w.Header().Set("Allow", allow)
		}
		writeError(w, http.StatusMethodNotAllowed, "method_not_allowed")
	case http.StatusNotFound:
		writeError(w, http.StatusNotFound, "not_found")
	default:
		for key, values := range probe.header {
			for _, value := range values {
				w.Header().Add(key, value)
			}
		}
		status := probe.status
		if status == 0 {
			status = http.StatusOK
		}
		w.WriteHeader(status)
	}
}
