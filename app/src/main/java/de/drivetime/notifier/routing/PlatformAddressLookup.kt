package de.drivetime.notifier.routing

import android.content.Context
import android.location.Geocoder
import de.drivetime.notifier.model.AddressSuggestion
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.*
import kotlin.coroutines.resume

internal object PlatformAddressLookup {
    // Older Android backends can hang in Binder. Never block the UI or queue unbounded work.
    private val pool = ThreadPoolExecutor(0, 2, 30, TimeUnit.SECONDS, SynchronousQueue<Runnable>())
    @Suppress("DEPRECATION")
    suspend fun find(context:Context, address:String):AddressSuggestion? {
        val started=android.os.SystemClock.elapsedRealtime()
        fun log(outcome:String) = de.drivetime.notifier.debug.RequestDebugLog.add(
            "Android geocoder","address lookup",android.os.SystemClock.elapsedRealtime()-started,outcome,"Fallback after Photon; limit 6000ms")
        if (!Geocoder.isPresent()) {log("unavailable");return null}
        val result=withTimeoutOrNull(6000) {
            suspendCancellableCoroutine<AddressSuggestion?> { continuation ->
                val job = try { pool.submit {
                    val point = try {
                        Geocoder(context).getFromLocationName(address,1)?.firstOrNull {
                            it.hasLatitude() && it.hasLongitude() && it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
                        }?.let { AddressSuggestion(address,it.latitude,it.longitude) }
                    } catch (_:Exception) { null }
                    continuation.resume(point)
                } } catch (_:RejectedExecutionException) { continuation.resume(null);return@suspendCancellableCoroutine }
                continuation.invokeOnCancellation { job.cancel(true) }
            }
        }
        log(if(result!=null) "success" else "no usable result")
        return result
    }
}
