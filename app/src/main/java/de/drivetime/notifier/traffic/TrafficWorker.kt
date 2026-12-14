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

    override suspend fun doWork():Result = TrafficServer.exclusive(inputData.getString("revision").orEmpty()) { executeCheck() }
    private suspend fun executeCheck():Result {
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
            val config=TrafficOptions(applicationContext)
            val general=config.live && ProviderPolicy.exportable(d.provider)
            val due=TrafficScheduler.due(d.departure,d.leadOverride?:state.leadMinutes,System.currentTimeMillis())
            var live:LiveReport?=null
            suspend fun fetchLive() {
                if(!general || due>1000)return
                stage="reports"
                live=try {
                    TrafficServer(applicationContext,requireNotNull(config.url),true).live(d,route){active()!=null}
                } catch(e:CancellationException){throw e}
                catch(_:Exception){null}
            }
            if(config.first || !config.motorway)fetchLive()
            if(!config.motorway && due>1000) {
                TrafficScheduler.afterPreparation(applicationContext,d,state,due)
                return Result.success()
            }
            if(!d.prepared && config.motorway && (live?.coverage?:0.0)<99.99999) {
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
                    if(!general && (d.sections.isEmpty() || delay>1000))error("sections")
                }
            }
            if(d.sections.isEmpty() && !general && config.motorway)return Result.success()
            if(TrafficScheduler.due(d.departure,d.leadOverride?:state.leadMinutes,System.currentTimeMillis())>1000) {
                TrafficScheduler.afterPreparation(applicationContext,d,state);return Result.success()
            }
            stage="reports"
            val byEdge=route.zipWithNext {a,b->listOf(a,b)}
            val allRoads=if(config.motorway)d.sections.groupBy {it.road} else emptyMap()
            val motorwayComplete=d.prepared && allRoads.isNotEmpty() && d.sections.map {it.points}.toSet().containsAll(byEdge)
            if(!config.first && config.motorway && !motorwayComplete)fetchLive()
            val server=live
            val covered=BooleanArray(route.lastIndex)
            server?.ranges?.forEach {r->for(i in r.first until r.last)covered[i]=true}
            val missingEdges=byEdge.filterIndexed {i,_->!covered[i]}.toSet()
            val roads=allRoads.mapValues {(_,sections)->sections.filter {it.points in missingEdges}}.filterValues {it.isNotEmpty()}
            val complete=covered.all {it} || (d.prepared && (!general && roads.isNotEmpty() ||
                roads.values.flatten().map {it.points}.toSet().containsAll(missingEdges)))
            if(server==null && roads.isEmpty())error("reports")
            val now=System.currentTimeMillis()
            val fresh=d.prepared && now-d.reportTime in 0L..300000L && d.status !in setOf("scheduled","identifying")
            val reports=(if(fresh && !general)d.reports else emptyMap()).toMutableMap()
            if(server!=null)reports["server"]=server.hits
            val timestamp=if(fresh)d.reportTime else now
            val deadline=android.os.SystemClock.elapsedRealtime()+120000
            var previouslySent=d.notified
            suspend fun checkpoint() {
                if(server!=null && (!config.live || server.expires<=System.currentTimeMillis()))error("reports")
                val missing=roads.keys-reports.keys
                val assessment=TrafficPolicy.combine(reports.values.flatten())
                val significant=assessment.significant(d.baselineMinutes,d.bufferMinutes,state.thresholdMinutes)
                val provenance=if(server==null)"" else server.source+" · "+server.coverage.toInt()+"% · "+java.time.Instant.ofEpochMilli(server.generated)+"\n"
                val coverage=if(complete) "" else tr(lang," Coverage incomplete."," Abdeckung unvollständig.")
                val partial=if(missing.isEmpty())"" else tr(lang,"Unchecked: ","Ungeprüft: ")+missing.joinToString()+"."
                val detail=provenance+(if(significant)TrafficNotifications.message(lang,d,assessment)+"\n" else "")+partial+coverage
                val allowed=runCatching {TrafficNotifications.allowed(applicationContext)}.getOrDefault(false)
                var deliveryFailed=false
                val changed=d.detail!=detail
                store.complete(id,revision,{it.copy(reports=reports.toMap(),reportTime=timestamp,
                    status=if(missing.isEmpty() && complete) {if(significant)"warning" else "checked"} else if(retryable())"partial_retry" else "partial",
                    checkedAt=if(missing.isEmpty() && complete)System.currentTimeMillis() else 0,
                    notified=significant && allowed,detail=detail)}, {next->
                    if(significant && allowed && (!previouslySent || changed)) {
                        try {TrafficNotifications.show(applicationContext,lang,next,detail)}
                        catch(_:RuntimeException){deliveryFailed=true}
                    } else if(!significant && previouslySent && missing.isEmpty() && complete) {
                        TrafficNotifications.cancel(applicationContext,id)
                    }
                })
                if(deliveryFailed)store.complete(id,revision,{it.copy(notified=false)})
                previouslySent=significant && allowed && !deliveryFailed
                d=d.copy(detail=detail)
            }
            if(server!=null && roads.isNotEmpty())checkpoint()
            for((road,sections) in roads) {
                if(road in reports)continue
                if(active()==null || !config.motorway)return Result.success()
                if(android.os.SystemClock.elapsedRealtime()>=deadline)break
                try {reports[road]=TrafficPolicy.matches(route,warnings(road),sections)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){continue}
                checkpoint()
            }
            if(complete && roads.keys.all {it in reports}) {
                if(roads.isEmpty() || fresh)checkpoint()
                return Result.success()
            }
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
