package auth

import (
	"context"
	"crypto/rand"
	"crypto/subtle"
	"encoding/base64"
	"errors"
	"fmt"
	"strconv"
	"strings"
	"sync"

	"golang.org/x/crypto/argon2"
)

// Params are Argon2id cost parameters. Memory is in KiB.
type Params struct {
	Memory      uint32
	Iterations  uint32
	Parallelism uint8
	SaltLength  uint32
	KeyLength   uint32
}

// DefaultParams use 32 MiB and three passes, gated to fit small single-replica hosts.
var DefaultParams = Params{
	Memory:      32 * 1024,
	Iterations:  3,
	Parallelism: 2,
	SaltLength:  16,
	KeyLength:   32,
}

// Gate bounds how many Argon2 derivations can allocate memory at once.
type Gate struct {
	slots chan struct{}
}

// NewGate creates a memory gate. A non-positive limit means one slot.
func NewGate(maxConcurrent int) *Gate {
	if maxConcurrent < 1 {
		maxConcurrent = 1
	}
	return &Gate{slots: make(chan struct{}, maxConcurrent)}
}

func (g *Gate) acquire(ctx context.Context) error {
	if g == nil {
		return nil
	}
	select {
	case g.slots <- struct{}{}:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (g *Gate) release() {
	if g != nil {
		<-g.slots
	}
}

// HashPassword hashes password with Argon2id using DefaultParams.
func HashPassword(ctx context.Context, gate *Gate, password string) (string, error) {
	return hashPasswordWithParams(ctx, gate, DefaultParams, password)
}

func hashPasswordWithParams(ctx context.Context, gate *Gate, params Params, password string) (string, error) {
	if err := validateParams(params); err != nil {
		return "", err
	}
	salt := make([]byte, params.SaltLength)
	if _, err := rand.Read(salt); err != nil {
		return "", fmt.Errorf("generate password salt: %w", err)
	}
	if err := gate.acquire(ctx); err != nil {
		return "", err
	}
	defer gate.release()
	key := argon2.IDKey([]byte(password), salt, params.Iterations, params.Memory, params.Parallelism, params.KeyLength)
	return encodeHash(params, salt, key), nil
}

// VerifyPassword checks password against an encoded Argon2id hash. A malformed
// hash returns an error; a valid but non-matching password returns false, nil.
func VerifyPassword(ctx context.Context, gate *Gate, encoded, password string) (bool, error) {
	params, salt, expected, err := parseHash(encoded)
	if err != nil {
		return false, err
	}
	if err := gate.acquire(ctx); err != nil {
		return false, err
	}
	defer gate.release()
	actual := argon2.IDKey([]byte(password), salt, params.Iterations, params.Memory, params.Parallelism, uint32(len(expected)))
	return subtle.ConstantTimeCompare(actual, expected) == 1, nil
}

func validateParams(p Params) error {
	if p.Memory < 8 || p.Memory > 1024*1024 {
		return fmt.Errorf("invalid argon2 memory %d", p.Memory)
	}
	if p.Iterations < 1 || p.Iterations > 32 {
		return fmt.Errorf("invalid argon2 iterations %d", p.Iterations)
	}
	if p.Parallelism < 1 || p.Parallelism > 32 {
		return fmt.Errorf("invalid argon2 parallelism %d", p.Parallelism)
	}
	if p.SaltLength < 8 || p.SaltLength > 64 {
		return fmt.Errorf("invalid argon2 salt length %d", p.SaltLength)
	}
	if p.KeyLength < 16 || p.KeyLength > 64 {
		return fmt.Errorf("invalid argon2 key length %d", p.KeyLength)
	}
	return nil
}

func encodeHash(p Params, salt, key []byte) string {
	b64 := base64.RawStdEncoding
	return fmt.Sprintf("$argon2id$v=%d$m=%d,t=%d,p=%d$%s$%s",
		argon2.Version, p.Memory, p.Iterations, p.Parallelism,
		b64.EncodeToString(salt), b64.EncodeToString(key))
}

func parseHash(encoded string) (Params, []byte, []byte, error) {
	var p Params
	parts := strings.Split(encoded, "$")
	if len(parts) != 6 || parts[0] != "" || parts[1] != "argon2id" {
		return p, nil, nil, errors.New("unsupported password hash format")
	}
	if parts[2] != fmt.Sprintf("v=%d", argon2.Version) {
		return p, nil, nil, errors.New("unsupported argon2 version")
	}
	for _, field := range strings.Split(parts[3], ",") {
		k, v, ok := strings.Cut(field, "=")
		if !ok {
			return p, nil, nil, errors.New("invalid argon2 parameters")
		}
		n, err := strconv.ParseUint(v, 10, 32)
		if err != nil {
			return p, nil, nil, errors.New("invalid argon2 parameters")
		}
		switch k {
		case "m":
			p.Memory = uint32(n)
		case "t":
			p.Iterations = uint32(n)
		case "p":
			if n > 255 {
				return p, nil, nil, errors.New("invalid argon2 parameters")
			}
			p.Parallelism = uint8(n)
		default:
			return p, nil, nil, errors.New("invalid argon2 parameters")
		}
	}
	b64 := base64.RawStdEncoding
	salt, err := b64.DecodeString(parts[4])
	if err != nil {
		return p, nil, nil, errors.New("invalid password salt")
	}
	key, err := b64.DecodeString(parts[5])
	if err != nil {
		return p, nil, nil, errors.New("invalid password hash")
	}
	if uint32(len(salt)) < 8 || uint32(len(salt)) > 64 || len(key) < 16 || len(key) > 64 {
		return p, nil, nil, errors.New("invalid password hash length")
	}
	p.SaltLength = uint32(len(salt))
	p.KeyLength = uint32(len(key))
	if err := validateParams(p); err != nil {
		return p, nil, nil, err
	}
	return p, salt, key, nil
}

var (
	dummyMu     sync.Mutex
	dummyHashes = map[Params]string{}
)

func dummyHashFor(params Params) (string, error) {
	dummyMu.Lock()
	defer dummyMu.Unlock()
	if hash, ok := dummyHashes[params]; ok {
		return hash, nil
	}
	salt := make([]byte, params.SaltLength)
	if _, err := rand.Read(salt); err != nil {
		return "", fmt.Errorf("generate dummy salt: %w", err)
	}
	// Verification always performs one gated derivation, even for the first unknown login.
	key := make([]byte, params.KeyLength)
	hash := encodeHash(params, salt, key)
	dummyHashes[params] = hash
	return hash, nil
}
