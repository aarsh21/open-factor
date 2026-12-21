package httpapi_test

import (
	"net/http"
	"strings"
	"testing"
)

func TestNoDashboardAssetsOrRedirects(t *testing.T) {
	env := newTestEnv(t, nil, nil)

	for _, target := range []string{"/", "/app.js", "/app.css"} {
		rec := doRequest(t, env.server, http.MethodGet, target, "", "")
		if rec.Code != http.StatusNotFound {
			t.Fatalf("GET %s status = %d, want 404; body=%s", target, rec.Code, rec.Body.String())
		}
		if location := rec.Header().Get("Location"); location != "" {
			t.Fatalf("GET %s redirected to %q", target, location)
		}
		if contentType := rec.Header().Get("Content-Type"); !strings.HasPrefix(contentType, "application/json") {
			t.Fatalf("GET %s Content-Type = %q, want application/json", target, contentType)
		}
		decodeError(t, rec, http.StatusNotFound, "not_found")
	}

	for _, target := range []string{"/healthz", "/readyz", "/v1/info"} {
		rec := doRequest(t, env.server, http.MethodGet, target, "", "")
		if rec.Code != http.StatusOK {
			t.Fatalf("GET %s status = %d, want 200; body=%s", target, rec.Code, rec.Body.String())
		}
	}
}
