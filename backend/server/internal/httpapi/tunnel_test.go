package httpapi

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestPrivateTunnelOrigin(t *testing.T) {
	app := TunnelOrigin("fit.example.com", http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(204) }))
	for _, tc := range []struct {
		method, path, header string
		want                 int
	}{
		{"GET", "/", `{"scheme":"https"}`, 204},
		{"GET", "/", "", 403},
		{"GET", "/", `{"scheme":"http"}`, 308},
		{"POST", "/v1/sessions", `{"scheme":"http"}`, 403},
		{"GET", "/readyz", "", 204},
	} {
		req := httptest.NewRequest(tc.method, "http://fit.example.com"+tc.path+"?secret=hidden", nil)
		req.Header.Set("CF-Visitor", tc.header)
		rec := httptest.NewRecorder()
		app.ServeHTTP(rec, req)
		if rec.Code != tc.want {
			t.Errorf("%v: got %d", tc, rec.Code)
		}
		if tc.want == 308 && rec.Header().Get("Location") != "https://fit.example.com/" {
			t.Fatal("unsafe redirect")
		}
	}
}
