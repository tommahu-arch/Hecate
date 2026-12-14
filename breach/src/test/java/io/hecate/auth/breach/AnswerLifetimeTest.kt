package io.hecate.auth.breach

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnswerLifetimeTest {

    private val now = 1_800_000_000_000L

    @Test
    fun anAnswerStandsForTwelveHours() {
        assertTrue(isRecent(now, now))
        assertTrue(isRecent(now - ANSWER_LIFETIME + 1, now))
        assertFalse(isRecent(now - ANSWER_LIFETIME, now))
    }

    @Test
    fun anAnswerFromTheFutureDoesNotStand() {
        assertFalse(isRecent(now + 1, now))
    }
}
