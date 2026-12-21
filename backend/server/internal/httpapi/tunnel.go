package httpapi

import (
	"encoding/json"
	"net/http"
	"strings"
)

// TunnelOrigin is only for a private origin behind cloudflared. Never publish
// the origin port: a visitor header by itself cannot authenticate a proxy.
func TunnelOrigin(host string, next http.Handler) http.Handler {
	if host == "" {
		return next
	}
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		// Docker health probes originate locally without any proxy headers.
		if r.URL.Path == "/healthz" || r.URL.Path == "/readyz" {
			next.ServeHTTP(w, r)
			return
		}
		var visitor struct {
			Scheme string `json:"scheme"`
		}
		if !strings.EqualFold(r.Host, host) || json.Unmarshal([]byte(r.Header.Get("CF-Visitor")), &visitor) != nil {
			writeError(w, http.StatusForbidden, "private_origin")
			return
		}
		if visitor.Scheme != "https" {
			// Never redirect credentials or replay a cleartext POST. Drop query parameters.
			if visitor.Scheme == "http" && (r.Method == http.MethodGet || r.Method == http.MethodHead) {
				w.Header().Set("Location", "https://"+host+r.URL.EscapedPath())
				w.WriteHeader(http.StatusPermanentRedirect)
				return
			}
			writeError(w, http.StatusForbidden, "https_required")
			return
		}
		w.Header().Set("Strict-Transport-Security", "max-age=31536000")
		next.ServeHTTP(w, r)
	})
}
