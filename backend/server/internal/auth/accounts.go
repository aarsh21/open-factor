package auth

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"strings"
)

// AddAccount creates an account for console provisioning. There is no public
// signup path.
func (s *Service) AddAccount(ctx context.Context, username, password string) (string, error) {
	if err := ValidateUsername(username); err != nil {
		return "", err
	}
	if err := ValidatePassword(password); err != nil {
		return "", err
	}
	var exists int
	err := s.db.QueryRowContext(ctx, `SELECT 1 FROM accounts WHERE username = ? COLLATE NOCASE`, username).Scan(&exists)
	if err == nil {
		return "", ErrUsernameTaken
	}
	if !errors.Is(err, sql.ErrNoRows) {
		return "", fmt.Errorf("check existing account: %w", err)
	}

	hash, err := hashPasswordWithParams(ctx, s.gate, s.params, password)
	if err != nil {
		if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
			return "", ErrBusy
		}
		return "", fmt.Errorf("hash password: %w", err)
	}
	id, err := randomID("acc_", 16)
	if err != nil {
		return "", err
	}
	now := s.now().UnixMilli()
	if _, err := s.db.ExecContext(ctx,
		`INSERT INTO accounts(id, username, password_hash, created_at, updated_at) VALUES (?, ?, ?, ?, ?)`,
		id, username, hash, now, now); err != nil {
		if strings.Contains(strings.ToLower(err.Error()), "unique") {
			return "", ErrUsernameTaken
		}
		return "", fmt.Errorf("create account: %w", err)
	}
	return id, nil
}

// SetPassword updates an account password and revokes every existing session.
func (s *Service) SetPassword(ctx context.Context, username, password string) error {
	if err := ValidateUsername(username); err != nil {
		return err
	}
	if err := ValidatePassword(password); err != nil {
		return err
	}
	var accountID string
	err := s.db.QueryRowContext(ctx, `SELECT id FROM accounts WHERE username = ? COLLATE NOCASE`, username).Scan(&accountID)
	if errors.Is(err, sql.ErrNoRows) {
		return ErrAccountNotFound
	}
	if err != nil {
		return fmt.Errorf("lookup account: %w", err)
	}
	hash, err := hashPasswordWithParams(ctx, s.gate, s.params, password)
	if err != nil {
		if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
			return ErrBusy
		}
		return fmt.Errorf("hash password: %w", err)
	}
	now := s.now().UnixMilli()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return fmt.Errorf("begin password update: %w", err)
	}
	if _, err := tx.ExecContext(ctx, `UPDATE accounts SET password_hash = ?, updated_at = ? WHERE id = ?`, hash, now, accountID); err != nil {
		tx.Rollback()
		return fmt.Errorf("update password: %w", err)
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM sessions WHERE account_id = ?`, accountID); err != nil {
		tx.Rollback()
		return fmt.Errorf("revoke sessions: %w", err)
	}
	if err := tx.Commit(); err != nil {
		return fmt.Errorf("commit password update: %w", err)
	}
	return nil
}
