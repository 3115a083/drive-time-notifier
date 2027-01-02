package de.drivetime.notifier.traffic

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.*

/** WorkManager persists jobs over reboot; wall-clock changes need a new relative delay. */
class TrafficClockReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val pending=goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {TrafficScheduler.reconcile(context)} catch(e:CancellationException){throw e} catch(e:Exception) {
                de.drivetime.notifier.automation.AutomationRunLog.add(context,"traffic","reschedule-failed",e.javaClass.simpleName)
            } finally {pending.finish()}
        }
    }
}
