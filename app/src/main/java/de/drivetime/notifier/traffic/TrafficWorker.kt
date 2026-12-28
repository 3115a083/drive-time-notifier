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
    internal open suspend fun liveReport(base:String,d:WatchedDrive,route:List<RoadPoint>,valid:suspend ()->Boolean)=
        TrafficServer(applicationContext,base,true).live(d,route,valid)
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
            val order=config.order
            val candidates=config.incidents.filter {it!="server" || ProviderPolicy.exportable(d.provider)}
            val bw=config.selected("bw") && RegionalWorks.applicable(route)
            val general=bw || candidates.isNotEmpty() || config.selected("google")
            if(!general && !config.motorway) {
                store.complete(id,revision,{it.copy(status="no_source")})
                return Result.success()
            }
            fun remaining()=TrafficScheduler.due(d.departure,d.leadOverride?:state.leadMinutes,System.currentTimeMillis())
            val attempted=mutableSetOf<String>()
            var live:LiveReport?=null
            var owner=""
            suspend fun fetchLive(beforeMotorway:Boolean=false) {
                if(!general || remaining()>1000)return
                stage="reports"
                for(source in candidates) {
                    if(beforeMotorway && config.motorway && order.indexOf(source)>order.indexOf("motorway"))break
                    if(!attempted.add(source))continue
                    suspend fun valid()=active()!=null && source in config.incidents && config.order==order
                    if(!valid())return
                    val report=try {
                        if(source=="server")liveReport(requireNotNull(config.url),d,route,::valid)
                        else {
                            val recalc=d.provider!=source && !ProviderPolicy.exportable(d.provider)
                            val track=if(!recalc)route else {
                                val estimate=recalculate(applicationContext,settings,source,
                                    de.drivetime.notifier.model.RouteRequest(d.origin,d.destination,d.arrival))
                                PolylineDecoder.decode(estimate.encodedPolyline).map {RoadPoint(it.latitude,it.longitude)}
                            }
                            val events=TrafficProducts.query(applicationContext,settings,source,track,active=::valid)
                            val now=System.currentTimeMillis()
                            val label=RoutingProvider.entries.first {it.id==source}.displayName+
                                if(recalc)tr(lang," (recalculated)"," (neu berechnet)") else ""
                            LiveReport(TrafficPolicy.matches(track,events),listOf(route.indices),100.0,now,now+60000,label)
                        }
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){continue}
                    if(!valid())return
                    if(report.coverage>(live?.coverage?:-1.0)){live=report;owner=source}
                    if(report.coverage>=99.99999)return
                }
            }
            fetchLive(true)
            if(!config.motorway && remaining()>1000) {
                TrafficScheduler.afterPreparation(applicationContext,d,state,remaining())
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
                            status=if(end<points.lastIndex)"identifying" else if(merged.isEmpty() && !general)"no_motorways" else "scheduled")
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
                    if(delay>1000 || (!general && d.sections.isEmpty()))error("sections")
                }
            }
            if(d.sections.isEmpty() && !general && config.motorway) {
                store.complete(id,revision,{it.copy(status="no_motorways")})
                return Result.success()
            }
            if(TrafficScheduler.due(d.departure,d.leadOverride?:state.leadMinutes,System.currentTimeMillis())>1000) {
                TrafficScheduler.afterPreparation(applicationContext,d,state);return Result.success()
            }
            stage="reports"
            val byEdge=route.zipWithNext {a,b->listOf(a,b)}
            val allRoads=if(config.motorway)d.sections.groupBy {it.road} else emptyMap()
            val motorwayComplete=d.prepared && allRoads.isNotEmpty() && d.sections.map {it.points}.toSet().containsAll(byEdge)
            if(!motorwayComplete && (live?.coverage?:0.0)<99.99999)fetchLive()
            var google:GoogleTraffic?=null
            if(config.selected("google") && live?.eta==null && (config.selected("intensity") || (live==null && !motorwayComplete)) && active()!=null) {
                try {
                    require(!de.drivetime.notifier.security.SecureApiKeyStore(applicationContext).read(RoutingProvider.GOOGLE).isNullOrBlank())
                    val ends=addressPoints(applicationContext,settings,d.origin,d.destination)
                    TrafficProducts.query(applicationContext,settings,"google",ends,onGoogle={google=it}){
                        active()!=null && config.selected("google") && config.order==order
                    }
                }catch(e:CancellationException){throw e}
                catch(_:Exception){google=null}
            }
            val regional=if(bw && active()!=null)try {
                val works=RegionalWorks.load(d.departure,minOf(d.arrival,d.departure+(d.driveSeconds?:86400L)*1000),lang)
                TrafficPolicy.matches(route,works).distinctBy {it.id.removeSuffix(":reverse")}
            } catch(e:CancellationException){throw e}
            catch(_:Exception){null} else null
            val server=live
            val covered=BooleanArray(route.lastIndex)
            server?.ranges?.forEach {r->for(i in r.first until r.last)covered[i]=true}
            val missingEdges=byEdge.filterIndexed {i,_->!covered[i]}.toSet()
            val roads=allRoads.mapValues {(_,sections)->sections.filter {it.points in missingEdges}}.filterValues {it.isNotEmpty()}
            val regionalOnly=regional!=null && candidates.isEmpty() && !config.selected("google") && roads.isEmpty()
            val complete=regionalOnly || (google!=null && server==null && roads.isEmpty()) || covered.all {it} || (d.prepared && (!general && roads.isNotEmpty() ||
                roads.values.flatten().map {it.points}.toSet().containsAll(missingEdges)))
            if(server==null && roads.isEmpty() && google==null && regional==null)error("reports")
            val now=System.currentTimeMillis()
            val fresh=d.prepared && now-d.reportTime in 0L..300000L && d.status !in setOf("scheduled","identifying")
            val reports=(if(fresh && !general)d.reports else emptyMap()).toMutableMap()
            if(regional!=null)reports["bw"]=regional.filter {it.blocked}
            if(server!=null)reports["server"]=server.hits
            val timestamp=if(fresh)d.reportTime else now
            val deadline=android.os.SystemClock.elapsedRealtime()+120000
            var previouslySent=d.notified
            var retryDelivery=false
            suspend fun saveResult(next:WatchedDrive, message:String?, send:Boolean) {
                // complete revalidates the revision and departure under the store lock.
                store.complete(id,revision,{ current ->
                    val updated=current.copy(reports=next.reports,reportTime=next.reportTime,
                        checkedAt=next.checkedAt,status=next.status,detail=next.detail,notified=next.notified)
                    val saved=if(message!=null && send) {
                        val result=postWarning { TrafficNotifications.show(applicationContext,lang,updated,message) }
                        retryDelivery=result==Delivery.FAILED
                        updated.deliveryResult(result)
                    } else {
                        if(message==null && previouslySent && next.checkedAt>0)
                            TrafficNotifications.cancel(applicationContext,id)
                        updated
                    }
                    previouslySent=saved.notified
                    saved
                })
            }
            suspend fun checkpoint() {
                if(server!=null && (owner !in config.incidents || order!=config.order || server.expires<=System.currentTimeMillis()))error("reports")
                val missing=roads.keys-reports.keys
                val assessment=TrafficPolicy.combine(reports.values.flatten())
                val comparison=(server?.eta?:google?.seconds)?.let {compareEta(d,it,state.thresholdMinutes,System.currentTimeMillis())}
                val significant=assessment.blocked || assessment.uncertain || (comparison?.atRisk ?:
                    if(server!=null && d.baselineMinutes>0)assessment.delayMinutes>=state.thresholdMinutes
                    else assessment.significant(d.baselineMinutes,d.bufferMinutes,state.thresholdMinutes))
                val provenance=when {
                    server==null->""
                    owner=="server"->server.source+" · "+server.coverage.toInt()+"% · "+java.time.Instant.ofEpochMilli(server.generated)+"\n"
                    else->server.source+tr(lang," · route queried, actual coverage unknown"," · Strecke abgefragt, tatsächliche Abdeckung unbekannt")+"\n"
                }
                val coverage=if(complete) "" else tr(lang," Coverage incomplete."," Abdeckung unvollständig.")
                val partial=if(missing.isEmpty())"" else tr(lang,"Unchecked: ","Ungeprüft: ")+missing.joinToString()+"."
                val etaNote=if(comparison==null)"" else {
                    val heading=when {
                        comparison.late->tr(lang,"Appointment at risk","Termin gefährdet")
                        comparison.atRisk->tr(lang,"Arrival buffer at risk","Ankunftspuffer gefährdet")
                        else->tr(lang,"Within plan","Im Zeitplan")
                    }
                    val whenToLeave=if(comparison.now)tr(lang,"Leave now","Jetzt los") else
                        java.time.Instant.ofEpochMilli(comparison.departure).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
                    heading+" · "+whenToLeave+" · "+tr(lang,"Personal buffer","Persönlicher Puffer")+" "+d.personal+" min\n"
                }
                val source=listOfNotNull(server?.source,"Autobahn GmbH".takeIf {roads.isNotEmpty()},
                    "MobiData BW".takeIf {regional!=null}).joinToString(" / ")
                val worksNote=when {
                    !bw->""
                    regional==null->tr(lang,"BW roadworks unavailable","BW-Baustellen nicht erreichbar")+"\n"
                    else->"MobiData BW · "+tr(lang,"Roadworks and closures","Baustellen und Sperrungen")+" "+regional.size+
                        regional.take(3).joinToString(""){" · "+it.title}+"\n"
                }
                val intensity=google?.let {g->
                    "Google Maps · "+tr(lang,"Recalculated","Neu berechnet")+" · "+((g.seconds+59)/60)+" min · "+
                        tr(lang,"Slow or congested sections","Langsame Abschnitte oder Stau")+" "+g.intervals.count {it.third!="NORMAL"}+"\n"
                }.orEmpty()
                val detail=etaNote+intensity+provenance+worksNote+(if(significant && assessment.details.isNotEmpty())
                    TrafficNotifications.message(lang,d,assessment,server!=null,server?.eta?:google?.seconds,compact=false)+"\n"+source+"\n" else "")+partial+coverage
                val finished=missing.isEmpty() && complete
                val next=d.copy(reports=reports.filterKeys {it!="server" && it!="bw"},reportTime=timestamp,
                    status=if(finished) {if(significant)"warning" else "checked"} else if(retryable())"partial_retry" else "partial",
                    checkedAt=if(finished)System.currentTimeMillis() else 0,
                    notified=previouslySent && (significant || !finished),detail=detail)
                val message=if(significant) TrafficNotifications.message(lang,d,assessment,server!=null,server?.eta?:google?.seconds) else null
                saveResult(next,message,!previouslySent || d.detail!=detail)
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
            if(general && server==null && motorwayComplete && roads.keys.any {it !in reports}) {
                fetchLive()
                val fallback=live
                if(fallback!=null && fallback.coverage>=99.99999 && active()!=null) {
                    val assessment=TrafficPolicy.combine(reports.values.flatten()+fallback.hits)
                    val warn=assessment.significant(d.baselineMinutes,d.bufferMinutes,state.thresholdMinutes)
                    val message=if(warn)TrafficNotifications.message(lang,d,assessment,true) else fallback.source+" · 100% "
                    val next=d.copy(checkedAt=System.currentTimeMillis(),notified=false,
                        detail=if(warn) TrafficNotifications.message(lang,d,assessment,true,compact=false)+"\n"+fallback.source+" / Autobahn GmbH" else message,
                        status=if(warn)"warning" else "checked")
                    saveResult(next,message.takeIf {warn},true)
                    if(retryDelivery && retryable())return Result.retry()
                    return Result.success()
                }
            }
            if(complete && roads.keys.all {it in reports}) {
                if(roads.isEmpty() || fresh)checkpoint()
                if(retryDelivery && retryable())return Result.retry()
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

internal data class ArrivalRisk(val atRisk:Boolean,val late:Boolean,val departure:Long,val now:Boolean)
internal fun compareEta(d:WatchedDrive,eta:Long,threshold:Int,now:Long):ArrivalRisk? {
    val personal=d.personal?:return null
    val plan=d.driveSeconds?:return null
    val budget=plan+(d.bufferMinutes-personal)*60L
    val next=d.departure+(budget-eta)*1000L
    return ArrivalRisk(eta>budget,eta-budget-personal*60L>=threshold*60L,maxOf(now,next),next<=now)
}
