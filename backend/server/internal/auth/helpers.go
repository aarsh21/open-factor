package auth

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"net/http"
	"strings"
)

func normalizeDevice(device string) (string, error) {
	device = strings.TrimSpace(device)
	if device == "" {
		device = "Unknown device"
	}
	if len(device) > maxDeviceBytes {
		return "", ErrInvalidDevice
	}
	return device, nil
}

func normalizeClientIP(ip string) string {
	ip = strings.TrimSpace(ip)
	if ip == "" {
		return "unknown"
	}
	if len(ip) > 128 {
		ip = ip[:128]
	}
	return ip
}

func limiterUsernameKey(username string) string {
	key := strings.ToLower(strings.TrimSpace(username))
	if len(key) > 256 {
		key = key[:256]
	}
	return key
}

func randomID(prefix string, n int) (string, error) {
	buf := make([]byte, n)
	if _, err := rand.Read(buf); err != nil {
		return "", fmt.Errorf("generate random identifier: %w", err)
	}
	return prefix + base64.RawURLEncoding.EncodeToString(buf), nil
}

func hashToken(token string) string {
	sum := sha256.Sum256([]byte(token))
	return hex.EncodeToString(sum[:])
}

func bearerToken(r *http.Request) (string, bool) {
	values := r.Header.Values("Authorization")
	if len(values) != 1 {
		return "", false
	}
	parts := strings.Fields(values[0])
	if len(parts) != 2 || !strings.EqualFold(parts[0], "Bearer") {
		return "", false
	}
	token := parts[1]
	if len(token) < 8 || len(token) > 512 || !strings.HasPrefix(token, tokenPrefix) {
		return "", false
	}
	return token, true
}
