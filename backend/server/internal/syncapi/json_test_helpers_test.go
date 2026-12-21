package syncapi_test

import (
	"bytes"
	"encoding/json"
	"net/http/httptest"
	"strings"
	"testing"
)

func apiDecodeJSON(tb testing.TB, raw []byte) any {
	tb.Helper()
	dec := json.NewDecoder(bytes.NewReader(raw))
	dec.UseNumber()
	var value any
	if err := dec.Decode(&value); err != nil {
		tb.Fatalf("decode json: %v raw=%s", err, raw)
	}
	return normalizeJSONNumbers(value)
}

func normalizeJSONNumbers(value any) any {
	switch typed := value.(type) {
	case map[string]any:
		out := make(map[string]any, len(typed))
		for key, item := range typed {
			out[key] = normalizeJSONNumbers(item)
		}
		return out
	case []any:
		out := make([]any, len(typed))
		for i, item := range typed {
			out[i] = normalizeJSONNumbers(item)
		}
		return out
	case json.Number:
		number, err := typed.Float64()
		if err != nil {
			panic(err)
		}
		return number
	default:
		return value
	}
}

func apiNormalizeValue(tb testing.TB, value any) any {
	tb.Helper()
	return apiDecodeJSON(tb, mustJSON(tb, value))
}

func apiCloneJSONMap(tb testing.TB, source map[string]any) map[string]any {
	tb.Helper()
	raw, err := json.Marshal(source)
	if err != nil {
		tb.Fatalf("clone marshal: %v", err)
	}
	decoded, ok := apiDecodeJSON(tb, raw).(map[string]any)
	if !ok {
		tb.Fatalf("clone is not a map")
	}
	return decoded
}

func requireAPIError(tb testing.TB, rec *httptest.ResponseRecorder, status int) {
	tb.Helper()
	if rec.Code != status {
		tb.Fatalf("status = %d, want %d; body = %s", rec.Code, status, rec.Body.String())
	}
	var body map[string]any
	if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil {
		tb.Fatalf("error body not JSON: %v; body=%s", err, rec.Body.String())
	}
	code, ok := body["error"].(string)
	if !ok || strings.TrimSpace(code) == "" {
		tb.Fatalf("missing machine error code: %s", rec.Body.String())
	}
}
func mustJSON(tb testing.TB, value any) []byte {
	tb.Helper()
	raw, err := json.Marshal(value)
	if err != nil {
		tb.Fatalf("marshal: %v", err)
	}
	return raw
}
