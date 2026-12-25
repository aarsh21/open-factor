package syncapi

var workoutFields = map[string]struct{}{
	"id":                 {},
	"name":               {},
	"startedAt":          {},
	"finishedAt":         {},
	"restUntil":          {},
	"programId":          {},
	"selectedExerciseId": {},
	"pausedAt":           {},
	"pausedDurationMs":   {},
	"programDayId":       {},
	"programCycle":       {},
	"gymId":              {},
	"routineId":          {},
	"effortPrompts":      {},
	"exercises":          {},
	"notes":              {},
}

var sessionExerciseFields = map[string]struct{}{
	"id":                   {},
	"exerciseId":           {},
	"exerciseName":         {},
	"sets":                 {},
	"notes":                {},
	"restSeconds":          {},
	"supersetId":           {},
	"reviewedEffortSetIds": {},
	"lastNoteDismissed":    {},
}

var loggedSetFields = map[string]struct{}{
	"id":              {},
	"weightKg":        {},
	"reps":            {},
	"rir":             {},
	"completed":       {},
	"warmup":          {},
	"targetRepsMin":   {},
	"targetRepsMax":   {},
	"targetRir":       {},
	"assistanceKg":    {},
	"durationSeconds": {},
	"distanceMeters":  {},
	"kind":            {},
	"side":            {},
	"pairId":          {},
	"segmentOf":       {},
	"partialReps":     {},
}

var effortPromptFields = map[string]struct{}{
	"exerciseId": {},
	"afterRest":  {},
}
