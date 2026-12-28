package de.drivetime.notifier.traffic

import android.content.Context
import de.drivetime.notifier.data.*
import de.drivetime.notifier.model.RouteEstimate
import de.drivetime.notifier.network.*
import de.drivetime.notifier.routing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object ProviderPolicy {
    // No new disclosure of proprietary or legacy geometry with unknown provenance.
    fun exportable(provider:String?)=provider in setOf("osrm","valhalla")
    fun endpoint(raw:String)=HttpsEndpoint.normalize(raw)?.takeIf {
        !it.trimEnd('/').endsWith("/v1") && !it.contains('?') && !it.contains('%') && it.split('/').none {p->p=="." || p==".."}
    }
}
internal class TrafficOptions(context:Context) {
    val prefs=context.applicationContext.getSharedPreferences("traffic_sources",Context.MODE_PRIVATE)
    val forecast get()=prefs.getBoolean("forecast",false)
    val motorway get()=prefs.getBoolean("motorway",true)
    val order get()=TrafficOrder.restore(prefs.getString("order",null),prefs.getBoolean("serverFirst",true))
    fun selected(id:String)=prefs.getBoolean(id,id=="motorway")
    val incidents get()=order.filter { when(it) {
        "server"->live
        "here","tomtom"->selected(it)
        else->false
    } }
    val url get()=ProviderPolicy.endpoint(prefs.getString("url","").orEmpty())
    val enabled get()=prefs.getBoolean("server",false) && url!=null
    val cap get()=prefs.getInt("cap",100)
    private val verified get()=prefs.getString("verified",null)?.let {fp->url?.let {EndpointSecurity.fingerprint(it)==fp}==true}?:true
    val live get()=enabled && verified && "incidents" in prefs.getString("products","").orEmpty()
    val predicts get()=forecast && enabled && verified && "forecast" in prefs.getString("products","").orEmpty()
}

