package ratelimit

import (
	"testing"
	"time"
)

func TestBurstRefillAndRetry(t *testing.T) {
	now := time.Unix(1_700_000_000, 0)
	limiter := New(60, 2, time.Minute, 100) // one token per second, burst 2
	limiter.SetClock(func() time.Time { return now })

	if ok, _ := limiter.Allow("ip"); !ok {
		t.Fatal("first request rejected")
	}
	if ok, _ := limiter.Allow("ip"); !ok {
		t.Fatal("second request rejected")
	}
	ok, retry := limiter.Allow("ip")
	if ok {
		t.Fatal("third request allowed past burst")
	}
	if retry < time.Second || retry > time.Second+10*time.Millisecond {
		t.Fatalf("retryAfter = %v, want about 1s", retry)
	}
	now = now.Add(time.Second)
	if ok, _ := limiter.Allow("ip"); !ok {
		t.Fatal("request not allowed after refill")
	}
	now = now.Add(10 * time.Second)
	if ok, _ := limiter.Allow("ip"); !ok {
		t.Fatal("refilled first token rejected")
	}
	if ok, _ := limiter.Allow("ip"); !ok {
		t.Fatal("refilled second token rejected")
	}
	if ok, _ := limiter.Allow("ip"); ok {
		t.Fatal("burst exceeded after long idle")
	}
}

func TestBoundedKeysAndIdleEviction(t *testing.T) {
	now := time.Unix(1_700_000_000, 0)
	limiter := New(60, 1, time.Minute, 3)
	limiter.SetClock(func() time.Time { return now })
	for i := 0; i < 20; i++ {
		limiter.Allow("key-" + string(rune('a'+i)))
	}
	if got := limiter.Len(); got > 3 {
		t.Fatalf("limiter tracked %d keys, want <= 3", got)
	}
	now = now.Add(2 * time.Minute)
	limiter.Allow("new-key")
	if got := limiter.Len(); got != 1 {
		t.Fatalf("idle buckets not evicted: len=%d", got)
	}
}
