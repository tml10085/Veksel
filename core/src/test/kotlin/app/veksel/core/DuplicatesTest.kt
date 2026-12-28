package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DuplicatesTest {
    private val t0 = 1_700_000_000_000L
    private val existing = listOf(
        Duplicates.Candidate(1, 5000, "DKK", t0),
        Duplicates.Candidate(2, 5000, "DKK", t0 + 4 * 60_000),
        Duplicates.Candidate(3, 5000, "CNY", t0 + 60_000),
    )

    @Test fun closestSameAmountAndCurrency() {
        assertEquals(2L, Duplicates.findPossible(5000, "dkk", t0 + 3 * 60_000, existing)?.id)
    }

    @Test fun outsideWindowOrDifferentAmount() {
        assertNull(Duplicates.findPossible(5000, "DKK", t0 + 20 * 60_000, existing))
        assertNull(Duplicates.findPossible(5001, "DKK", t0, existing))
        assertNull(Duplicates.findPossible(5000, "EUR", t0, existing))
    }
}
