package httpapi

import (
	"context"
	"errors"
	"net/http"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
)

type statusResponse struct {
	Status string `json:"status"`
}

type infoResponse struct {
	ServerID string   `json:"serverId"`
	Version  int      `json:"version"`
	Accepts  []string `json:"accepts"`
}

// Fields added to v1 after its first release. A phone sends one only to a server that lists it,
// because servers refuse fields they do not know.
var acceptedAdditions = []string{"partialReps"}

type loginRequest struct {
	Username string `json:"username"`
	Password string `json:"password"`
	Device   string `json:"device"`
}

type loginResponse struct {
	Token     string `json:"token"`
	SessionID string `json:"sessionId"`
	AccountID string `json:"accountId"`
}

type sessionResponse struct {
	ID        string `json:"id"`
	Device    string `json:"device"`
	CreatedAt int64  `json:"createdAt"`
}

type sessionListResponse struct {
	Sessions []sessionResponse `json:"sessions"`
}

func (s *Server) handleHealthz(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, statusResponse{Status: "ok"})
}

func (s *Server) handleReadyz(w http.ResponseWriter, r *http.Request) {
	ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
	defer cancel()
	var one int
	if err := s.db.QueryRowContext(ctx, `SELECT 1`).Scan(&one); err != nil {
		s.logger.Warn("readiness check failed", "request_id", requestIDFrom(r), "error", err)
		writeError(w, http.StatusServiceUnavailable, "not_ready")
		return
	}
	writeJSON(w, http.StatusOK, statusResponse{Status: "ok"})
}

func (s *Server) handleInfo(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, infoResponse{ServerID: s.serverID, Version: 1, Accepts: acceptedAdditions})
}

func (s *Server) handleCreateSession(w http.ResponseWriter, r *http.Request) {
	var req loginRequest
	if err := decodeJSONBody(w, r, &req); err != nil {
		writeDecodeError(w, err)
		return
	}
	result, err := s.auth.Login(r.Context(), req.Username, req.Password, req.Device, clientIP(r))
	if err != nil {
		var limitErr *auth.RateLimitError
		switch {
		case errors.Is(err, auth.ErrInvalidUsername),
			errors.Is(err, auth.ErrInvalidPassword),
			errors.Is(err, auth.ErrInvalidDevice):
			writeError(w, http.StatusBadRequest, "invalid_request")
		case errors.Is(err, auth.ErrInvalidCredentials):
			writeError(w, http.StatusUnauthorized, "invalid_credentials")
		case errors.As(err, &limitErr):
			setRetryAfter(w.Header(), limitErr.RetryAfter)
			writeError(w, http.StatusTooManyRequests, "rate_limited")
		case errors.Is(err, auth.ErrBusy), errors.Is(err, context.DeadlineExceeded):
			writeError(w, http.StatusServiceUnavailable, "server_busy")
		case errors.Is(err, context.Canceled):
			writeError(w, http.StatusServiceUnavailable, "server_busy")
		default:
			s.logger.Error("login failed", "request_id", requestIDFrom(r), "error", err)
			writeError(w, http.StatusInternalServerError, "internal_error")
		}
		return
	}
	writeJSON(w, http.StatusOK, loginResponse{
		Token:     result.Token,
		SessionID: result.SessionID,
		AccountID: result.AccountID,
	})
}

func (s *Server) handleListSessions(w http.ResponseWriter, r *http.Request) {
	identity, ok := s.requireAccount(w, r)
	if !ok {
		return
	}
	sessions, err := s.auth.ListSessions(r.Context(), identity.AccountID)
	if err != nil {
		s.logger.Error("list sessions failed", "request_id", requestIDFrom(r), "error", err)
		writeError(w, http.StatusInternalServerError, "internal_error")
		return
	}
	resp := sessionListResponse{Sessions: make([]sessionResponse, 0, len(sessions))}
	for _, session := range sessions {
		resp.Sessions = append(resp.Sessions, sessionResponse{
			ID:        session.ID,
			Device:    session.Device,
			CreatedAt: session.CreatedAt,
		})
	}
	writeJSON(w, http.StatusOK, resp)
}

func (s *Server) handleDeleteSession(w http.ResponseWriter, r *http.Request) {
	identity, ok := s.requireAccount(w, r)
	if !ok {
		return
	}
	sessionID := r.PathValue("id")
	removed, err := s.auth.RevokeSession(r.Context(), identity.AccountID, sessionID)
	if err != nil {
		s.logger.Error("revoke session failed", "request_id", requestIDFrom(r), "error", err)
		writeError(w, http.StatusInternalServerError, "internal_error")
		return
	}
	if !removed {
		writeError(w, http.StatusNotFound, "not_found")
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) requireAccount(w http.ResponseWriter, r *http.Request) (auth.Identity, bool) {
	identity, err := s.auth.AuthenticateRequest(r)
	if errors.Is(err, auth.ErrUnauthenticated) {
		writeError(w, http.StatusUnauthorized, "unauthorized")
		return auth.Identity{}, false
	}
	if err != nil {
		if errors.Is(err, context.Canceled) || errors.Is(err, context.DeadlineExceeded) {
			writeError(w, http.StatusServiceUnavailable, "server_busy")
			return auth.Identity{}, false
		}
		writeError(w, http.StatusInternalServerError, "internal_error")
		return auth.Identity{}, false
	}
	return identity, true
}
