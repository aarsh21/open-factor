package auth

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"net/http"
)

// Login verifies credentials, creates an expiring random session and returns
// its bearer token once. Only the token hash is stored.
func (s *Service) Login(ctx context.Context, username, password, device, clientIP string) (LoginResult, error) {
	if ok, wait := s.ipLimiter.Allow(normalizeClientIP(clientIP)); !ok {
		return LoginResult{}, &RateLimitError{RetryAfter: wait}
	}
	if ok, wait := s.userLimiter.Allow(limiterUsernameKey(username)); !ok {
		return LoginResult{}, &RateLimitError{RetryAfter: wait}
	}
	if err := ValidateUsername(username); err != nil {
		return LoginResult{}, err
	}
	if err := ValidatePassword(password); err != nil {
		return LoginResult{}, err
	}
	device, err := normalizeDevice(device)
	if err != nil {
		return LoginResult{}, err
	}

	var accountID, storedHash string
	err = s.db.QueryRowContext(ctx, `SELECT id, password_hash FROM accounts WHERE username = ? COLLATE NOCASE`, username).Scan(&accountID, &storedHash)
	if errors.Is(err, sql.ErrNoRows) {
		// Perform the same expensive derivation for unknown users so timing does
		// not reveal whether an account exists.
		dummy, dummyErr := dummyHashFor(s.params)
		if dummyErr != nil {
			return LoginResult{}, fmt.Errorf("prepare password verification: %w", dummyErr)
		}
		if _, verifyErr := VerifyPassword(ctx, s.gate, dummy, password); verifyErr != nil {
			if errors.Is(verifyErr, context.Canceled) || errors.Is(verifyErr, context.DeadlineExceeded) {
				return LoginResult{}, ErrBusy
			}
			return LoginResult{}, fmt.Errorf("verify dummy password: %w", verifyErr)
		}
		return LoginResult{}, ErrInvalidCredentials
	}
	if err != nil {
		return LoginResult{}, fmt.Errorf("lookup account: %w", err)
	}

	ok, err := VerifyPassword(ctx, s.gate, storedHash, password)
	if err != nil {
		if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
			return LoginResult{}, ErrBusy
		}
		s.logger.Error("stored credential could not be verified", "error", err)
		return LoginResult{}, ErrInvalidCredentials
	}
	if !ok {
		return LoginResult{}, ErrInvalidCredentials
	}

	token, err := randomID(tokenPrefix, 32)
	if err != nil {
		return LoginResult{}, err
	}
	sessionID, err := randomID("ses_", 16)
	if err != nil {
		return LoginResult{}, err
	}
	now := s.now()
	nowMs := now.UnixMilli()
	expiresMs := now.Add(s.sessionTTL).UnixMilli()

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return LoginResult{}, fmt.Errorf("begin session creation: %w", err)
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM sessions WHERE expires_at <= ?`, nowMs); err != nil {
		tx.Rollback()
		return LoginResult{}, fmt.Errorf("prune expired sessions: %w", err)
	}
	if _, err := tx.ExecContext(ctx,
		`INSERT INTO sessions(id, account_id, token_hash, device, created_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)`,
		sessionID, accountID, hashToken(token), device, nowMs, expiresMs); err != nil {
		tx.Rollback()
		return LoginResult{}, fmt.Errorf("create session: %w", err)
	}
	if _, err := tx.ExecContext(ctx,
		`DELETE FROM sessions
		 WHERE account_id = ? AND id NOT IN (
		   SELECT id FROM sessions WHERE account_id = ? ORDER BY created_at DESC, id DESC LIMIT ?
		 )`, accountID, accountID, s.maxSessions); err != nil {
		tx.Rollback()
		return LoginResult{}, fmt.Errorf("bound account sessions: %w", err)
	}
	if err := tx.Commit(); err != nil {
		return LoginResult{}, fmt.Errorf("commit session: %w", err)
	}
	return LoginResult{Token: token, SessionID: sessionID, AccountID: accountID}, nil
}

// AuthenticateRequest returns the account and session for a bearer token.
func (s *Service) AuthenticateRequest(r *http.Request) (Identity, error) {
	token, ok := bearerToken(r)
	if !ok {
		return Identity{}, ErrUnauthenticated
	}
	nowMs := s.now().UnixMilli()
	var id Identity
	err := s.db.QueryRowContext(r.Context(),
		`SELECT id, account_id FROM sessions WHERE token_hash = ? AND expires_at > ?`,
		hashToken(token), nowMs).Scan(&id.SessionID, &id.AccountID)
	if errors.Is(err, sql.ErrNoRows) {
		return Identity{}, ErrUnauthenticated
	}
	if err != nil {
		if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
			return Identity{}, err
		}
		s.logger.Error("session lookup failed", "error", err)
		return Identity{}, fmt.Errorf("lookup session: %w", err)
	}
	return id, nil
}

// AccountID is the adapter for syncapi: it returns the authenticated account
// ID or an empty string when the request has no valid session.
func (s *Service) AccountID(r *http.Request) string {
	identity, err := s.AuthenticateRequest(r)
	if err != nil {
		return ""
	}
	return identity.AccountID
}

// ListSessions returns unexpired sessions for one account.
func (s *Service) ListSessions(ctx context.Context, accountID string) ([]Session, error) {
	nowMs := s.now().UnixMilli()
	rows, err := s.db.QueryContext(ctx,
		`SELECT id, device, created_at FROM sessions
		 WHERE account_id = ? AND expires_at > ?
		 ORDER BY created_at DESC, id DESC`, accountID, nowMs)
	if err != nil {
		return nil, fmt.Errorf("list sessions: %w", err)
	}
	defer rows.Close()
	sessions := make([]Session, 0)
	for rows.Next() {
		var session Session
		if err := rows.Scan(&session.ID, &session.Device, &session.CreatedAt); err != nil {
			return nil, fmt.Errorf("scan session: %w", err)
		}
		sessions = append(sessions, session)
	}
	if err := rows.Err(); err != nil {
		return nil, fmt.Errorf("iterate sessions: %w", err)
	}
	return sessions, nil
}

// RevokeSession deletes one account-scoped session. It returns false when the
// session does not exist for this account.
func (s *Service) RevokeSession(ctx context.Context, accountID, sessionID string) (bool, error) {
	if sessionID == "" || len(sessionID) > 256 {
		return false, nil
	}
	res, err := s.db.ExecContext(ctx,
		`DELETE FROM sessions WHERE id = ? AND account_id = ?`, sessionID, accountID)
	if err != nil {
		return false, fmt.Errorf("revoke session: %w", err)
	}
	affected, err := res.RowsAffected()
	if err != nil {
		return false, fmt.Errorf("read revoked session count: %w", err)
	}
	return affected > 0, nil
}
