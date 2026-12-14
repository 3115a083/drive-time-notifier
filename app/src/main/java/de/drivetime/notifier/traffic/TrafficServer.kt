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
        !it.contains('?') && !it.contains('%') && it.split('/').none {p->p=="." || p==".."}
    }
}
internal class TrafficOptions(context:Context) {
    val prefs=context.applicationContext.getSharedPreferences("traffic_sources",Context.MODE_PRIVATE)
    val forecast get()=prefs.getBoolean("forecast",false)
    val motorway get()=prefs.getBoolean("motorway",true)
    val first get()=prefs.getBoolean("serverFirst",true)
    val url get()=ProviderPolicy.endpoint(prefs.getString("url","").orEmpty())
    val enabled get()=prefs.getBoolean("server",false) && url!=null
    val cap get()=prefs.getInt("cap",100)
    val live get()=enabled && "incidents" in prefs.getString("products","").orEmpty()
    val predicts get()=forecast && enabled && "forecast" in prefs.getString("products","").orEmpty()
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
            check(r.code==200 && r.body.contentType()?.subtype=="json")
            JSONObject(r.body.readStringLimited(2097152))
        }
    }
    suspend fun test(active:suspend ()->Boolean):Capabilities {
        val health=call("health",active=active)
        health.integer("schemaVersion",1,1)
        require(health.getString("status")=="ok")
        return Capabilities.parse(call("capabilities",active=active))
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

internal suspend fun enrichTraffic(context:Context,settings:AppSettings,route:RouteEstimate,arrival:Long):RouteEstimate =
    withContext(Dispatchers.IO) {
        val config=TrafficOptions(context)
        if(!config.forecast)return@withContext route
        val f=try {
            if(config.predicts && ProviderPolicy.exportable(route.providerId))
                TrafficServer(context,requireNotNull(config.url)).predict(route,arrival,settings) else null
        } catch(e:CancellationException){throw e}
        catch(_:Exception){null}
        if(!config.forecast)return@withContext route
        route.copy(forecastRequested=true,forecast=f,durationSeconds=f?.expected?:route.durationSeconds,
            staticDurationSeconds=f?.freeFlow?:route.staticDurationSeconds)
    }
