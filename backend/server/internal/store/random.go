package store

import (
	"crypto/rand"
	"encoding/base64"
	"fmt"
)

func randomID(prefix string, n int) (string, error) {
	buf := make([]byte, n)
	if _, err := rand.Read(buf); err != nil {
		return "", fmt.Errorf("generate random id: %w", err)
	}
	return prefix + base64.RawURLEncoding.EncodeToString(buf), nil
}
