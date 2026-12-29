package app.veksel.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentListenerServiceTest {
    private val now = 1_798_000_000_000L
    private val hour = 60 * 60_000L

    @Test fun recentRemovedNotificationIsRescued() {
        assertTrue(PaymentListenerService.shouldRescueRemoved(now - 30_000, now))
        assertTrue(PaymentListenerService.shouldRescueRemoved(now - 24 * hour, now))
    }

    @Test fun oldOrUnknownRemovedNotificationIsSkipped() {
        assertFalse(PaymentListenerService.shouldRescueRemoved(now - 24 * hour - 1, now))
        assertFalse(PaymentListenerService.shouldRescueRemoved(now - 30 * 24 * hour, now))
        assertFalse(PaymentListenerService.shouldRescueRemoved(0, now))
    }
}
