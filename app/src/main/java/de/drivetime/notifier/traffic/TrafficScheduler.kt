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
    private fun schedule(context:Context,d:WatchedDrive,s:TrafficState) {
        val wm=WorkManager.getInstance(context)
        if(!s.enabled||!d.enabled||d.departure<=System.currentTimeMillis()||d.checkedAt>0) {
            wm.cancelUniqueWork("traffic-${d.id}");return
        }
        val request=OneTimeWorkRequestBuilder<TrafficWorker>().addTag(TAG)
            .setInputData(workDataOf("id" to d.id,"revision" to d.revision))
            .setInitialDelay(if(d.prepared)due(d.departure,s.leadMinutes,System.currentTimeMillis()) else 0,TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.SECONDS).build()
        wm.enqueueUniqueWork("traffic-${d.id}",ExistingWorkPolicy.REPLACE,request)
    }
    suspend fun record(context:Context,request:RouteRequest,route:RouteEstimate,plan:DrivePlan) = withContext(Dispatchers.IO) {
        try {
            if(plan.departureMillis<=System.currentTimeMillis())return@withContext
            val store=TrafficStore(context)
            val state=store.update {s->
                if(!s.enabled)return@update s
                val id=UUID.nameUUIDFromBytes("${request.origin}\u0000${request.destination}\u0000${request.arrivalMillis}".toByteArray()).toString()
                if(id in s.deleted)return@update s
                val old=s.drives.firstOrNull {it.id==id}
                if(old?.polyline==route.encodedPolyline && old.departure==plan.departureMillis)return@update s
                val d=WatchedDrive(id,origin=request.origin.take(4096),destination=request.destination.take(4096),
                    departure=plan.departureMillis,arrival=request.arrivalMillis,baselineMinutes=(route.trafficDelaySeconds/60).toInt(),
                    bufferMinutes=plan.appliedBufferMinutes,polyline=route.encodedPolyline.takeIf {it.length<=200000}?:"",
                    enabled=old?.enabled?:true)
                s.copy(drives=(listOf(d)+s.drives.filterNot {it.id==id||it.arrival<System.currentTimeMillis()-86400000}).take(100))
            }
            state.drives.firstOrNull {it.origin==request.origin&&it.destination==request.destination&&it.arrival==request.arrivalMillis}
                ?.let {schedule(context,it,state)}
        }catch(e:CancellationException){throw e}catch(e:Exception){AutomationRunLog.add(context,"traffic","save-failed",e.javaClass.simpleName)}
    }
    suspend fun configure(context:Context,enabled:Boolean?=null,lead:Int?=null,threshold:Int?=null) {
        require(lead==null||lead in 1..1440);require(threshold==null||threshold in 1..180)
        val state=TrafficStore(context).update {s->s.copy(enabled=enabled?:s.enabled,leadMinutes=lead?:s.leadMinutes,
            thresholdMinutes=threshold?:s.thresholdMinutes,drives=s.drives.map {it.copy(revision=UUID.randomUUID().toString(),checkedAt=0,notified=false)})}
        if(!state.enabled)WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        state.drives.forEach {schedule(context,it,state);if(!state.enabled)TrafficNotifications.cancel(context,it.id)}
    }
    suspend fun change(context:Context,id:String,enabled:Boolean?=null,delete:Boolean=false) {
        val state=TrafficStore(context).update {s->s.copy(
            deleted=if(delete)(s.deleted+id).toList().takeLast(500).toSet() else s.deleted,
            drives=if(delete)s.drives.filterNot {it.id==id} else s.drives.map {
                if(it.id==id)it.copy(enabled=enabled?:it.enabled,revision=UUID.randomUUID().toString(),checkedAt=0,notified=false) else it})}
        TrafficNotifications.cancel(context,id)
        val d=state.drives.firstOrNull {it.id==id}
        if(d==null)WorkManager.getInstance(context).cancelUniqueWork("traffic-$id") else schedule(context,d,state)
    }
    suspend fun reconcile(context:Context) {
        val s=TrafficStore(context).flow.first()
        if(!s.error)s.drives.forEach {schedule(context,it,s)}
    }
    fun afterPreparation(context:Context,d:WatchedDrive,s:TrafficState) = schedule(context,d,s)
}
