package de.drivetime.notifier.traffic

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import de.drivetime.notifier.MainActivity
import de.drivetime.notifier.R
import de.drivetime.notifier.data.*
import de.drivetime.notifier.network.*
import de.drivetime.notifier.routing.PolylineDecoder
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal object DwdWarnings {
    const val URL="https://opendata.dwd.de/weather/alerts/cap/COMMUNEUNION_EVENT_STAT/Z_CAP_C_EDZW_LATEST_PVW_STATUS_PREMIUMEVENT_COMMUNEUNION_DE.zip"
    private val lock=Mutex()
    private var loaded=0L
    private var cached=emptyList<RouteWarning>()
    private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(25,TimeUnit.SECONDS).build()
    suspend fun load(force:Boolean=false)=withContext(Dispatchers.IO){
        lock.withLock {
            if(!force && System.currentTimeMillis()-loaded in 0L..299999L)return@withLock cached
            val bytes=client.newCall(Request.Builder().url(URL).build()).awaitResponse().use {
                if(it.code!=200)throw TrafficHttpFailure(it.code)
                it.header("Last-Modified")?.let {date->
                    val time=java.time.ZonedDateTime.parse(date,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    require(System.currentTimeMillis()-time.toInstant().toEpochMilli() in -300000L..3600000L)
                }
                it.body.readBytesLimited(6L*1024*1024)
            }
            cached=WeatherAlerts.parse(bytes)
            loaded=System.currentTimeMillis()
            cached
        }
    }
}

internal object WeatherJobs {
    const val channel="route_weather"
    fun key(d:WatchedDrive)=digest("${d.id}|${d.departure}|${d.arrival}|${d.polyline}")
    fun cancel(c:Context,id:String){
        WorkManager.getInstance(c).cancelUniqueWork("weather-$id")
        NotificationManagerCompat.from(c).cancel(id,7403)
    }
    suspend fun schedule(c:Context,d:WatchedDrive,s:TrafficState){
        if(!s.weather || !d.enabled || d.departure<=System.currentTimeMillis()){
            cancel(c,d.id)
            return
        }
        if(d.weatherStatus !in setOf("","failed","blocked","delivery_failed"))return
        NotificationManagerCompat.from(c).cancel(d.id,7403)
        val request=OneTimeWorkRequestBuilder<WeatherWorker>()
            .setInputData(workDataOf("id" to d.id,"key" to key(d)))
            .setInitialDelay(TrafficScheduler.due(d.departure,d.leadOverride?:s.leadMinutes,System.currentTimeMillis()),TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        WorkManager.getInstance(c).enqueueUniqueWork("weather-${d.id}",ExistingWorkPolicy.REPLACE,request).await()
    }
    suspend fun configure(c:Context,value:Boolean){
        val s=TrafficStore(c).update {it.copy(weather=value,drives=it.drives.map {d->d.copy(weatherStatus="")})}
        s.drives.forEach {schedule(c,it,s)}
    }
    @SuppressLint("MissingPermission")
    fun show(c:Context,l:AppLanguage,d:WatchedDrive,events:Set<WeatherHazard>):Boolean {
        val manager=c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel,tr(l,"Route weather","Wetter auf der Strecke"),NotificationManager.IMPORTANCE_HIGH))
        if(!TrafficNotifications.allowed(c,channel) || d.departure<=System.currentTimeMillis())return false
        val title=tr(l,"Weather warning","Wetterwarnung")
        val risks=events.joinToString(", "){tr(l,it.en,it.de)}+tr(l," reported along your route"," auf der Strecke gemeldet!")
        val message=TrafficNotifications.journey(l,d)+"\n"+risks+"\n"+tr(l,"Allow extra travel time and drive carefully.","Planen Sie mehr Fahrtzeit ein und fahren Sie vorsichtig.")+" · DWD"
        val intent=Intent(c,MainActivity::class.java).setData(android.net.Uri.parse("drivetime://weather/${d.id}"))
            .putExtra(TrafficNotifications.OPEN,true).putExtra("traffic_drive_id",d.id)
        val pending=PendingIntent.getActivity(c,7403,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        NotificationManagerCompat.from(c).notify(d.id,7403,NotificationCompat.Builder(c,channel)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message)).setContentIntent(pending)
            .setTimeoutAfter((d.departure-System.currentTimeMillis()).coerceAtLeast(1))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setAutoCancel(true).build())
        return true
    }
}

class WeatherWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        val c=applicationContext
        val id=inputData.getString("id")?:return@withContext Result.failure()
        val key=inputData.getString("key")?:return@withContext Result.failure()
        val store=TrafficStore(c)
        suspend fun current():WatchedDrive? {
            val state=store.flow.first()
            return state.drives.firstOrNull {state.weather && it.enabled && it.id==id &&
                it.departure>System.currentTimeMillis() && WeatherJobs.key(it)==key}
        }
        val d=current()?:return@withContext Result.success()
        if(d.weatherStatus !in setOf("","failed","blocked","delivery_failed"))return@withContext Result.success()
        try {
            val points=PolylineDecoder.decode(d.polyline).map {RoadPoint(it.latitude,it.longitude)}
            require(points.size in 2..40000)
            val events=WeatherAlerts.match(points,d.departure,d.driveSeconds?.times(1000)?: (d.arrival-d.departure),DwdWarnings.load())
            val language=SettingsStore(c).flow.first().language
            ensureActive()
            var outcome=Delivery.POSTED
            store.weatherResult(id,key,events.joinToString(","){it.name}.ifEmpty {"clear"}){
                if(events.isNotEmpty())outcome=postWarning { WeatherJobs.show(c,language,d,events) }
                outcome
            }
            if(outcome==Delivery.FAILED && runAttemptCount<2 && d.departure>System.currentTimeMillis()+30000) Result.retry() else Result.success()
        }catch(e:CancellationException){throw e}
        catch(_:Exception){if(runAttemptCount<2 && d.departure>System.currentTimeMillis()+30000)Result.retry() else {store.weatherResult(id,key,"failed"){Delivery.POSTED};Result.failure()}}
    }
}
