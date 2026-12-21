package syncapi

import (
	"fmt"
)

func equalOptionalString(a, b *string) bool {
	if a == nil || b == nil {
		return a == nil && b == nil
	}
	return *a == *b
}

func validateSetLinks(links []setLink, byID map[string]setLink) error {
	for _, set := range links {
		isRight := set.side != nil && *set.side == "RIGHT"
		if isRight != (set.pairID != nil) {
			return fmt.Errorf("%w: invalid side pair", errInvalidRequest)
		}
		if set.pairID != nil {
			left, ok := byID[*set.pairID]
			if !ok {
				return fmt.Errorf("%w: missing left side", errInvalidRequest)
			}
			if left.side == nil || *left.side != "LEFT" || left.pairID != nil {
				return fmt.Errorf("%w: invalid side pair", errInvalidRequest)
			}
			if !equalOptionalString(left.segmentOf, set.segmentOf) {
				return fmt.Errorf("%w: mismatched side pair segment", errInvalidRequest)
			}
			if left.kind != set.kind || left.warmup != set.warmup {
				return fmt.Errorf("%w: mismatched side pair", errInvalidRequest)
			}
		}
		if set.side != nil && *set.side == "LEFT" {
			count := 0
			for _, candidate := range links {
				if candidate.pairID != nil && *candidate.pairID == set.id {
					count++
				}
			}
			if count != 1 {
				return fmt.Errorf("%w: missing or duplicate right side", errInvalidRequest)
			}
		}
		if set.segmentOf != nil {
			root, ok := byID[*set.segmentOf]
			if !ok {
				return fmt.Errorf("%w: missing Myo root", errInvalidRequest)
			}
			if root.id == set.id || root.segmentOf != nil || root.pairID != nil ||
				root.kind != "MYO" || root.warmup {
				return fmt.Errorf("%w: invalid Myo root", errInvalidRequest)
			}
			if set.kind != "MYO" || set.warmup || (set.side == nil) != (root.side == nil) {
				return fmt.Errorf("%w: invalid Myo component", errInvalidRequest)
			}
		}
	}
	return nil
}
