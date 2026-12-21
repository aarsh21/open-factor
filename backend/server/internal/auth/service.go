// Package auth owns accounts, Argon2id passwords, bearer device sessions and
// login rate limits.
package auth

import (
	"database/sql"
	"errors"
	"log/slog"
	"regexp"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
)

const (
	DefaultSessionTTL     = 30 * 24 * time.Hour
	DefaultMaxSessions    = 100
	DefaultHashConcurrent = 1
	maxPasswordBytes      = 1024
	maxDeviceBytes        = 128
	tokenPrefix           = "ofs_"
)

var (
	ErrInvalidUsername    = errors.New("username must be 1-64 characters using letters, digits, . _ @ + -")
	ErrInvalidPassword    = errors.New("password must be 1-1024 bytes")
	ErrInvalidDevice      = errors.New("device name must be at most 128 bytes")
	ErrUsernameTaken      = errors.New("username already exists")
	ErrAccountNotFound    = errors.New("account does not exist")
	ErrInvalidCredentials = errors.New("invalid username or password")
	ErrUnauthenticated    = errors.New("missing or invalid session")
	ErrBusy               = errors.New("server authentication capacity is busy")
)

var usernamePattern = regexp.MustCompile(`^[A-Za-z0-9._@+-]{1,64}$`)

// RateLimitError reports login throttling without revealing stored accounts.
type RateLimitError struct {
	RetryAfter time.Duration
}

func (e *RateLimitError) Error() string { return "too many authentication attempts" }

// Identity is the account and session authenticated for one request.
type Identity struct {
	AccountID string
	SessionID string
}

// Session is one account-scoped device session.
type Session struct {
	ID        string
	Device    string
	CreatedAt int64
}

// LoginResult is returned once when a new bearer session is issued.
type LoginResult struct {
	Token     string
	SessionID string
	AccountID string
}

// Options tunes authentication for tests and embedding.
type Options struct {
	Params                Params
	Gate                  *Gate
	HashConcurrency       int
	SessionTTL            time.Duration
	MaxSessionsPerAccount int
	Now                   func() time.Time
	LoginIPLimiter        *ratelimit.Limiter
	LoginUserLimiter      *ratelimit.Limiter
	Logger                *slog.Logger
}

// Service manages accounts and sessions against the server database.
type Service struct {
	db          *sql.DB
	gate        *Gate
	params      Params
	sessionTTL  time.Duration
	maxSessions int
	now         func() time.Time
	ipLimiter   *ratelimit.Limiter
	userLimiter *ratelimit.Limiter
	logger      *slog.Logger
}

// NewService constructs the authentication service.
func NewService(db *sql.DB, opts Options) (*Service, error) {
	if db == nil {
		return nil, errors.New("auth service requires a database")
	}
	params := opts.Params
	if params == (Params{}) {
		params = DefaultParams
	}
	if err := validateParams(params); err != nil {
		return nil, err
	}
	gate := opts.Gate
	if gate == nil {
		concurrency := opts.HashConcurrency
		if concurrency <= 0 {
			concurrency = DefaultHashConcurrent
		}
		gate = NewGate(concurrency)
	}
	ttl := opts.SessionTTL
	if ttl <= 0 {
		ttl = DefaultSessionTTL
	}
	maxSessions := opts.MaxSessionsPerAccount
	if maxSessions <= 0 {
		maxSessions = DefaultMaxSessions
	}
	now := opts.Now
	if now == nil {
		now = time.Now
	}
	ipLimiter := opts.LoginIPLimiter
	if ipLimiter == nil {
		ipLimiter = ratelimit.New(60, 20, 30*time.Minute, 10_000)
	}
	userLimiter := opts.LoginUserLimiter
	if userLimiter == nil {
		userLimiter = ratelimit.New(30, 10, 30*time.Minute, 10_000)
	}
	logger := opts.Logger
	if logger == nil {
		logger = slog.Default()
	}
	return &Service{
		db:          db,
		gate:        gate,
		params:      params,
		sessionTTL:  ttl,
		maxSessions: maxSessions,
		now:         now,
		ipLimiter:   ipLimiter,
		userLimiter: userLimiter,
		logger:      logger,
	}, nil
}

// ValidateUsername checks the operator and login username syntax.
func ValidateUsername(username string) error {
	if !usernamePattern.MatchString(username) {
		return ErrInvalidUsername
	}
	return nil
}

// ValidatePassword checks password length without altering the value.
func ValidatePassword(password string) error {
	if len(password) == 0 || len(password) > maxPasswordBytes {
		return ErrInvalidPassword
	}
	return nil
}
