package auth

import (
	"context"
	"encoding/base64"
	"testing"
)

func TestBootstrapEmptyDatabaseOnly(t *testing.T) {
	db := openTestDB(t)
	svc := newTestService(t, db, nil)
	ctx := context.Background()
	seed := func(user, password string) string {
		verifier, err := HashPassword(ctx, nil, password)
		if err != nil {
			t.Fatal(err)
		}
		return base64.StdEncoding.EncodeToString([]byte(user + ":" + verifier))
	}
	if err := svc.Bootstrap(ctx, "not-a-verifier"); err == nil {
		t.Fatal("accepted malformed input")
	}
	for _, value := range []string{"", seed("first", "initial-password"), seed("first", "replacement"), seed("second", "second-password")} {
		if err := svc.Bootstrap(ctx, value); err != nil {
			t.Fatal(err)
		}
	}
	var count int
	if err := db.QueryRow(`SELECT count(*) FROM accounts`).Scan(&count); err != nil || count != 1 {
		t.Fatalf("count=%d, err=%v", count, err)
	}
	if _, err := svc.Login(ctx, "first", "initial-password", "test", "127.0.0.1"); err != nil {
		t.Fatal(err)
	}
}
