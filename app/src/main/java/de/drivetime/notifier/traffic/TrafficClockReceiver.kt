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
            try {TrafficScheduler.reconcile(context)} finally {pending.finish()}
        }
    }
}
