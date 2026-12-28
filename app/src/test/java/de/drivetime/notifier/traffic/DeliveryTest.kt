package de.drivetime.notifier.traffic

import de.drivetime.notifier.data.AppLanguage
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class DeliveryTest {
    private val warning = WatchedDrive("test", origin="A", destination="B", departure=600000,
        arrival=900000, baselineMinutes=0, bufferMinutes=0, polyline="", status="warning", checkedAt=1000)

    @Test fun revokedPermissionAndMutedChannelRemainRecoverable() {
        for (result in listOf(postWarning { false }, postWarning { throw SecurityException() })) {
            assertEquals(Delivery.BLOCKED, result)
            val blocked = warning.deliveryResult(result)
            assertFalse(blocked.notified)
            assertTrue(blocked.needsDeliveryRecovery())
            assertEquals(0L, blocked.checkedAt)
            assertEquals("Warnung nicht gesendet", monitorLabel(blocked, AppLanguage.GERMAN))
        }
    }

    @Test fun failedPostDoesNotConsumeCheck() {
        val failed = warning.deliveryResult(postWarning { throw IllegalStateException() })
        assertEquals("delivery_failed", failed.status)
        assertTrue(failed.needsDeliveryRecovery())
        assertEquals(0L, failed.checkedAt)
    }

    @Test fun recoverLegacyUnsentWarningButNeverReplayPostedOrClear() {
        assertTrue(warning.needsDeliveryRecovery())
        val posted = warning.deliveryResult(postWarning { true })
        assertTrue(posted.notified)
        assertEquals(1000L, posted.checkedAt)
        assertFalse(posted.needsDeliveryRecovery())
        assertFalse(warning.copy(status="checked").needsDeliveryRecovery())
    }

    @Test fun preparedDoesNotMeanChecked() {
        val scheduled = warning.copy(status="scheduled", prepared=true, checkedAt=0)
        assertEquals("Prüfung ausstehend", monitorLabel(scheduled, AppLanguage.GERMAN))
        assertEquals("Check pending", monitorLabel(scheduled, AppLanguage.ENGLISH))
    }

    @Test(expected=CancellationException::class)
    fun cancellationIsNotADeliveryFailure() {
        postWarning { throw CancellationException() }
    }
}
