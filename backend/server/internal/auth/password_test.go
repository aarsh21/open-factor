package auth

import (
	"context"
	"errors"
	"strings"
	"testing"
	"time"
)

var fastParams = Params{
	Memory:      1024,
	Iterations:  1,
	Parallelism: 1,
	SaltLength:  16,
	KeyLength:   32,
}

func TestHashAndVerifyPassword(t *testing.T) {
	ctx := context.Background()
	gate := NewGate(1)
	hash, err := hashPasswordWithParams(ctx, gate, fastParams, "correct horse battery staple")
	if err != nil {
		t.Fatalf("hash password: %v", err)
	}
	if !strings.HasPrefix(hash, "$argon2id$v=19$m=1024,t=1,p=1$") {
		t.Fatalf("unexpected hash format: %s", hash)
	}
	if strings.Contains(hash, "correct horse") {
		t.Fatal("hash contains plaintext")
	}
	ok, err := VerifyPassword(ctx, gate, hash, "correct horse battery staple")
	if err != nil || !ok {
		t.Fatalf("verify correct password = %v, %v", ok, err)
	}
	ok, err = VerifyPassword(ctx, gate, hash, "wrong password")
	if err != nil {
		t.Fatalf("verify wrong password error: %v", err)
	}
	if ok {
		t.Fatal("wrong password verified")
	}
	other, err := hashPasswordWithParams(ctx, gate, fastParams, "correct horse battery staple")
	if err != nil {
		t.Fatalf("second hash: %v", err)
	}
	if other == hash {
		t.Fatal("same password produced identical hash (salt not random)")
	}
	if _, err := VerifyPassword(ctx, gate, "not-a-hash", "x"); err == nil {
		t.Fatal("malformed hash accepted")
	}
}

func TestHashGateHonorsContext(t *testing.T) {
	gate := NewGate(1)
	if err := gate.acquire(context.Background()); err != nil {
		t.Fatal(err)
	}
	defer gate.release()
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Millisecond)
	defer cancel()
	if _, err := hashPasswordWithParams(ctx, gate, fastParams, "pw"); !errors.Is(err, context.DeadlineExceeded) {
		t.Fatalf("hash gate error = %v, want deadline exceeded", err)
	}
}

func TestDummyHashIsCachedPerParams(t *testing.T) {
	a, err := dummyHashFor(fastParams)
	if err != nil {
		t.Fatal(err)
	}
	b, err := dummyHashFor(fastParams)
	if err != nil {
		t.Fatal(err)
	}
	if a != b {
		t.Fatal("dummy hash is not cached")
	}
	ok, err := VerifyPassword(context.Background(), nil, a, "unknown-account-password")
	if err != nil || ok {
		t.Fatalf("dummy hash must run verification without matching: %v, %v", ok, err)
	}
}
