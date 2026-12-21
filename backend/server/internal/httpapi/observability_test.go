package httpapi_test

import (
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/aarsh21/open-factor/backend/server/internal/httpapi"
	"github.com/aarsh21/open-factor/backend/server/internal/ratelimit"
)

func TestAccessLogsUseRoutePatternsAndNoSecrets(t *testing.T) {
	env := newTestEnv(t, nil, nil)
	env.addAccount(t, "alice", "top-secret-pw")
	env.logs.Reset()

	result := login(t, env, "alice", "top-secret-pw", "Pixel")
	infoRec := doRequest(t, env.server, http.MethodGet, "/v1/info?secret=query-secret", "", result["token"])
	if infoRec.Code != http.StatusOK {
		t.Fatalf("info status = %d", infoRec.Code)
	}
	deleteRec := doRequest(t, env.server, http.MethodDelete, "/v1/sessions/"+result["sessionId"], "", result["token"])
	if deleteRec.Code != http.StatusNoContent {
		t.Fatalf("delete status = %d", deleteRec.Code)
	}
	if rec := doRequest(t, env.server, http.MethodGet, "/healthz", "", ""); rec.Code != http.StatusOK {
		t.Fatalf("health status = %d", rec.Code)
	}

	raw := env.logs.String()
	for _, secret := range []string{
		"top-secret-pw", "alice", "query-secret", "secret=", result["token"], result["sessionId"], "Authorization", "Bearer",
	} {
		if strings.Contains(raw, secret) {
			t.Fatalf("logs leaked %q:\n%s", secret, raw)
		}
	}
	records := parseLogLines(t, raw)
	var sawInfo, sawDelete, sawLogin bool
	for _, record := range records {
		if record["route"] == "/healthz" || record["route"] == "/readyz" {
			t.Fatalf("health noise logged: %#v", record)
		}
		if record["request_id"] == "" || record["method"] == "" || record["route"] == "" || record["status"] == nil || record["latency_ms"] == nil {
			t.Fatalf("incomplete request log: %#v", record)
		}
		switch record["route"] {
		case "/v1/info":
			sawInfo = true
			if record["status"] != float64(200) || record["request_id"] != infoRec.Header().Get("X-Request-Id") {
				t.Fatalf("bad info log: %#v", record)
			}
		case "/v1/sessions/{id}":
			sawDelete = true
			if record["status"] != float64(204) || record["request_id"] != deleteRec.Header().Get("X-Request-Id") {
				t.Fatalf("bad delete log: %#v", record)
			}
		case "/v1/sessions":
			sawLogin = true
			if record["method"] != "POST" {
				t.Fatalf("unexpected /v1/sessions log: %#v", record)
			}
		}
	}
	if !sawInfo || !sawDelete || !sawLogin {
		t.Fatalf("missing expected logs: info=%v delete=%v login=%v\n%s", sawInfo, sawDelete, sawLogin, raw)
	}
}

func TestGeneralRateLimitExemptsHealth(t *testing.T) {
	env := newTestEnv(t, nil, func(opts *httpapi.Options) {
		opts.GeneralLimiter = ratelimit.New(60, 1, time.Minute, 100)
	})
	for i := 0; i < 2; i++ {
		if rec := doRequest(t, env.server, http.MethodGet, "/healthz", "", ""); rec.Code != http.StatusOK {
			t.Fatalf("health request %d status = %d", i+1, rec.Code)
		}
	}
	if rec := doRequest(t, env.server, http.MethodGet, "/v1/info", "", ""); rec.Code != http.StatusOK {
		t.Fatalf("first API request status = %d", rec.Code)
	}
	limited := doRequest(t, env.server, http.MethodGet, "/v1/info", "", "")
	decodeError(t, limited, http.StatusTooManyRequests, "rate_limited")
	if limited.Header().Get("Retry-After") == "" {
		t.Fatal("missing Retry-After on general rate limit")
	}
	if rec := doRequest(t, env.server, http.MethodGet, "/healthz", "", ""); rec.Code != http.StatusOK {
		t.Fatalf("health after limit status = %d", rec.Code)
	}
}

func TestReadyzFailsWhenDatabaseUnavailable(t *testing.T) {
	env := newTestEnv(t, nil, nil)
	if err := env.db.Close(); err != nil {
		t.Fatal(err)
	}
	decodeError(t, doRequest(t, env.server, http.MethodGet, "/readyz", "", ""), http.StatusServiceUnavailable, "not_ready")
}