internal class TrafficServer(context:Context,private val base:String,private val worker:Boolean=false) {
    private val options=TrafficOptions(context)
    private val budget=RequestBudgetStore(context)
    private val fingerprint=EndpointSecurity.fingerprint(base)
    companion object {
        private val client=OkHttpClient.Builder().endpointSecurity().retryOnConnectionFailure(false).build()
        private val locks=Array(32){Mutex()}
        private val cache=mutableMapOf<String,Forecast>()
        fun invalidate()=synchronized(cache){cache.clear()}
        private fun stripe(id:String)=locks[id.hashCode().and(31)]
        suspend fun <T> exclusive(id:String,block:suspend ()->T):T=stripe(id).withLock {block()}
    }
    private suspend fun call(path:String,body:JSONObject?=null,active:suspend ()->Boolean):JSONObject = withContext(Dispatchers.IO) {
        require(ProviderPolicy.endpoint(base)==base && fingerprint==EndpointSecurity.fingerprint(base))
        val request=Request.Builder().url("$base/v1/$path").endpointScope(base)
        body?.toString()?.toByteArray()?.let {
            require(it.size<=1048576)
            request.post(it.toRequestBody("application/json".toMediaType()))
        }
        val call=client.newCall(request.build())
        call.timeout().timeout(if(worker)30L else 15L,TimeUnit.SECONDS)
        ensureActive()
        check(active())
        budget.reserve("traffic_server",options.cap,LimitPeriod.DAILY,product=path)
        call.awaitResponse().use {r->
            ensureActive()
            if(r.code==429 || r.code==503) {
                val retry=r.header("Retry-After")
                val seconds=retry?.toLongOrNull()?:runCatching {
                    java.time.ZonedDateTime.parse(retry,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()-System.currentTimeMillis()/1000
                }.getOrNull()?:60
                budget.cooldown("traffic_server",path,seconds)
            }
            options.prefs.edit().putInt("http",r.code).apply()
            if(r.code!=200)throw TrafficHttpFailure(r.code)
            require(r.body.contentType()?.subtype=="json")
            JSONObject(r.body.readStringLimited(2097152))
        }
    }
    suspend fun test(active:suspend ()->Boolean):Capabilities {
        val health=call("health",active=active)
        health.integer("schemaVersion",1,1)
        require(health.getString("status")=="ok")
        val caps=Capabilities.parse(call("capabilities",active=active))
        val now=System.currentTimeMillis()
        val q=TrafficQuery(UUID.randomUUID().toString(),testRoad,now+600000,now+1500000,null,caps)
        if("forecast" in caps.products)q.forecast(call("forecast",q.body(),active),System.currentTimeMillis())
        if("incidents" in caps.products)q.incidents(call("incidents",q.body(),active),System.currentTimeMillis())
        check(active())
        return caps
    }
    suspend fun live(d:WatchedDrive,points:List<RoadPoint>,valid:suspend ()->Boolean):LiveReport {
        suspend fun active()=valid() && options.live && options.url==base && ProviderPolicy.exportable(d.provider)
        val caps=Capabilities.parse(call("capabilities",active=::active))
        require("incidents" in caps.products)
        val q=TrafficQuery(UUID.randomUUID().toString(),points,d.departure,d.arrival,null,caps)
        val report=q.incidents(call("incidents",q.body(),::active),System.currentTimeMillis())
        check(active())
        return report
    }
    suspend fun predict(route:RouteEstimate,arrival:Long,settings:AppSettings):Forecast? {
        fun active()=options.predicts && options.url==base && fingerprint==EndpointSecurity.fingerprint(base)
        require(ProviderPolicy.exportable(route.providerId))
        val key=digest(route.providerId+"|"+fingerprint+"|"+route.encodedPolyline+"|"+route.durationSeconds+"|"+arrival+"|"+settings.bufferMinutes+"|"+settings.dynamicBufferEnabled+"|"+settings.dynamicBufferLevel)
        return exclusive(key) {
            check(active())
            synchronized(cache){cache[key]}?.takeIf {it.expires>System.currentTimeMillis()}?.let {return@exclusive it}
            val points=PolylineDecoder.decode(route.encodedPolyline).map {RoadPoint(it.latitude,it.longitude)}
            val caps=Capabilities.parse(call("capabilities"){active()})
            require("forecast" in caps.products)
            var departure=arrival-route.durationSeconds*1000-settings.bufferMinutes*60000L
            var best:Forecast?=null
            var earliest=Long.MAX_VALUE
            for(attempt in 0..2) {
                val q=TrafficQuery(UUID.randomUUID().toString(),points,departure,arrival,route.durationSeconds,caps)
                val f=q.forecast(call("forecast",q.body()){active()},System.currentTimeMillis())
                check(active())
                val updated=route.copy(forecast=f,durationSeconds=f.expected?:route.durationSeconds)
                val next=arrival-updated.durationSeconds*1000-de.drivetime.notifier.core.DynamicArrivalBuffer.totalMinutes(settings,updated)*60000L
                if(next<earliest){earliest=next;best=f}
                if(next in f.start until f.end && (kotlin.math.abs(next-departure)<=120000 || attempt>0))break
                departure=next
            }
            best?.let {it.copy(unstable=earliest !in it.start until it.end)}?.takeIf {it.expires>System.currentTimeMillis()}?.also {
                synchronized(cache){
                    cache.entries.removeAll {e->e.value.expires<=System.currentTimeMillis()}
                    if(cache.size>=64)cache.clear()
                    cache[key]=it
                }
            }
        }
    }
}

internal val etaSources=setOf("tomtom","here","google")

internal suspend fun firstEstimate(
    original:RouteEstimate,order:List<String>,enabled:(String)->Boolean,
    fetch:suspend (String)->RouteEstimate?
):RouteEstimate {
    // A traffic-aware route already includes its own delay. Do not buy a second prediction.
    if(original.providerId in etaSources)return original.copy(forecastRequested=true,extraTrafficProvider=original.providerId)
    var distribution:Forecast?=null
    for(id in order.distinct()){
        if((id !in etaSources && id!="server") || !enabled(id))continue
        val candidate=try {fetch(id)}catch(e:CancellationException){throw e}catch(_:Exception){null}?:continue
        if(!enabled(id))continue
        if(id=="server" && candidate.forecast?.expected==null){
            distribution=candidate.forecast
            continue
        }
        if(candidate.durationSeconds<=0 || candidate.staticDurationSeconds<=0)continue
        // Preserve the complete matching route, distance and geometry, never transfer a delay between routes.
        return candidate.copy(forecastRequested=true,extraTrafficProvider=id.takeUnless {it=="server"})
    }
    return original.copy(forecastRequested=true,forecast=distribution)
}

internal suspend fun enrichTraffic(context:Context,settings:AppSettings,route:RouteEstimate,
    request:de.drivetime.notifier.model.RouteRequest,points:ResolvedRoutePoints,
    failed:Set<String>,automated:Boolean):RouteEstimate=withContext(Dispatchers.IO){
    val config=TrafficOptions(context)
    if(!config.forecast)return@withContext route
    val keys=de.drivetime.notifier.security.SecureApiKeyStore(context)
    val result=firstEstimate(route,config.order,{id->
        config.forecast && id !in failed && if(id=="server")config.predicts && ProviderPolicy.exportable(route.providerId)
        else config.selected(id) && !keys.read(RoutingProvider.fromId(id)).isNullOrBlank()
    }){id->
        if(id=="server"){
            TrafficServer(context,requireNotNull(config.url)).predict(route,request.arrivalMillis,settings)?.let {f->
                route.copy(forecast=f,durationSeconds=f.expected?:route.durationSeconds,
                    staticDurationSeconds=f.freeFlow?:route.staticDurationSeconds)
            }
        }else{
            val provider=RoutingProvider.fromId(id)
            UnifiedRoutingService(context,settings.copy(routingProvider=provider),keys,
                RequestBudgetStore(context),automated).routeResolved(request,points)
        }
    }
    if(!config.forecast)return@withContext route
    if(result.extraTrafficProvider!="google" || !config.selected("google") || !config.selected("scenario"))return@withContext result
    val ends=listOf(RoadPoint(points.originLatitude,points.originLongitude),RoadPoint(points.destinationLatitude,points.destinationLongitude))
    val at=maxOf(System.currentTimeMillis()+60000,request.arrivalMillis-result.durationSeconds*1000-settings.bufferMinutes*60000L)
    var scenario:GoogleTraffic?=null
    try {
        TrafficProducts.query(context,settings,"google",ends,onGoogle={scenario=it},pessimisticAt=at){
            config.forecast && config.selected("google") && config.selected("scenario")
        }
    }catch(e:CancellationException){throw e}catch(_:Exception){return@withContext result}
    result.copy(pessimisticSeconds=scenario?.seconds)
}
