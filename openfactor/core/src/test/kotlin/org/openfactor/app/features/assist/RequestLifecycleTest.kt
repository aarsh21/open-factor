package org.openfactor.app

import org.junit.Assert.*
import org.junit.Test

class RequestLifecycleTest {
    @Test fun theBufferedAnswerCanOnlyBeConsumedOnce() {
        val body = AiStream(AiFormat.CHAT)
        body.line("""{"choices":[{"message":{"content":"rice"}}]}""")
        assertEquals("rice", body.end())
        assertTrue(body.finished)
        assertEquals("", body.end())
        assertEquals("", body.line("data: [DONE]"))
    }

    @Test fun truncationSurvivesDoneAndLateDeltasAreIgnored() {
        val stream = AiStream(AiFormat.CHAT)
        stream.line("""data: {"choices":[{"delta":{"content":"rice"},"finish_reason":"length"}]}""")
        assertEquals("rice", stream.line(""))
        stream.line("""data: {"choices":[{"delta":{"content":"twice"}}]}""")
        assertEquals("", stream.line(""))
        stream.line("data: [DONE]")
        assertEquals("", stream.end())
        assertTrue(stream.finished && stream.cut)
    }

    @Test fun anInvalidOrExpiredMealCannotBeRevived() {
        val draft = MealDraft("meal", 0L, Meal.LUNCH, "rice", false, startedAt = 1000L)
        assertEquals(MealRetention.InvalidTime, draft.retention(999L))
        assertEquals(MealRetention.Available(1), draft.retention(86_400_999L))
        assertEquals(MealRetention.Expired, draft.retention(86_401_000L))
        assertEquals(0L, draft.copy(startedAt = Long.MAX_VALUE).expiresIn(Long.MIN_VALUE))
    }
}
