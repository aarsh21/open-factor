package auth

import (
	"context"
	"encoding/base64"
	"errors"
	"strings"
)

// Bootstrap supports one unattended install on a host without a terminal.
// Input is base64(username:PHC-verifier), never a plaintext password. Even if
// the operator forgets to unset the variable, it cannot add or reset users.
func (s *Service) Bootstrap(ctx context.Context, seed string) error {
	if seed == "" {
		return nil
	}
	invalid := errors.New("invalid initial account verifier")
	if len(seed) > 1024 {
		return invalid
	}
	data, err := base64.StdEncoding.DecodeString(seed)
	if err != nil {
		return invalid
	}
	username, verifier, ok := strings.Cut(string(data), ":")
	if !ok || ValidateUsername(username) != nil {
		return invalid
	}
	params, _, _, err := parseHash(verifier)
	if err != nil || params != DefaultParams {
		return invalid
	}
	id, err := randomID("acc_", 16)
	if err != nil {
		return err
	}
	now := s.now().UnixMilli()
	_, err = s.db.ExecContext(ctx, `INSERT INTO accounts(id, username, password_hash, created_at, updated_at)
		SELECT ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM accounts)`, id, username, verifier, now, now)
	return err
}
