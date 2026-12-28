package de.drivetime.notifier.traffic

import kotlinx.coroutines.CancellationException

// POSTED means Android accepted notify(), not that the user saw the alert.
internal enum class Delivery { POSTED, BLOCKED, FAILED }

internal inline fun postWarning(send: () -> Boolean): Delivery = try {
    if (send()) Delivery.POSTED else Delivery.BLOCKED
} catch (e: CancellationException) {
    throw e
} catch (_: SecurityException) {
    Delivery.BLOCKED
} catch (_: RuntimeException) {
    Delivery.FAILED
}

internal fun WatchedDrive.deliveryResult(result: Delivery): WatchedDrive = when (result) {
    Delivery.POSTED -> copy(notified = true)
    Delivery.BLOCKED -> copy(status = "blocked", notified = false, checkedAt = 0)
    Delivery.FAILED -> copy(status = "delivery_failed", notified = false, checkedAt = 0)
}

internal fun WatchedDrive.needsDeliveryRecovery(): Boolean =
    !notified && status in setOf("warning", "blocked", "delivery_failed")
