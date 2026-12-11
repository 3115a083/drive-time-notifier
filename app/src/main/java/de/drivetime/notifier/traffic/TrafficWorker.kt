package de.drivetime.notifier.traffic

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import de.drivetime.notifier.data.*
import de.drivetime.notifier.routing.*
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.osmdroid.util.GeoPoint

open class TrafficWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    internal open suspend fun lookup(points:List<GeoPoint>,settings:AppSettings):List<MotorwaySection> {
        val ways=OsmEnrichmentClient(settings.overpassBaseUrl,settings.overpassEndpoints,settings.overpassSplitRequests).motorwayWays(points)
        return TrafficGeometry.sections(points.map { RoadPoint(it.latitude,it.longitude) },ways)
    }
    private val api by lazy { AutobahnClient() }
    internal open suspend fun warnings(road:String)=api.warnings(road)

    override suspend fun doWork():Result {
        val store=TrafficStore(applicationContext)
        val state=store.flow.first()
        if(state.error)return Result.retry()
        val id=inputData.getString("id")?:return Result.failure()
        val revision=inputData.getString("revision")?:return Result.failure()
        suspend fun active():WatchedDrive? {
            val current=store.flow.first()
            return current.drives.find { current.enabled && it.enabled && it.id==id && it.revision==revision &&
                it.departure>System.currentTimeMillis() && it.checkedAt==0L }
        }
        var d=active()?:return Result.success()
        val settings=SettingsStore(applicationContext).flow.first()
        val lang=settings.language
        fun retryable()=runAttemptCount<2 && d.departure>System.currentTimeMillis()+30000
        var stage="geometry"
        try {
            val points=PolylineDecoder.decode(d.polyline)
            require(points.size in 2..12000)
            val route=points.map {RoadPoint(it.latitude,it.longitude)}
            if(!d.prepared) {
                stage="sections"
                var start=d.nextPoint
                val known=d.sections.map {it.points}.toHashSet()
                val classified=BooleanArray(route.size)
                for(range in d.classified)for(i in range.first.coerceAtLeast(0)..range.last.coerceAtMost(route.lastIndex))classified[i]=true
                fun knownEdge(i:Int)=classified[i] || listOf(route[i],route[i+1]) in known
                var failed=false
                val batchStarted=android.os.SystemClock.elapsedRealtime()
                while(start<points.lastIndex) {
                    if(active()==null)return Result.success()
                    val covered=knownEdge(start)
                    var end=start+1
                    while(end<points.lastIndex && end-start<255 && knownEdge(end)==covered)end++
                    val found=try {if(covered)emptyList() else lookup(points.subList(start,end+1),settings)}
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){failed=true;break}
                    store.complete(id,revision,{old->
                        val merged=(old.sections+found).distinct()
                        require(merged.size<=20000)
                        old.copy(sections=merged,nextPoint=end,prepared=end==points.lastIndex,
                            status=if(end<points.lastIndex)"identifying" else if(merged.isEmpty())"no_motorways" else "scheduled")
                    })
                    start=end
                    if(start<points.lastIndex && android.os.SystemClock.elapsedRealtime()-batchStarted>90000) {
                        val latest=active()?:return Result.success()
                        if(latest.sections.isNotEmpty() && TrafficScheduler.due(latest.departure,latest.leadOverride?:state.leadMinutes,System.currentTimeMillis())==0L)break
                        TrafficScheduler.afterPreparation(applicationContext,latest,state,0);return Result.success()
                    }
                }
                d=active()?:return Result.success()
                if(failed) {
                    val delay=TrafficScheduler.due(d.departure,d.leadOverride?:state.leadMinutes,System.currentTimeMillis())
                    if(delay>1000 && !retryable()) {
                        store.complete(id,revision,{it.copy(status="failed_retry",detail="sections")})
                        TrafficScheduler.afterPreparation(applicationContext,d,state,delay)
                        return Result.success()
                    }
                    if(d.sections.isEmpty() || delay>1000)error("sections")
                }
            }
            if(d.sections.isEmpty())return Result.success()
            if(TrafficScheduler.due(d.departure,d.leadOverride?:state.leadMinutes,System.currentTimeMillis())>1000) {
                TrafficScheduler.afterPreparation(applicationContext,d,state);return Result.success()
            }
            stage="reports"
            val roads=d.sections.groupBy {it.road}
            val now=System.currentTimeMillis()
            val fresh=d.prepared && now-d.reportTime in 0L..300000L && d.status !in setOf("scheduled","identifying")
            val reports=(if(fresh)d.reports else emptyMap()).toMutableMap()
            val timestamp=if(fresh)d.reportTime else now
            val deadline=android.os.SystemClock.elapsedRealtime()+120000
            var previouslySent=d.notified
            suspend fun checkpoint() {
                val missing=roads.keys-reports.keys
                val assessment=TrafficPolicy.combine(reports.values.flatten())
                val significant=assessment.significant(d.baselineMinutes,d.bufferMinutes,state.thresholdMinutes)
                val coverage=if(d.prepared) "" else tr(lang," Motorway lookup incomplete."," Abschnittssuche unvollständig.")
                val partial=if(missing.isEmpty())"" else tr(lang,"Unchecked: ","Ungeprüft: ")+missing.joinToString()+"."
                val detail=(if(significant)TrafficNotifications.message(lang,d,assessment)+"\n" else "")+partial+coverage
                val allowed=runCatching {TrafficNotifications.allowed(applicationContext)}.getOrDefault(false)
                var deliveryFailed=false
                val changed=d.detail!=detail
                store.complete(id,revision,{it.copy(reports=reports.toMap(),reportTime=timestamp,
                    status=if(missing.isEmpty() && d.prepared) {if(significant)"warning" else "checked"} else if(retryable())"partial_retry" else "partial",
                    checkedAt=if(missing.isEmpty() && d.prepared)System.currentTimeMillis() else 0,
                    notified=significant && allowed,detail=detail)}, {next->
                    if(significant && allowed && (!previouslySent || changed)) {
                        try {TrafficNotifications.show(applicationContext,lang,next,detail)}
                        catch(_:RuntimeException){deliveryFailed=true}
                    } else if(!significant && previouslySent && missing.isEmpty() && d.prepared) {
                        TrafficNotifications.cancel(applicationContext,id)
                    }
                })
                if(deliveryFailed)store.complete(id,revision,{it.copy(notified=false)})
                previouslySent=significant && allowed && !deliveryFailed
                d=d.copy(detail=detail)
            }
            for((road,sections) in roads) {
                if(road in reports)continue
                if(active()==null)return Result.success()
                if(android.os.SystemClock.elapsedRealtime()>=deadline)break
                try {reports[road]=TrafficPolicy.matches(route,warnings(road),sections)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){continue}
                checkpoint()
            }
            if(d.prepared && roads.keys.all {it in reports})return Result.success()
            checkpoint()
            return if(retryable())Result.retry() else Result.failure()
        }catch(e:CancellationException){throw e}
        catch(_:Exception) {
            val retry=stage!="geometry" && retryable()
            store.complete(id,revision,{it.copy(status=if(retry)"failed_retry" else "failed",detail=stage)})
            return if(retry)Result.retry() else Result.failure()
        }
    }
}
