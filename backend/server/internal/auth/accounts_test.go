package auth

import (
	"context"
	"errors"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
)

func TestAccountAndSessionLifecycle(t *testing.T) {
	ctx := context.Background()
	db := openTestDB(t)
	svc := newTestService(t, db, nil)

	accountID, err := svc.AddAccount(ctx, "Alice", "secret-password")
	if err != nil {
		t.Fatalf("add account: %v", err)
	}
	if !strings.HasPrefix(accountID, "acc_") {
		t.Fatalf("account id = %q", accountID)
	}
	if _, err := svc.AddAccount(ctx, "alice", "other-password"); !errors.Is(err, ErrUsernameTaken) {
		t.Fatalf("duplicate add error = %v, want username taken", err)
	}
	if _, err := svc.AddAccount(ctx, "bad name", "pw"); !errors.Is(err, ErrInvalidUsername) {
		t.Fatalf("invalid username error = %v", err)
	}
	if _, err := svc.AddAccount(ctx, "bob", ""); !errors.Is(err, ErrInvalidPassword) {
		t.Fatalf("empty password error = %v", err)
	}

	var storedHash string
	if err := db.QueryRow(`SELECT password_hash FROM accounts WHERE id = ?`, accountID).Scan(&storedHash); err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(storedHash, "$argon2id$") || strings.Contains(storedHash, "secret-password") {
		t.Fatalf("stored password hash = %q", storedHash)
	}

	result, err := svc.Login(ctx, "alice", "secret-password", "Pixel 9", "127.0.0.1")
	if err != nil {
		t.Fatalf("login: %v", err)
	}
	if result.AccountID != accountID || !strings.HasPrefix(result.Token, "ofs_") || !strings.HasPrefix(result.SessionID, "ses_") {
		t.Fatalf("unexpected login result: %+v", result)
	}
	var tokenHash, device string
	var expiresAt int64
	if err := db.QueryRow(`SELECT token_hash, device, expires_at FROM sessions WHERE id = ?`, result.SessionID).Scan(&tokenHash, &device, &expiresAt); err != nil {
		t.Fatal(err)
	}
	if tokenHash == result.Token || tokenHash != hashToken(result.Token) || len(tokenHash) != 64 {
		t.Fatalf("session token was not stored as sha256 hash: %q", tokenHash)
	}
	if device != "Pixel 9" || expiresAt <= time.Now().UnixMilli() {
		t.Fatalf("unexpected session row device=%q expires=%d", device, expiresAt)
	}

	req := httptest.NewRequest("GET", "/v1/sync/summary", nil)
	req.Header.Set("Authorization", "Bearer "+result.Token)
	identity, err := svc.AuthenticateRequest(req)
	if err != nil || identity.AccountID != accountID || identity.SessionID != result.SessionID {
		t.Fatalf("authenticate = %+v, %v", identity, err)
	}
	if got := svc.AccountID(req); got != accountID {
		t.Fatalf("AccountID = %q, want %q", got, accountID)
	}

	// Scheme is case-insensitive; missing/malformed tokens are rejected.
	req2 := httptest.NewRequest("GET", "/v1/sync/summary", nil)
	req2.Header.Set("Authorization", "bearer "+result.Token)
	if got := svc.AccountID(req2); got != accountID {
		t.Fatalf("lowercase bearer not accepted: %q", got)
	}
	for _, header := range []string{"", "Bearer", "Basic abc", "Bearer ofs_wrong", "Bearer " + result.Token + " extra"} {
		r := httptest.NewRequest("GET", "/v1/sync/summary", nil)
		if header != "" {
			r.Header.Set("Authorization", header)
		}
		if got := svc.AccountID(r); got != "" {
			t.Fatalf("header %q authenticated as %q", header, got)
		}
	}

	if _, err := svc.Login(ctx, "Alice", "wrong", "Pixel", "127.0.0.1"); !errors.Is(err, ErrInvalidCredentials) {
		t.Fatalf("wrong password error = %v", err)
	}
	if _, err := svc.Login(ctx, "nobody", "whatever", "Pixel", "127.0.0.1"); !errors.Is(err, ErrInvalidCredentials) {
		t.Fatalf("unknown account error = %v", err)
	}
}

func TestLoginRateLimitsAndMemoryGate(t *testing.T) {
	ctx := context.Background()
	db := openTestDB(t)
	svc := newTestService(t, db, func(opts *Options) {
		opts.LoginIPLimiter = ratelimit.New(60, 2, time.Minute, 100)
		opts.LoginUserLimiter = ratelimit.New(60, 100, time.Minute, 100)
	})
	if _, err := svc.AddAccount(ctx, "alice", "pw"); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 2; i++ {
		if _, err := svc.Login(ctx, "alice", "wrong", "Phone", "192.0.2.10"); !errors.Is(err, ErrInvalidCredentials) {
			t.Fatalf("attempt %d error = %v", i+1, err)
		}
	}
	_, err := svc.Login(ctx, "alice", "wrong", "Phone", "192.0.2.10")
	var rateErr *RateLimitError
	if !errors.As(err, &rateErr) || rateErr.RetryAfter <= 0 {
		t.Fatalf("third attempt error = %v, want RateLimitError", err)
	}

	// Per-username limiter also counts unknown accounts.
	svc2 := newTestService(t, db, func(opts *Options) {
		opts.LoginIPLimiter = ratelimit.New(600, 100, time.Minute, 100)
		opts.LoginUserLimiter = ratelimit.New(60, 1, time.Minute, 100)
	})
	if _, err := svc2.Login(ctx, "ghost", "pw", "Phone", "192.0.2.11"); !errors.Is(err, ErrInvalidCredentials) {
		t.Fatal(err)
	}
	if _, err := svc2.Login(ctx, "GHOST", "pw", "Phone", "192.0.2.11"); !errors.As(err, &rateErr) {
		t.Fatalf("username rate limit error = %v", err)
	}

	// An exhausted memory gate blocks with a context timeout rather than
	// running unbounded Argon2 derivations.
	if err := svc.gate.acquire(context.Background()); err != nil {
		t.Fatal(err)
	}
	defer svc.gate.release()
	busyCtx, cancel := context.WithTimeout(ctx, 20*time.Millisecond)
	defer cancel()
	_, err = svc.Login(busyCtx, "alice", "pw", "Phone", "192.0.2.12")
	if !errors.Is(err, ErrBusy) {
		t.Fatalf("busy gate error = %v, want ErrBusy", err)
	}
}
