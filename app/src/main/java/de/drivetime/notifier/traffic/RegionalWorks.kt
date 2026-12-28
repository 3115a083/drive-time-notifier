package de.drivetime.notifier.traffic

import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.network.*
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import okhttp3.*
import org.json.JSONObject
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

internal object RegionalWorks {
    const val url="https://api.mobidata-bw.de/datasets/traffic/roadworks/roadworks_geojson.json"
    private val client=OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
        .followSslRedirects(false).callTimeout(20,TimeUnit.SECONDS).build()
    private val lock=Mutex()
    private var cached:JSONObject?=null
    private var fetched=0L
    fun applicable(route:List<RoadPoint>)=route.zipWithNext().any {(a,b)->
        minOf(a.lat,b.lat)<=49.81 && maxOf(a.lat,b.lat)>=47.5 &&
            minOf(a.lon,b.lon)<=10.51 && maxOf(a.lon,b.lon)>=7.5
    }
    suspend fun load(departure:Long,arrival:Long,l:AppLanguage,test:Boolean=false)=withContext(Dispatchers.IO){
        lock.withLock {
            if(test || cached==null || System.currentTimeMillis()-fetched !in 0L..599999L) {
                val json=client.newCall(Request.Builder().url(url).build()).awaitResponse().use {
                    if(it.code!=200)throw TrafficHttpFailure(it.code)
                    JSONObject(it.body.readStringLimited(8L*1024*1024))
                }
                val events=parse(json,departure,arrival,l)
                cached=json
                fetched=System.currentTimeMillis()
                events
            } else parse(requireNotNull(cached),departure,arrival,l)
        }
    }

    fun parse(data:JSONObject,departure:Long,arrival:Long,l:AppLanguage):List<TrafficIncident> = buildList {
        require(data.getString("type")=="FeatureCollection")
        val features=data.getJSONArray("features")
        require(features.length()<=15000)
        for(i in 0 until features.length()){
            val feature=features.getJSONObject(i)
            val properties=feature.getJSONObject("properties")
            val start=OffsetDateTime.parse(properties.getString("starttime")).toInstant().toEpochMilli()
            val end=OffsetDateTime.parse(properties.getString("endtime")).toInstant().toEpochMilli()
            if(start>=arrival || end<=departure)continue
            val closed=when(properties.getString("type")){
                "CONSTRUCTION"->false
                "ROAD_CLOSED"->true
                else->continue
            }
            val geometry=feature.getJSONObject("geometry")
            val coords=geometry.getJSONArray("coordinates")
            val points=when(geometry.getString("type")){
                "LineString"->{
                    require(coords.length() in 2..20000)
                    List(coords.length()){val pair=coords.getJSONArray(it);RoadPoint(pair.getDouble(1),pair.getDouble(0))}
                }
                "Point"->listOf(RoadPoint(coords.getDouble(1),coords.getDouble(0)))
                else->continue
            }
            val title=if(closed)tr(l,"Closure","Sperrung") else tr(l,"Roadworks","Baustelle")
            val item=TrafficIncident("bw:"+properties.getString("id"),"$title · "+properties.optString("street").take(100),points,null,closed,false)
            add(item)
            if(properties.optString("direction")=="BOTH_DIRECTIONS")add(item.copy(points=points.reversed(),id=item.id+":reverse"))
        }
    }
}
