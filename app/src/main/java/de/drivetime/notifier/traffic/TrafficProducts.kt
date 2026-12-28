package de.drivetime.notifier.traffic

import android.content.Context
import de.drivetime.notifier.data.*
import de.drivetime.notifier.network.*
import de.drivetime.notifier.routing.RequestBudgetStore
import de.drivetime.notifier.security.SecureApiKeyStore
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.*
import java.util.concurrent.TimeUnit

internal val testRoad=listOf(RoadPoint(52.5163,13.3777),RoadPoint(52.5138,13.3919))

internal object TrafficOrder {
    val ids=listOf("tomtom","here","google","server","motorway","mobilithek","stats")
    fun restore(saved:String?,serverFirst:Boolean):List<String> {
        val defaults=if(serverFirst) ids else ids.map {when(it){"server"->"motorway";"motorway"->"server";else->it}}
        return (saved.orEmpty().split(',').filter {it in ids}+defaults).distinct()
    }
}

internal class TrafficHttpFailure(val status:Int):Exception()
internal class TrafficLimit:Exception()
internal data class GoogleTraffic(val seconds:Long,val intervals:List<Triple<Int,Int,String>>)
internal object TrafficProducts {
    private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(15,TimeUnit.SECONDS).build()

    fun requests(id:String,points:List<RoadPoint>,key:String,job:String="",pessimisticAt:Long?=null):List<Request> {
        require(key.isNotBlank())
        fun get(url:String,params:Map<String,String>):Request {
            val builder=url.toHttpUrl().newBuilder()
            params.forEach { (name,value)->builder.addQueryParameter(name,value) }
            return Request.Builder().url(builder.build()).build()
        }
        return when(id) {
            "tomtom"->RestrictedIncidents.boxes(points).distinct().map { box ->
                get("https://api.tomtom.com/traffic/services/5/incidentDetails",mapOf(
                    "key" to key,"bbox" to box.joinToString(","),"timeValidityFilter" to "present",
                    "fields" to "{incidents{type,geometry{type,coordinates},properties{id,iconCategory,delay,startTime,endTime,lastReportTime}}}"))
            }
            "here"->points.windowed(250,249,true).filter {it.size>=2}.map {
                get("https://data.traffic.hereapi.com/v7/incidents",mapOf("apiKey" to key,
                    "in" to RestrictedIncidents.hereCorridor(it),"locationReferencing" to "shape"))
            }
            "stats"->{
                require(job.matches(Regex("[a-zA-Z0-9_-]{1,128}")))
                listOf(get("https://api.tomtom.com/traffic/trafficstats/status/1/$job",mapOf("key" to key)))
            }
            "google"->{
                require(points.size==2)
                fun waypoint(p:RoadPoint)=JSONObject().put("location",JSONObject().put("latLng",
                    JSONObject().put("latitude",p.lat).put("longitude",p.lon)))
                val body=JSONObject().put("origin",waypoint(points.first())).put("destination",waypoint(points.last()))
                    .put("travelMode","DRIVE").put("routingPreference","TRAFFIC_AWARE_OPTIMAL")
                    .put("extraComputations",JSONArray().put("TRAFFIC_ON_POLYLINE"))
                if(pessimisticAt!=null) {
                    body.put("trafficModel","PESSIMISTIC")
                    body.put("departureTime",java.time.Instant.ofEpochMilli(pessimisticAt).toString())
                }
                listOf(Request.Builder().url("https://routes.googleapis.com/directions/v2:computeRoutes")
                    .header("X-Goog-Api-Key",key)
                    .header("X-Goog-FieldMask","routes.duration,routes.polyline.encodedPolyline,routes.travelAdvisory.speedReadingIntervals")
                    .post(body.toString().toRequestBody("application/json".toMediaType())).build())
            }
            else->error("product")
        }
    }

