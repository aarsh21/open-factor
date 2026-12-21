// Package ratelimit implements a small, bounded in-memory token bucket.
package ratelimit

import (
	"math"
	"sync"
	"time"
)

const (
	defaultMaxKeys = 10_000
	defaultIdleTTL = 30 * time.Minute
)

// Limiter allows a burst of requests and then refills at a fixed rate.
// Keys are bounded so an untrusted remote address cannot grow memory forever.
type Limiter struct {
	mu       sync.Mutex
	buckets  map[string]*bucket
	rate     float64 // tokens per second
	burst    float64
	idleTTL  time.Duration
	maxKeys  int
	now      func() time.Time
	lastScan time.Time
}

type bucket struct {
	tokens float64
	last   time.Time
	seen   time.Time
}

// New creates a limiter allowing perMinute requests with a burst.
func New(perMinute int, burst int, idleTTL time.Duration, maxKeys int) *Limiter {
	if perMinute < 1 {
		perMinute = 1
	}
	if burst < 1 {
		burst = 1
	}
	if idleTTL <= 0 {
		idleTTL = defaultIdleTTL
	}
	if maxKeys <= 0 {
		maxKeys = defaultMaxKeys
	}
	return &Limiter{
		buckets: make(map[string]*bucket),
		rate:    float64(perMinute) / 60.0,
		burst:   float64(burst),
		idleTTL: idleTTL,
		maxKeys: maxKeys,
		now:     time.Now,
	}
}

// Allow consumes a token for key. When allowed is false, retryAfter is the
// minimum time until the next token is available.
func (l *Limiter) Allow(key string) (allowed bool, retryAfter time.Duration) {
	l.mu.Lock()
	defer l.mu.Unlock()

	now := l.now()
	b, ok := l.buckets[key]
	if !ok {
		if len(l.buckets) >= l.maxKeys {
			l.evictLocked(now)
		}
		b = &bucket{tokens: l.burst, last: now, seen: now}
		l.buckets[key] = b
	}

	elapsed := now.Sub(b.last).Seconds()
	if elapsed > 0 {
		b.tokens = math.Min(l.burst, b.tokens+elapsed*l.rate)
		b.last = now
	}
	b.seen = now

	if b.tokens >= 1 {
		b.tokens--
		return true, 0
	}
	missing := 1 - b.tokens
	seconds := missing / l.rate
	if seconds < 0 {
		seconds = 0
	}
	return false, time.Duration(math.Ceil(seconds*1000)) * time.Millisecond
}

func (l *Limiter) evictLocked(now time.Time) {
	// Drop idle buckets first. Scanning at most maxKeys entries only happens
	// when the table is full, which keeps the common path cheap.
	cutoff := now.Add(-l.idleTTL)
	for k, b := range l.buckets {
		if b.seen.Before(cutoff) {
			delete(l.buckets, k)
		}
	}
	if len(l.buckets) < l.maxKeys {
		return
	}
	var oldestKey string
	var oldest time.Time
	for k, b := range l.buckets {
		if oldestKey == "" || b.seen.Before(oldest) {
			oldestKey, oldest = k, b.seen
		}
	}
	if oldestKey != "" {
		delete(l.buckets, oldestKey)
	}
}

// Len reports the number of tracked keys (used by tests).
func (l *Limiter) Len() int {
	l.mu.Lock()
	defer l.mu.Unlock()
	return len(l.buckets)
}

// SetClock replaces the time source. It is intended for tests.
func (l *Limiter) SetClock(now func() time.Time) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if now != nil {
		l.now = now
	}
}
