package auth

import (
	"context"
	"errors"
	"net/http/httptest"
	"testing"
	"time"
)

func TestSessionsAreAccountScopedAndRevoked(t *testing.T) {
	ctx := context.Background()
	db := openTestDB(t)
	svc := newTestService(t, db, nil)
	if _, err := svc.AddAccount(ctx, "alice", "pw-a"); err != nil {
		t.Fatal(err)
	}
	if _, err := svc.AddAccount(ctx, "bob", "pw-b"); err != nil {
		t.Fatal(err)
	}
	alice1, err := svc.Login(ctx, "alice", "pw-a", "Phone A", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}
	alice2, err := svc.Login(ctx, "alice", "pw-a", "Phone B", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}
	bob, err := svc.Login(ctx, "bob", "pw-b", "Bob Phone", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}

	sessions, err := svc.ListSessions(ctx, alice1.AccountID)
	if err != nil {
		t.Fatal(err)
	}
	if len(sessions) != 2 {
		t.Fatalf("alice sessions = %d, want 2", len(sessions))
	}
	for _, session := range sessions {
		if session.ID == "" || session.Device == "" || session.CreatedAt <= 0 {
			t.Fatalf("incomplete session %+v", session)
		}
	}

	if ok, err := svc.RevokeSession(ctx, bob.AccountID, alice1.SessionID); err != nil || ok {
		t.Fatalf("cross-account revoke = %v, %v; want false, nil", ok, err)
	}
	req := httptest.NewRequest("GET", "/v1/sessions", nil)
	req.Header.Set("Authorization", "Bearer "+alice1.Token)
	if svc.AccountID(req) != alice1.AccountID {
		t.Fatal("alice session disappeared after bob attempt")
	}
	if ok, err := svc.RevokeSession(ctx, alice1.AccountID, alice1.SessionID); err != nil || !ok {
		t.Fatalf("revoke own session = %v, %v", ok, err)
	}
	if svc.AccountID(req) != "" {
		t.Fatal("revoked session still authenticates")
	}
	if ok, _ := svc.RevokeSession(ctx, alice1.AccountID, alice1.SessionID); ok {
		t.Fatal("revoked session reported removed twice")
	}

	// Changing a password revokes every remaining session.
	if err := svc.SetPassword(ctx, "alice", "new-pw"); err != nil {
		t.Fatalf("set password: %v", err)
	}
	req2 := httptest.NewRequest("GET", "/v1/sessions", nil)
	req2.Header.Set("Authorization", "Bearer "+alice2.Token)
	if svc.AccountID(req2) != "" {
		t.Fatal("session survived password change")
	}
	if _, err := svc.Login(ctx, "alice", "pw-a", "Phone", "127.0.0.1"); !errors.Is(err, ErrInvalidCredentials) {
		t.Fatalf("old password still works: %v", err)
	}
	if _, err := svc.Login(ctx, "alice", "new-pw", "Phone", "127.0.0.1"); err != nil {
		t.Fatalf("new password login: %v", err)
	}
	if err := svc.SetPassword(ctx, "missing", "new-pw"); !errors.Is(err, ErrAccountNotFound) {
		t.Fatalf("missing account password change = %v", err)
	}
}

func TestSessionsExpire(t *testing.T) {
	ctx := context.Background()
	db := openTestDB(t)
	now := time.UnixMilli(1_700_000_000_000)
	svc := newTestService(t, db, func(opts *Options) {
		opts.SessionTTL = time.Hour
		opts.Now = func() time.Time { return now }
	})
	if _, err := svc.AddAccount(ctx, "alice", "pw"); err != nil {
		t.Fatal(err)
	}
	result, err := svc.Login(ctx, "alice", "pw", "Phone", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}
	req := httptest.NewRequest("GET", "/v1/sessions", nil)
	req.Header.Set("Authorization", "Bearer "+result.Token)
	if svc.AccountID(req) != result.AccountID {
		t.Fatal("fresh session rejected")
	}
	now = now.Add(2 * time.Hour)
	if svc.AccountID(req) != "" {
		t.Fatal("expired session accepted")
	}
	sessions, err := svc.ListSessions(ctx, result.AccountID)
	if err != nil {
		t.Fatal(err)
	}
	if len(sessions) != 0 {
		t.Fatalf("expired sessions listed: %d", len(sessions))
	}
}

func TestSessionLimitPrunesOldest(t *testing.T) {
	ctx := context.Background()
	db := openTestDB(t)
	now := time.UnixMilli(1_700_000_000_000)
	svc := newTestService(t, db, func(opts *Options) {
		opts.MaxSessionsPerAccount = 2
		opts.Now = func() time.Time {
			now = now.Add(time.Second)
			return now
		}
	})
	if _, err := svc.AddAccount(ctx, "alice", "pw"); err != nil {
		t.Fatal(err)
	}
	first, err := svc.Login(ctx, "alice", "pw", "Phone 1", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}
	time.Sleep(2 * time.Millisecond)
	second, err := svc.Login(ctx, "alice", "pw", "Phone 2", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}
	time.Sleep(2 * time.Millisecond)
	third, err := svc.Login(ctx, "alice", "pw", "Phone 3", "127.0.0.1")
	if err != nil {
		t.Fatal(err)
	}
	sessions, err := svc.ListSessions(ctx, first.AccountID)
	if err != nil {
		t.Fatal(err)
	}
	if len(sessions) != 2 {
		t.Fatalf("sessions = %d, want 2", len(sessions))
	}
	for _, session := range sessions {
		if session.ID == first.SessionID {
			t.Fatal("oldest session was not pruned")
		}
	}
	req := httptest.NewRequest("GET", "/v1/sessions", nil)
	req.Header.Set("Authorization", "Bearer "+first.Token)
	if svc.AccountID(req) != "" {
		t.Fatal("pruned session still authenticates")
	}
	for _, keep := range []LoginResult{second, third} {
		r := httptest.NewRequest("GET", "/v1/sessions", nil)
		r.Header.Set("Authorization", "Bearer "+keep.Token)
		if svc.AccountID(r) != keep.AccountID {
			t.Fatalf("kept session %s rejected", keep.SessionID)
		}
	}
}