    fun google(json:JSONObject):GoogleTraffic {
        val route=json.getJSONArray("routes").getJSONObject(0)
        val raw=route.getString("duration")
        require(raw.endsWith("s"))
        val seconds=raw.dropLast(1).toDouble().also {require(it in 1.0..604800.0)}
        val values=route.getJSONObject("travelAdvisory").getJSONArray("speedReadingIntervals")
        require(values.length() in 1..12000)
        var previous=0
        val spans=List(values.length()){i->
            val row=values.getJSONObject(i)
            val a=if(i==0 && !row.has("startPolylinePointIndex"))0 else row.integer("startPolylinePointIndex").toInt()
            val b=row.integer("endPolylinePointIndex").toInt()
            val speed=row.getString("speed")
            require(a==previous && b>a && speed in setOf("NORMAL","SLOW","TRAFFIC_JAM"))
            previous=b
            Triple(a,b,speed)
        }
        return GoogleTraffic(kotlin.math.ceil(seconds).toLong(),spans)
    }

    suspend fun exchange(request:Request,timeoutMillis:Long=15000,cooldown:(Long)->Unit):JSONObject {
        val call=client.newCall(request)
        call.timeout().timeout(timeoutMillis,TimeUnit.MILLISECONDS)
        return call.awaitResponse().use {response->
            if(response.code==429 || response.code==503) {
                val retry=response.header("Retry-After")
                cooldown(retry?.toLongOrNull() ?: runCatching {
                    java.time.ZonedDateTime.parse(retry,java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()-System.currentTimeMillis()/1000
                }.getOrNull() ?: 60)
            }
            if(response.code!=200)throw TrafficHttpFailure(response.code)
            require(response.body.contentType()?.subtype=="json")
            JSONObject(response.body.readStringLimited(2097152))
        }
    }

    suspend fun query(context:Context,settings:AppSettings,id:String,points:List<RoadPoint>,job:String="",
        onGoogle:(GoogleTraffic)->Unit={},pessimisticAt:Long?=null,active:suspend ()->Boolean):List<TrafficIncident> = withContext(Dispatchers.IO) {
        val provider=when(id) {
            "tomtom","stats"->RoutingProvider.TOMTOM
            "here"->RoutingProvider.HERE
            "google"->RoutingProvider.GOOGLE
            else->error("product")
        }
        val keys=SecureApiKeyStore(context)
        val key=requireNotNull(keys.read(provider))
        val product=when(id){"google"->"routes_pro";"stats"->"traffic_stats";else->"incidents"}
        val budget=RequestBudgetStore(context)
        val results=mutableListOf<TrafficIncident>()
        for(request in requests(id,points,key,job,pessimisticAt)) {
            ensureActive()
            check(active() && keys.read(provider)==key)
            try {
                budget.reserve(provider.id,settings.providerCaps.forProvider(provider),
                    settings.providerLimitPeriods.forProvider(provider),product=product)
            } catch(_:IllegalStateException){throw TrafficLimit()}
            val data=exchange(request,settings.providerTimeoutSeconds.forProvider(provider).coerceIn(1,300)*1000L){budget.cooldown(provider.id,product,it)}
            ensureActive()
            check(active() && keys.read(provider)==key)
            val now=System.currentTimeMillis()
            when(id) {
                "tomtom"->results.addAll(RestrictedIncidents.tomtom(data,now))
                "here"->results.addAll(RestrictedIncidents.here(data,now))
                "google"->onGoogle(google(data))
                "stats"->require(data.getString("jobId")==job && data.getString("jobState").isNotBlank())
            }
            require(results.size<=4000)
        }
        results.distinctBy {it.id}
    }
}

internal suspend fun recalculate(context:Context,settings:AppSettings,id:String,request:de.drivetime.notifier.model.RouteRequest):de.drivetime.notifier.model.RouteEstimate {
    val provider=RoutingProvider.entries.first {it.id==id}
    val keys=SecureApiKeyStore(context)
    require(!keys.read(provider).isNullOrBlank())
    val service=de.drivetime.notifier.routing.UnifiedRoutingService(context,settings.copy(routingProvider=provider),
        keys,RequestBudgetStore(context),true)
    return service.route(request).copy(providerId=id)
}


internal suspend fun addressPoints(context:Context,settings:AppSettings,origin:String,destination:String):List<RoadPoint> {
    val geocoder=de.drivetime.notifier.routing.PhotonSearchService(settings.photonBaseUrl,context.packageName,settings.photonEndpoints)
    suspend fun resolve(address:String):RoadPoint {
        val point=geocoder.geocode(address)
        return RoadPoint(requireNotNull(point.latitude),requireNotNull(point.longitude))
    }
    return listOf(resolve(origin),resolve(destination))
}
