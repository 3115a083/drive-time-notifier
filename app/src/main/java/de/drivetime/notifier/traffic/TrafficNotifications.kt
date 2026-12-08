package de.drivetime.notifier.traffic

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.drivetime.notifier.MainActivity
import de.drivetime.notifier.R
import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.ui.tr

object TrafficNotifications {
    const val OPEN="traffic_overview"
    private const val CHANNEL="motorway_alerts"
    fun allowed(c:Context)=NotificationManagerCompat.from(c).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        (c.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE)
    fun cancel(c:Context,id:String)=NotificationManagerCompat.from(c).cancel(id,7401)
    fun message(l:AppLanguage,d:WatchedDrive,a:TrafficAssessment):String {
        val risk=if(a.blocked||a.uncertain)tr(l,"Disruption on your route; delay cannot be reliably quantified. Check an earlier departure.",
            "Störung auf deiner Strecke; Zeitverlust nicht zuverlässig bezifferbar. Frühere Abfahrt prüfen.")
        else {
            val earlier=(a.delayMinutes-d.baselineMinutes-d.bufferMinutes).coerceAtLeast(0)
            tr(l,"Currently reported delay: about ${a.delayMinutes} min. After planned traffic and buffer: possibly $earlier min late. Consider leaving earlier.",
                "Aktuell gemeldeter Zeitverlust: etwa ${a.delayMinutes} Min. Nach eingeplantem Verkehr und Puffer: möglicherweise $earlier Min. verspätet. Frühere Abfahrt prüfen.")
        }
        return "$risk\n${a.titles.joinToString("; ")}\n"+tr(l,"Current reports, not a forecast. Source: Autobahn GmbH.","Aktuelle Meldungen, keine Prognose. Quelle: Autobahn GmbH.")
    }
    @SuppressLint("MissingPermission")
    fun show(c:Context,l:AppLanguage,d:WatchedDrive,text:String) {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,tr(l,"Motorway alerts","Autobahnwarnungen"),NotificationManager.IMPORTANCE_HIGH))
        if(!allowed(c))return
        val intent=Intent(c,MainActivity::class.java).putExtra(OPEN,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending=PendingIntent.getActivity(c,7401,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr(l,"Possible delay: ${d.destination}","Mögliche Verspätung: ${d.destination}"))
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        NotificationManagerCompat.from(c).notify(d.id,7401,notification)
    }
}
