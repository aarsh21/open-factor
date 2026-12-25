package syncapi_test

func makeWorkout(id string, weight any, notes string) map[string]any {
	return map[string]any{
		"id":               id,
		"name":             "Workout " + id,
		"startedAt":        int64(1767225600000),
		"finishedAt":       int64(1767229200000),
		"restUntil":        int64(1767229200000),
		"pausedDurationMs": int64(0),
		"exercises": []any{
			map[string]any{
				"id":                   "entry-" + id,
				"exerciseId":           "bench-press",
				"exerciseName":         "Bench Press",
				"sets":                 []any{makeSet("set-"+id, weight)},
				"notes":                "",
				"reviewedEffortSetIds": []any{},
			},
		},
		"notes": notes,
	}
}

func makeSet(id string, weight any) map[string]any {
	return map[string]any{
		"id":        id,
		"weightKg":  weight,
		"reps":      8,
		"completed": true,
		"warmup":    false,
		"kind":      "STANDARD",
	}
}

func makeRichWorkout(id string) map[string]any {
	return map[string]any{
		"id":                 id,
		"name":               "Rich workout",
		"startedAt":          int64(1767225600000),
		"finishedAt":         int64(1767229200123),
		"restUntil":          int64(1767229200123),
		"programId":          "program-1",
		"selectedExerciseId": "entry-bench",
		"pausedAt":           nil,
		"pausedDurationMs":   int64(1234),
		"programDayId":       "day-a",
		"programCycle":       int64(2),
		"gymId":              nil,
		"routineId":          "routine-1",
		"effortPrompts": []any{
			map[string]any{"exerciseId": "entry-bench", "afterRest": true},
		},
		"exercises": []any{
			map[string]any{
				"id":           "entry-bench",
				"exerciseId":   "dumbbell-bench-press",
				"exerciseName": nil,
				"sets": []any{
					map[string]any{
						"id": "set-warmup", "weightKg": 20.0, "reps": 10,
						"rir": nil, "completed": true, "warmup": true,
						"targetRepsMin": 10, "targetRepsMax": 12, "targetRir": 5,
						"kind": "STANDARD",
					},
					map[string]any{
						"id": "set-left", "weightKg": 32.5, "reps": 8,
						"rir": 2, "partialReps": 3, "completed": true, "warmup": false,
						"assistanceKg": 1.25, "kind": "STANDARD", "side": "LEFT",
					},
					map[string]any{
						"id": "set-right", "weightKg": 32.5, "reps": 7,
						"rir": 1, "completed": true, "warmup": false,
						"kind": "STANDARD", "side": "RIGHT", "pairId": "set-left",
					},
				},
				"notes":                "Bench notes",
				"restSeconds":          90,
				"supersetId":           "superset-1",
				"reviewedEffortSetIds": []any{"set-left", "set-right"},
				"lastNoteDismissed":    true,
			},
			map[string]any{
				"id":           "entry-row",
				"exerciseId":   "seated-cable-row",
				"exerciseName": "Seated Cable Row",
				"sets": []any{
					map[string]any{
						"id": "set-myo-root", "weightKg": 45.25, "reps": 12,
						"rir": 1, "completed": true, "warmup": false,
						"targetRepsMin": 10, "targetRepsMax": 12, "targetRir": 1,
						"kind": "MYO",
					},
					map[string]any{
						"id": "set-myo-extra", "weightKg": 30.0, "reps": 5,
						"rir": 0, "completed": true, "warmup": false,
						"kind": "MYO", "segmentOf": "set-myo-root",
					},
				},
				"notes":                "",
				"restSeconds":          nil,
				"supersetId":           nil,
				"reviewedEffortSetIds": []any{},
			},
			map[string]any{
				"id":           "entry-run",
				"exerciseId":   "treadmill-run",
				"exerciseName": "Treadmill Run",
				"sets": []any{
					map[string]any{
						"id": "set-run", "weightKg": nil, "reps": nil,
						"rir": nil, "completed": true, "warmup": false,
						"durationSeconds": 600.5, "distanceMeters": 1234.56,
						"kind": "STANDARD",
					},
				},
				"notes":                "",
				"reviewedEffortSetIds": []any{},
			},
		},
		"notes": "Felt strong.",
	}
}
