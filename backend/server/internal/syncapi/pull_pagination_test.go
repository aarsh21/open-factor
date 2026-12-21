package syncapi_test

import (
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"testing"
)

func TestPaginationCompactionAndMonotonicCursor(t *testing.T) {
	h := newAPIHarness(t)
	gen := h.generation("alice")
	ops := make([]testPushOperation, 0, 9)
	for i := 1; i <= 9; i++ {
		id := fmt.Sprintf("w-%02d", i)
		ops = append(ops, testPushOperation{
			OpID: "create-" + id, ID: id, BaseVersion: 0, Workout: makeWorkout(id, float64(i), ""),
		})
	}
	code, resp, raw := h.push("alice", gen, ops...)
	if code != http.StatusOK || len(resp.Results) != 9 {
		t.Fatalf("seed push = %d %s", code, raw)
	}

	// Update w-02 to the end, then delete w-01 at the newest position.
	code, _, raw = h.push("alice", gen, testPushOperation{
		OpID: "update-w02", ID: "w-02", BaseVersion: 1,
		Workout: makeWorkout("w-02", 22, "updated"),
	})
	if code != http.StatusOK {
		t.Fatalf("update w02 = %d %s", code, raw)
	}
	code, _, raw = h.push("alice", gen, testPushOperation{
		OpID: "delete-w01", ID: "w-01", BaseVersion: 1, Workout: nil,
	})
	if code != http.StatusOK {
		t.Fatalf("delete w01 = %d %s", code, raw)
	}

	var collected []testPullChange
	var positions []int64
	after := int64(0)
	for pages := 0; ; pages++ {
		if pages > 20 {
			t.Fatal("pagination did not terminate")
		}
		page := h.pull("alice", gen, after, 2)
		if len(page.Changes) > 2 {
			t.Fatalf("page returned %d changes, want <= 2", len(page.Changes))
		}
		if page.More && len(page.Changes) != 2 {
			t.Fatalf("more=true with short page: %+v", page)
		}
		if len(page.Changes) > 0 && page.Cursor <= after {
			t.Fatalf("cursor not strictly increasing across page: %d -> %d", after, page.Cursor)
		}
		if len(page.Changes) == 0 && page.Cursor != after {
			t.Fatalf("empty page changed cursor: %d -> %d", after, page.Cursor)
		}
		for _, change := range page.Changes {
			collected = append(collected, change)
		}
		positions = append(positions, page.Cursor)
		after = page.Cursor
		if !page.More {
			break
		}
	}
	if len(collected) != 9 {
		t.Fatalf("collected %d latest records, want 9: %+v", len(collected), collected)
	}
	// Expected order by latest change position:
	// w03..w09 (oldest remaining creation positions), w02 update, w01 deletion.
	wantIDs := []string{"w-03", "w-04", "w-05", "w-06", "w-07", "w-08", "w-09", "w-02", "w-01"}
	for i, want := range wantIDs {
		if collected[i].ID != want {
			t.Fatalf("change %d id = %s, want %s (all=%+v)", i, collected[i].ID, want, collected)
		}
	}
	if collected[7].ID != "w-02" || collected[7].Version != 2 ||
		strings.TrimSpace(string(collected[7].Workout)) == "null" {
		t.Fatalf("w-02 latest change wrong: %+v", collected[7])
	}
	if collected[8].ID != "w-01" || collected[8].Version != 2 ||
		strings.TrimSpace(string(collected[8].Workout)) != "null" {
		t.Fatalf("w-01 deletion marker wrong: %+v", collected[8])
	}
	// Latest pull never returns stale versions or duplicates.
	seen := map[string]bool{}
	for _, change := range collected {
		if seen[change.ID] {
			t.Fatalf("duplicate workout in compacted pull: %s", change.ID)
		}
		seen[change.ID] = true
	}
	for i := 1; i < len(positions); i++ {
		if positions[i] <= positions[i-1] && positions[i] != positions[len(positions)-1] {
			t.Fatalf("non-monotonic cursor positions: %v", positions)
		}
	}

	// Empty final page keeps cursor stable.
	final := h.pull("alice", gen, after, 16)
	if len(final.Changes) != 0 || final.More || final.Cursor != after {
		t.Fatalf("final empty page = %+v, want cursor %d", final, after)
	}
	// A future cursor is invalid.
	rec := h.request("alice", http.MethodGet, h.pullPath(gen, after+1, 16), nil)
	requireAPIError(t, rec, http.StatusConflict)

	// Large limit is clamped/bounded rather than returning unbounded memory.
	rec = h.request("alice", http.MethodGet, h.pullPath(gen, 0, 100000), nil)
	if rec.Code != http.StatusOK {
		t.Fatalf("large limit status = %d: %s", rec.Code, rec.Body.String())
	}
	var bounded testPullResponse
	if err := json.Unmarshal(rec.Body.Bytes(), &bounded); err != nil {
		t.Fatal(err)
	}
	if len(bounded.Changes) > 100 {
		t.Fatalf("large limit returned %d changes, want bounded <= 100", len(bounded.Changes))
	}
}
func TestPullQueryUsesIndex(t *testing.T) {
	h := newAPIHarness(t)
	rows, err := h.db.Query(`EXPLAIN QUERY PLAN
		SELECT workout_id, version, workout, change_pos
		FROM sync_records
		WHERE account_id = ? AND change_pos > ?
		ORDER BY change_pos ASC
		LIMIT ?`, "alice", 0, 17)
	if err != nil {
		t.Fatalf("explain: %v", err)
	}
	defer rows.Close()
	var plan strings.Builder
	for rows.Next() {
		var id, parent, notused int
		var detail string
		if err := rows.Scan(&id, &parent, &notused, &detail); err != nil {
			t.Fatal(err)
		}
		plan.WriteString(detail)
		plan.WriteByte('\n')
	}
	if !strings.Contains(plan.String(), "sync_records_account_pos") {
		t.Fatalf("pull query does not use account position index:\n%s", plan.String())
	}
}

