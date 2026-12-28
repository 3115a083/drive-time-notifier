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
    fun allowed(c:Context,channel:String=CHANNEL)=NotificationManagerCompat.from(c).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) &&
        (c.getSystemService(NotificationManager::class.java).getNotificationChannel(channel)?.importance!=NotificationManager.IMPORTANCE_NONE)
    fun cancel(c:Context,id:String)=NotificationManagerCompat.from(c).cancel(id,7401)
    fun journey(l:AppLanguage,d:WatchedDrive):String {
        if(d.id==TEST_DRIVE) return tr(l,"Test trip","Testfahrt")
        val time=java.time.Instant.ofEpochMilli(d.departure).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM. HH:mm"))
        return "$time · ${shortAddress(d.origin)} → ${shortAddress(d.destination)}"
    }

    fun message(l:AppLanguage,d:WatchedDrive,a:TrafficAssessment,
                qualitative:Boolean=false,eta:Long?=null,compact:Boolean=true):String {
        val added=if(eta!=null && d.driveSeconds!=null) ((eta-d.driveSeconds+59)/60).toInt()
            else a.delayMinutes-d.baselineMinutes
        val late=added-d.bufferMinutes
        val estimate=when {
            a.blocked -> tr(l,"Closure · delay unknown","Sperrung · Verspätung unklar")
            qualitative && eta==null || a.uncertain -> tr(l,"Delay unknown","Verspätung unklar")
            late>0 -> tr(l,"About $late min late","Voraussichtlich $late Min. verspätet")
            added>0 -> tr(l,"+$added min within buffer","+$added Min. im Puffer")
            else -> tr(l,"Currently on time","Derzeit im Zeitplan")
        }
        val sections=a.details.filter { it.minutes!=0 }.distinct().map { part ->
            part.title + when {
                part.blocked -> tr(l," · closed"," · gesperrt")
                part.minutes==null -> ""
                else -> tr(l,": about ${part.minutes} min",": etwa ${part.minutes} Min.")
            }
        }
        if (!compact) return (listOf(journey(l,d),estimate)+sections).joinToString("\n")
        return (listOf(journey(l,d),estimate)+sections.take(4)+
            if(sections.size>4) listOf(tr(l,"+${sections.size-4} more","+${sections.size-4} weitere")) else emptyList()).joinToString("\n")
    }

    @SuppressLint("MissingPermission")
    internal fun test(c:Context,l:AppLanguage,weather:Boolean):Delivery = postWarning {
        val channel=if(weather) WeatherJobs.channel else CHANNEL
        val name=if(weather) tr(l,"Route weather","Wetter auf der Strecke") else tr(l,"Traffic alerts","Verkehrswarnungen")
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel,name,NotificationManager.IMPORTANCE_HIGH))
        if(!allowed(c,channel))return@postWarning false
        NotificationManagerCompat.from(c).notify("test-$channel",7404,NotificationCompat.Builder(c,channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("Test · $name")
            .setContentText(tr(l,"Local test only. No live warning.","Lokaler Test. Keine echte Warnung."))
            .setTimeoutAfter(60000).setAutoCancel(true).build())
        true
    }

    @SuppressLint("MissingPermission")
    fun show(c:Context,l:AppLanguage,d:WatchedDrive,text:String):Boolean {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL,tr(l,"Traffic alerts","Verkehrswarnungen"),NotificationManager.IMPORTANCE_HIGH))
        if(!allowed(c) || d.departure<=System.currentTimeMillis())return false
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
            .setContentTitle(tr(l,"Traffic warning","Stauwarnung"))
            .setContentText(text.lineSequence().take(2).toList().asReversed().joinToString(" · ")).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .addAction(0,tr(l,"Recalculate route","Strecke neu berechnen"),recalculate)
            .setTimeoutAfter((d.departure-System.currentTimeMillis()).coerceAtLeast(1L)).setOnlyAlertOnce(true).setContentIntent(pending).setAutoCancel(true).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        NotificationManagerCompat.from(c).notify(d.id,7401,notification)
        return true
    }
}
