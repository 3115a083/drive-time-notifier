package de.drivetime.notifier.traffic

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.drivetime.notifier.data.SettingsStore
import de.drivetime.notifier.routing.OsmEnrichmentClient
import de.drivetime.notifier.routing.PolylineDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

class TrafficWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result {
        val store=TrafficStore(applicationContext)
        val state=store.flow.first()
        val id=inputData.getString("id")?:return Result.failure()
        val revision=inputData.getString("revision")?:return Result.failure()
        val drive=state.drives.firstOrNull {it.id==id&&it.revision==revision}?:return Result.success()
        if(!state.enabled||!drive.enabled||drive.departure<=System.currentTimeMillis()||drive.checkedAt>0)return Result.success()
        try {
            val route=PolylineDecoder.decode(drive.polyline)
            check(route.size in 2..12000) {"geometry"}
            if(!drive.prepared) {
                val settings=SettingsStore(applicationContext).flow.first()
                val ways=OsmEnrichmentClient(settings.overpassBaseUrl,settings.overpassEndpoints,settings.overpassSplitRequests)
                    .motorwayWays(route)
                val sections=TrafficGeometry.sections(route.map {RoadPoint(it.latitude,it.longitude)},ways)
                store.complete(id,revision,{it.copy(sections=sections,prepared=true,status=if(sections.isEmpty())"no_motorways" else "scheduled")})
                val latest=store.flow.first()
                latest.drives.firstOrNull {it.id==id&&it.revision==revision}?.let {d->
                    if(sections.isNotEmpty())TrafficScheduler.afterPreparation(applicationContext,d,latest)
                }
                return Result.success()
            }
            if(drive.sections.isEmpty())return Result.success()
            // Clock changes or early retries must not execute a traffic query before the requested window.
            if(TrafficScheduler.due(drive.departure,state.leadMinutes,System.currentTimeMillis())>1000) {
                TrafficScheduler.afterPreparation(applicationContext,drive,state);return Result.success()
            }
            val incidents=withTimeout(120000) {
                val api=AutobahnClient()
                buildList {
                    val roads=drive.sections.map {it.road}.distinct();check(roads.size<=40)
                    for(road in roads) {
                        val current=store.flow.first()
                        if(!current.enabled||current.drives.none {it.id==id&&it.revision==revision&&it.enabled})throw CancellationException()
                        addAll(api.warnings(road))
                    }
                }
            }
            val assessment=TrafficPolicy.assess(route.map {RoadPoint(it.latitude,it.longitude)},incidents,drive.sections)
            val significant=assessment.significant(drive.baselineMinutes,drive.bufferMinutes,state.thresholdMinutes)
            val settings=SettingsStore(applicationContext).flow.first()
            val detail=TrafficNotifications.message(settings.language,drive,assessment)
            store.complete(id,revision,{it.copy(checkedAt=System.currentTimeMillis(),status=if(significant)"warning" else "checked",
                detail=if(significant)detail else "",notified=significant&&TrafficNotifications.allowed(applicationContext))}, {d->
                if(significant&&!drive.notified)TrafficNotifications.show(applicationContext,settings.language,d,detail)
            })
            return Result.success()
        }catch(e:kotlinx.coroutines.TimeoutCancellationException) {
            store.complete(id,revision,{it.copy(status="failed",detail="timeout")})
            return if(runAttemptCount<2)Result.retry() else Result.failure()
        }catch(e:CancellationException){throw e}
        catch(e:Exception) {
            store.complete(id,revision,{it.copy(status="failed",detail=e.javaClass.simpleName)})
            return if(runAttemptCount<2 && drive.departure>System.currentTimeMillis()+60000)Result.retry() else Result.failure()
        }
    }
}