func seedWorkouts(b *testing.B, h *apiHarness, gen string, count int) {
	b.Helper()
	for start := 0; start < count; start += 32 {
		end := start + 32
		if end > count {
			end = count
		}
		ops := make([]testPushOperation, 0, end-start)
		for i := start; i < end; i++ {
			id := fmt.Sprintf("perf-%04d", i)
			ops = append(ops, testPushOperation{
				OpID: "perf-op-" + id, ID: id, BaseVersion: 0,
				Workout: makeWorkout(id, float64(i%200), ""),
			})
		}
		rec := h.request("perf-account", http.MethodPost, "/v1/sync/push", testPushRequest{
			Generation: gen,
			Operations: ops,
		})
		if rec.Code != http.StatusOK {
			b.Fatalf("seed push status %d: %s", rec.Code, rec.Body.String())
		}
	}
}

func BenchmarkPullPagination(b *testing.B) {
	h := newAPIHarness(b)
	gen := h.generation("perf-account")
	seedWorkouts(b, h, gen, 512)

	b.ResetTimer()
	for i := 0; i < b.N; i++ {
		after := int64(0)
		for {
			rec := h.request("perf-account", http.MethodGet, h.pullPath(gen, after, 64), nil)
			if rec.Code != http.StatusOK {
				b.Fatalf("pull status %d: %s", rec.Code, rec.Body.String())
			}
			var page testPullResponse
			if err := json.Unmarshal(rec.Body.Bytes(), &page); err != nil {
				b.Fatal(err)
			}
			if len(page.Changes) > 64 {
				b.Fatalf("oversized page: %d", len(page.Changes))
			}
			after = page.Cursor
			if !page.More {
				break
			}
		}
	}
}
