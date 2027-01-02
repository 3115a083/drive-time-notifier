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
    fun message(l:AppLanguage,d:WatchedDrive,a:TrafficAssessment,source:String="Autobahn GmbH",qualitative:Boolean=false):String {
        val earlier=(a.delayMinutes-d.baselineMinutes-d.bufferMinutes).coerceAtLeast(0)
        val risk=if(qualitative)tr(l,"Reported delay may overlap the planned ETA. Recalculate before leaving.",
            "Gemeldete Verzögerungen können bereits eingeplant sein. Strecke vor Abfahrt neu berechnen.")
        else if(a.blocked||a.uncertain)tr(l,
            "Known combined delay: about ${a.delayMinutes} min; additional disruption cannot be quantified. Consider leaving earlier.",
            "Bezifferbarer Zeitverlust zusammen: etwa ${a.delayMinutes} Min.; weitere Störung nicht bezifferbar. Frühere Abfahrt prüfen.")
        else tr(l,"Combined reported delay: about ${a.delayMinutes} min. After planned traffic and buffer: possibly $earlier min late. Consider leaving earlier.",
            "Gemeldeter Zeitverlust zusammen: etwa ${a.delayMinutes} Min. Nach eingeplantem Verkehr und Puffer: möglicherweise $earlier Min. verspätet. Frühere Abfahrt prüfen.")
        val sections=a.details.take(12).joinToString("\n") {detail ->
            val duration=when {
                detail.blocked->tr(l,"closed; duration unknown","gesperrt; Dauer unbekannt")
                detail.minutes==null->tr(l,"delay unknown","Verzögerung unbekannt")
                else->tr(l,"about ${detail.minutes} min","etwa ${detail.minutes} Min.")
            }
            "${detail.title}: $duration"
        }
        val extra=if(a.details.size>12)tr(l,"\nMore sections included in total.","\nWeitere Abschnitte sind in der Summe enthalten.") else ""
        val arrival=java.time.Instant.ofEpochMilli(d.arrival).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
        return "$risk\n$sections$extra\n"+tr(l,"Desired arrival: $arrival. Overlapping reports counted once. Current reports, not a forecast. Source: $source.",
            "Gewünschte Ankunft: $arrival. Überlappende Meldungen nur einmal gezählt. Aktuelle Meldungen, keine Prognose. Quelle: $source.")
    }

    @SuppressLint("MissingPermission")
    fun show(c:Context,l:AppLanguage,d:WatchedDrive,text:String) {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,tr(l,"Motorway alerts","Autobahnwarnungen"),NotificationManager.IMPORTANCE_HIGH))
        if(!allowed(c))return
        val intent=Intent(c,MainActivity::class.java).setData(android.net.Uri.Builder().scheme("drivetime").authority("monitor").appendPath(d.id).build()).putExtra(OPEN,true).putExtra("traffic_drive_id",d.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending=PendingIntent.getActivity(c,7401,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val recalculate=PendingIntent.getActivity(c,7402,
            Intent(c,TrafficRecalculateActivity::class.java)
                .setData(android.net.Uri.parse("drivetime://traffic/${d.id}/${d.revision}"))
                .putExtra("drive",d.id).putExtra("revision",d.revision).apply {
                    if(d.id==TEST_DRIVE) { putExtra("test_origin",d.origin);putExtra("test_destination",d.destination);putExtra("test_arrival",d.arrival) }
                },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=NotificationCompat.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if(d.id==TEST_DRIVE) tr(l,"TEST: motorway warning","TEST: Autobahnwarnung") else tr(l,"Possible delay: ${d.destination}","Mögliche Verspätung: ${d.destination}"))
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0,tr(l,"Recalculate route","Strecke neu berechnen"),recalculate)
            .setTimeoutAfter((d.departure-System.currentTimeMillis()).coerceAtLeast(1L)).setOnlyAlertOnce(true).setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        NotificationManagerCompat.from(c).notify(d.id,7401,notification)
    }
}
