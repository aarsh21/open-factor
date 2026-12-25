package httpapi_test

import (
	"encoding/json"
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
)

func TestHealthInfoAndJSONErrors(t *testing.T) {
	env := newTestEnv(t, nil, nil)
	env.logs.Reset()

	for _, target := range []string{"/healthz", "/readyz"} {
		rec := doRequest(t, env.server, http.MethodGet, target, "", "")
		if rec.Code != http.StatusOK {
			t.Fatalf("%s status = %d", target, rec.Code)
		}
	}
	if env.logs.Len() != 0 {
		t.Fatalf("successful health checks were logged: %s", env.logs.String())
	}

	infoRec := doRequest(t, env.server, http.MethodGet, "/v1/info", "", "")
	if infoRec.Code != http.StatusOK {
		t.Fatalf("info status = %d", infoRec.Code)
	}
	var info map[string]any
	if err := json.Unmarshal(infoRec.Body.Bytes(), &info); err != nil {
		t.Fatal(err)
	}
	if info["version"] != float64(1) || !strings.HasPrefix(info["serverId"].(string), "srv_") {
		t.Fatalf("info body = %#v", info)
	}
	if accepts, _ := info["accepts"].([]any); len(accepts) != 1 || accepts[0] != "partialReps" {
		t.Fatalf("info accepts = %#v", info["accepts"])
	}
	if infoRec.Header().Get("Cache-Control") != "no-store" ||
		infoRec.Header().Get("X-Content-Type-Options") != "nosniff" ||
		infoRec.Header().Get("X-Request-Id") == "" {
		t.Fatalf("missing security/request headers: %v", infoRec.Header())
	}

	decodeError(t, doRequest(t, env.server, http.MethodGet, "/not-a-route", "", ""), http.StatusNotFound, "not_found")
	methodRec := doRequest(t, env.server, http.MethodPost, "/v1/info", "{}", "")
	decodeError(t, methodRec, http.StatusMethodNotAllowed, "method_not_allowed")
	if allow := methodRec.Header().Get("Allow"); allow != "GET" && allow != "GET, HEAD" {
		t.Fatalf("Allow = %q, want GET", allow)
	}
	deleteRec := doRequest(t, env.server, http.MethodGet, "/v1/sessions/ses_x", "", "")
	decodeError(t, deleteRec, http.StatusMethodNotAllowed, "method_not_allowed")
	if deleteRec.Header().Get("Allow") != "DELETE" {
		t.Fatalf("Allow = %q, want DELETE", deleteRec.Header().Get("Allow"))
	}
}

func TestLoginAndSessionLifecycle(t *testing.T) {
	env := newTestEnv(t, nil, nil)
	aliceID := env.addAccount(t, "Alice", "secret-password")
	env.addAccount(t, "bob", "bob-password")

	loginBody, _ := json.Marshal(map[string]string{
		"username": "alice",
		"password": "secret-password",
		"device":   "Pixel 9",
	})
	rec := doRequest(t, env.server, http.MethodPost, "/v1/sessions", string(loginBody), "")
	if rec.Code != http.StatusOK {
		t.Fatalf("login status = %d body=%s", rec.Code, rec.Body.String())
	}
	var result map[string]string
	if err := json.Unmarshal(rec.Body.Bytes(), &result); err != nil {
		t.Fatal(err)
	}
	if result["accountId"] != aliceID || !strings.HasPrefix(result["token"], "ofs_") || !strings.HasPrefix(result["sessionId"], "ses_") {
		t.Fatalf("login result = %#v", result)
	}

	listRec := doRequest(t, env.server, http.MethodGet, "/v1/sessions", "", result["token"])
	if listRec.Code != http.StatusOK {
		t.Fatalf("list sessions status = %d body=%s", listRec.Code, listRec.Body.String())
	}
	var list struct {
		Sessions []struct {
			ID        string `json:"id"`
			Device    string `json:"device"`
			CreatedAt int64  `json:"createdAt"`
		} `json:"sessions"`
	}
	if err := json.Unmarshal(listRec.Body.Bytes(), &list); err != nil {
		t.Fatal(err)
	}
	if len(list.Sessions) != 1 || list.Sessions[0].ID != result["sessionId"] || list.Sessions[0].Device != "Pixel 9" || list.Sessions[0].CreatedAt <= 0 {
		t.Fatalf("sessions = %#v", list.Sessions)
	}

	decodeError(t, doRequest(t, env.server, http.MethodGet, "/v1/sessions", "", ""), http.StatusUnauthorized, "unauthorized")
	decodeError(t, doRequest(t, env.server, http.MethodGet, "/v1/sessions", "", "ofs_invalid"), http.StatusUnauthorized, "unauthorized")

	bobLogin := login(t, env, "bob", "bob-password", "Bob Phone")
	decodeError(t, doRequest(t, env.server, http.MethodDelete, "/v1/sessions/"+result["sessionId"], "", bobLogin["token"]), http.StatusNotFound, "not_found")
	if code := doRequest(t, env.server, http.MethodGet, "/v1/sessions", "", result["token"]).Code; code != http.StatusOK {
		t.Fatalf("cross-account delete affected session: status %d", code)
	}
	deleteRec := doRequest(t, env.server, http.MethodDelete, "/v1/sessions/"+result["sessionId"], "", result["token"])
	if deleteRec.Code != http.StatusNoContent || deleteRec.Body.Len() != 0 {
		t.Fatalf("delete status=%d body=%q", deleteRec.Code, deleteRec.Body.String())
	}
	decodeError(t, doRequest(t, env.server, http.MethodGet, "/v1/sessions", "", result["token"]), http.StatusUnauthorized, "unauthorized")

	payload, _ := json.Marshal(map[string]string{"username": "alice", "password": "wrong", "device": "Pixel"})
	decodeError(t, doRequest(t, env.server, http.MethodPost, "/v1/sessions", string(payload), ""), http.StatusUnauthorized, "invalid_credentials")
	decodeError(t, doRequest(t, env.server, http.MethodPost, "/v1/sessions", `{}`, ""), http.StatusBadRequest, "invalid_request")
	decodeError(t, doRequest(t, env.server, http.MethodPost, "/v1/sessions", `{"username":`, ""), http.StatusBadRequest, "invalid_request")
	decodeError(t, doRequest(t, env.server, http.MethodPost, "/v1/sessions", `{"username":"alice","password":"pw","device":"d","extra":1}`, ""), http.StatusBadRequest, "invalid_request")
	huge := `{"username":"alice","password":"` + strings.Repeat("a", 1<<20) + `","device":"d"}`
	decodeError(t, doRequest(t, env.server, http.MethodPost, "/v1/sessions", huge, ""), http.StatusRequestEntityTooLarge, "payload_too_large")
}

func TestLoginRateLimitResponse(t *testing.T) {
	env := newTestEnv(t, func(opts *auth.Options) {
		opts.LoginUserLimiter = ratelimit.New(60, 1, time.Minute, 100)
	}, nil)
	env.addAccount(t, "alice", "pw")
	body := `{"username":"alice","password":"wrong","device":"Pixel"}`
	decodeError(t, doRequest(t, env.server, http.MethodPost, "/v1/sessions", body, ""), http.StatusUnauthorized, "invalid_credentials")
	limited := doRequest(t, env.server, http.MethodPost, "/v1/sessions", body, "")
	decodeError(t, limited, http.StatusTooManyRequests, "rate_limited")
	if limited.Header().Get("Retry-After") == "" {
		t.Fatal("rate limit response missing Retry-After")
	}
}
