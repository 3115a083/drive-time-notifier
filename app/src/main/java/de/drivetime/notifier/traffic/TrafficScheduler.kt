package de.drivetime.notifier.traffic

import android.content.Context
import androidx.work.*
import de.drivetime.notifier.model.*
import de.drivetime.notifier.automation.AutomationRunLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import java.util.UUID
import java.util.concurrent.TimeUnit

object TrafficScheduler {
    private const val TAG="motorway-checks"
    fun due(departure:Long,lead:Int,now:Long):Long=(departure-lead*60000L-now).coerceAtLeast(0)
    private suspend fun schedule(context:Context,d:WatchedDrive,s:TrafficState,followUp:Boolean=false,delayOverride:Long?=null) {
        val wm=WorkManager.getInstance(context)
        if(!followUp)WeatherJobs.schedule(context,d,s)
        if(!s.enabled||!d.enabled||d.departure<=System.currentTimeMillis()||d.checkedAt>0) {
            if(!followUp)wm.cancelUniqueWork("traffic-${d.id}");return
        }
        val request=OneTimeWorkRequestBuilder<TrafficWorker>().addTag(TAG)
            .setInputData(workDataOf("id" to d.id,"revision" to d.revision))
            .setInitialDelay(delayOverride ?: (if(d.prepared)due(d.departure,d.leadOverride?:s.leadMinutes,System.currentTimeMillis()) else 0),TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        wm.enqueueUniqueWork("traffic-${d.id}",if(followUp)ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE,request).await()
    }
    suspend fun record(context:Context,request:RouteRequest,route:RouteEstimate,plan:DrivePlan,personalBuffer:Int?=null) = withContext(Dispatchers.IO) {
        try {
            if(plan.departureMillis<=System.currentTimeMillis())return@withContext
            val store=TrafficStore(context)
            val state=store.update {s->
                if(!s.enabled && !s.weather)return@update s
                val id=UUID.nameUUIDFromBytes("${request.origin}\u0000${request.destination}\u0000${request.arrivalMillis}".toByteArray()).toString()
                if(id in s.deleted)return@update s
                val old=s.drives.firstOrNull {it.id==id}
                if(old!=null && old.polyline==route.encodedPolyline && old.departure==plan.departureMillis &&
                    old.driveSeconds==route.durationSeconds && old.provider==route.providerId &&
                    old.bufferMinutes==plan.appliedBufferMinutes && old.baselineMinutes==(route.trafficDelaySeconds/60).toInt() &&
                    old.personal==minOf(plan.appliedBufferMinutes,personalBuffer?:plan.appliedBufferMinutes))return@update s
                val pts=if(route.motorwaySpans.isEmpty()) emptyList() else de.drivetime.notifier.routing.PolylineDecoder.decode(route.encodedPolyline)
                val seeds=buildSet {
                    for(span in route.motorwaySpans) if(span.first>=0 && span.last<pts.size) for(i in span.first until span.last) {
                        val a=pts[i];val b=pts[i+1]
                        add(MotorwaySection(span.road,listOf(RoadPoint(a.latitude,a.longitude),RoadPoint(b.latitude,b.longitude))))
                        if(size>=20000)break
                    }
                }.take(20000)
                val d=WatchedDrive(id,provider=route.providerId,driveSeconds=route.durationSeconds,personal=minOf(plan.appliedBufferMinutes,personalBuffer?:plan.appliedBufferMinutes),sections=seeds,classified=route.classifiedNonMotorway,origin=request.origin.take(4096),destination=request.destination.take(4096),
                    departure=plan.departureMillis,arrival=request.arrivalMillis,baselineMinutes=(route.trafficDelaySeconds/60).toInt(),
                    bufferMinutes=plan.appliedBufferMinutes,polyline=route.encodedPolyline.takeIf {it.length<=200000}?:"",
                    enabled=old?.enabled?:true,leadOverride=old?.leadOverride)
                s.copy(drives=(listOf(d)+s.drives.filterNot {it.id==id||it.arrival<System.currentTimeMillis()-86400000}).take(100))
            }
            state.drives.firstOrNull {it.origin==request.origin&&it.destination==request.destination&&it.arrival==request.arrivalMillis}
                ?.let {schedule(context,it,state)}
        }catch(e:CancellationException){throw e}catch(e:Exception){AutomationRunLog.add(context,"traffic","save-failed",e.javaClass.simpleName)}
    }
    suspend fun configure(context:Context,enabled:Boolean?=null,lead:Int?=null,threshold:Int?=null) {
        require(lead==null||lead in 1..1440);require(threshold==null||threshold in 1..180)
        val state=TrafficStore(context).update {s->s.copy(enabled=enabled?:s.enabled,leadMinutes=lead?:s.leadMinutes,
            thresholdMinutes=threshold?:s.thresholdMinutes,drives=s.drives.map {it.copy(status=if(it.prepared)"scheduled" else "queued",detail="",weatherStatus=if(lead!=null && it.leadOverride==null)"" else it.weatherStatus,revision=UUID.randomUUID().toString(),checkedAt=0,notified=false,reports=emptyMap(),reportTime=0)})}
        if(!state.enabled)WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        state.drives.forEach {schedule(context,it,state);if(!state.enabled)TrafficNotifications.cancel(context,it.id)}
    }
    suspend fun change(context:Context,id:String,enabled:Boolean?=null,delete:Boolean=false) {
        val state=TrafficStore(context).update {s->s.copy(
            deleted=if(delete)(s.deleted+id).toList().takeLast(500).toSet() else s.deleted,
            drives=if(delete)s.drives.filterNot {it.id==id} else s.drives.map {
                if(it.id==id)it.copy(enabled=enabled?:it.enabled,revision=UUID.randomUUID().toString(),checkedAt=0,notified=false,reports=emptyMap(),reportTime=0) else it})}
        TrafficNotifications.cancel(context,id)
        val d=state.drives.firstOrNull {it.id==id}
        if(d==null){WeatherJobs.cancel(context,id);WorkManager.getInstance(context).cancelUniqueWork("traffic-$id")} else schedule(context,d,state)
    }
    suspend fun retry(context:Context,id:String,revision:String) {
        val store=TrafficStore(context)
        val newRevision=UUID.randomUUID().toString()
        val state=store.update {s->s.copy(drives=s.drives.map {d->
            if(s.enabled && d.enabled && d.id==id && d.revision==revision && d.departure>System.currentTimeMillis())
                d.copy(revision=newRevision,status="queued",checkedAt=0,
                    prepared=d.prepared && d.sections.isNotEmpty(),nextPoint=if(d.sections.isEmpty() && d.prepared)0 else d.nextPoint)
            else d
        })}
        state.drives.firstOrNull {it.id==id && it.revision==newRevision && state.enabled && it.enabled}?.let {schedule(context,it,state)}
    }
    suspend fun setLead(context:Context,id:String,minutes:Int) {
        require(minutes in 1..1440)
        val revision=UUID.randomUUID().toString()
        val state=TrafficStore(context).update {s->s.copy(drives=s.drives.map {d->
            if(d.id!=id || !d.enabled || d.departure<=System.currentTimeMillis() || (d.leadOverride?:s.leadMinutes)==minutes)d
            else d.copy(leadOverride=minutes,weatherStatus="",revision=revision,checkedAt=0,reports=emptyMap(),reportTime=0,notified=false,
                detail="",status=if(!d.prepared)"queued" else if(d.sections.isEmpty())"no_motorways" else "scheduled")
        })}
        state.drives.find {it.revision==revision}?.let {TrafficNotifications.cancel(context,it.id);schedule(context,it,state)}
    }
    suspend fun prune(context:Context,now:Long) {
        val removed=mutableListOf<String>()
        TrafficStore(context).update {s->s.copy(drives=s.drives.filter {d->
            (d.departure>now && d.enabled).also {keep->if(!keep)removed+=d.id}
        })}
        removed.forEach {WeatherJobs.cancel(context,it);WorkManager.getInstance(context).cancelUniqueWork("traffic-$it");TrafficNotifications.cancel(context,it)}
    }
    suspend fun recoverDelivery(context:Context) {
        val state=TrafficStore(context).flow.first()
        if(state.error)return
        val traffic=state.enabled && TrafficNotifications.allowed(context)
        val weather=state.weather && TrafficNotifications.allowed(context,WeatherJobs.channel)
        for(d in state.drives) {
            if(!d.enabled || d.departure<=System.currentTimeMillis())continue
            if(traffic && d.needsDeliveryRecovery())retry(context,d.id,d.revision)
            else if(weather && d.weatherStatus in setOf("blocked","delivery_failed"))
                WeatherJobs.schedule(context,d,state)
        }
    }

    suspend fun reconcile(context:Context) {
        val s=TrafficStore(context).flow.first()
        if(!s.error)s.drives.forEach {schedule(context,it,s)}
    }
    suspend fun afterPreparation(context:Context,d:WatchedDrive,s:TrafficState,delay:Long?=null) = schedule(context,d,s,followUp=true,delayOverride=delay)
}
