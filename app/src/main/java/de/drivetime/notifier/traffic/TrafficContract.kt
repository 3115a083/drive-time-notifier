package de.drivetime.notifier.traffic

import org.json.*
import java.time.Instant
import kotlin.math.*

data class Forecast(
    val id:String, val source:String, val generated:Long, val expires:Long,
    val start:Long, val end:Long, val coverage:Double,
    val freeFlow:Long?, val expected:Long?, val risk:Double?, val samples:Int?,
    val quantiles:Map<Int,Long>, val unstable:Boolean=false
) {
    fun reserve(expectedSeconds:Long,percentile:Int):Int? = quantiles[percentile]?.let {
        ((max(0L,it-expectedSeconds)+59)/60).toInt()
    }
}

internal data class LiveReport(val hits:List<TrafficPolicy.Hit>,val ranges:List<IntRange>,
    val coverage:Double,val generated:Long,val expires:Long,val source:String,val eta:Long?=null)

internal fun JSONObject.integer(key:String,min:Long=0,max:Long=604800):Long {
    val n=get(key)
    require(n is Long || n is Int)
    return (n as Number).toLong().also {require(it in min..max)}
}
internal fun JSONObject.time(key:String):Long {
    val raw=getString(key)
    require(raw.endsWith("Z"))
    return Instant.parse(raw).toEpochMilli()
}
private fun JSONObject.label(key:String)= (get(key) as String).also {
    require(it.isNotBlank() && it.length<=128 && it.none { c-> c.isISOControl() || Character.getType(c)==Character.FORMAT.toInt() })
}
private fun JSONObject.percent(key:String)=(get(key) as Number).toDouble().also {require(it in 0.0..100.0)}
private fun JSONObject.array(key:String,max:Int,min:Int=1):List<Any> {
    val a=getJSONArray(key)
    require(a.length() in min..max)
    return List(a.length()){a.get(it)}
}
internal data class Capabilities(val products:Set<String>,val points:Int,val age:Int,val sources:Map<String,String>) {
    companion object {
        fun parse(j:JSONObject):Capabilities {
            j.integer("schemaVersion",1,1)
            j.label("providerName")
            require("DE" in j.array("countries",250))
            require(j.array("roadClasses",100).all {it is String && it.isNotBlank()})
            val products=j.array("capabilities",32).map {it as String}.intersect(setOf("forecast","incidents"))
            require(products.isNotEmpty())
            val sources=j.array("dataSources",64).associate {
                val s=it as JSONObject
                s.label("license")
                s.label("id") to s.label("attribution")
            }
            return Capabilities(products,j.integer("maxRoutePoints",2,12000).toInt(),j.integer("maxAgeSeconds",1,86400).toInt(),sources)
        }
    }
}

internal class TrafficQuery(val id:String,val points:List<RoadPoint>,val departure:Long,val arrival:Long,
    val reference:Long?,val capabilities:Capabilities) {
    private val distances=DoubleArray(points.size)
    init {
        require(points.size in 2..capabilities.points)
        for(i in 1..points.lastIndex) {
            val a=points[i-1];val b=points[i]
            distances[i]=distances[i-1]+hypot(a.x-b.x,a.y-b.y)
        }
        require(distances.last()>0)
    }
    fun body()=JSONObject().apply {
        put("schemaVersion",1);put("routeId",id)
        put("geometry",JSONObject().put("type","LineString").put("coordinates",JSONArray(points.map {listOf(it.lon,it.lat)})))
        put("departureAt",Instant.ofEpochMilli(departure).toString())
        put("arriveBy",Instant.ofEpochMilli(arrival).toString())
        put("referenceDurationSeconds",reference);put("referenceKind",if(reference==null)"unknown" else "static")
        put("trafficThresholdDelaySeconds",300);put("timeZone","Europe/Berlin")
    }
    private fun JSONObject.span():IntRange {
        val a=integer("fromIndex",0,points.lastIndex.toLong()-1).toInt()
        return a..integer("toIndex",a+1L,points.lastIndex.toLong()).toInt()
    }
    private fun validate(j:JSONObject,now:Long,live:Boolean):LiveReport {
        j.integer("schemaVersion",1,1)
        require(j.label("routeId")==id)
        val generated=j.time("generatedAt")
        val ttl=min(capabilities.age,if(live)300 else 86400)*1000L
        val expiry=min(j.time("validUntil"),generated+ttl)
        require(generated<=now+30000 && expiry>now && expiry>generated)
        val ranges=j.array("coveredRanges",points.size,0).map {(it as JSONObject).span()}
        require(ranges.zipWithNext().all {it.first.last<=it.second.first})
        val coverage=ranges.sumOf {distances[it.last]-distances[it.first]}*100/distances.last()
        require(abs(j.percent("coveragePercent")-coverage)<=1)
        return LiveReport(emptyList(),ranges,coverage.coerceAtMost(100.0),generated,expiry,"")
    }
    fun forecast(j:JSONObject,now:Long):Forecast {
        val meta=validate(j,now,false)
        val start=j.time("windowStart");val end=j.time("windowEnd")
        require(departure in start until end && end-start in 1..86400000L)
        require(j.label("timeZone")=="Europe/Berlin" && j.integer("trafficThresholdDelaySeconds")==300L)
        require(meta.coverage>=90)
        val source=j.array("sourceIds",16).map {capabilities.sources.getValue(it as String)}.distinct().joinToString()
        val free=if(j.isNull("freeFlowDurationSeconds"))null else j.integer("freeFlowDurationSeconds",1)
        val expected=if(j.isNull("expectedDurationSeconds"))null else j.integer("expectedDurationSeconds",1)
        require(meta.coverage>=99.99999 || j.optString("method")=="empirical_full_route")
        val n=if(j.isNull("sampleCount"))null else j.integer("sampleCount",1,1000000000).toInt()
        val empirical=n!=null && n>=30 && j.optString("method")=="empirical_full_route" &&
            j.time("samplePeriodStart")<j.time("samplePeriodEnd") && j.time("samplePeriodEnd")<=meta.generated
        val risk=if(empirical && free!=null && j.optString("referenceKind")=="free_flow" &&
            !j.isNull("trafficProbabilityPercent"))j.percent("trafficProbabilityPercent") else null
        val qs=mutableMapOf<Int,Long>()
        j.optJSONObject("durationPercentiles")?.let {obj->
            for(p in listOf(50,80,90,95))if(!obj.isNull("p$p")) {
                val v=obj.integer("p$p",1)
                require(v>=(qs.values.lastOrNull()?:0L))
                qs[p]=v
            }
        }
        val safe=qs.filterKeys {empirical && (it<=80 || (n!!>=100 && j.opt("calibrated")==true))}
        require(expected!=null || safe.isNotEmpty() || risk!=null)
        return Forecast(id,source,meta.generated,meta.expires,start,end,meta.coverage,free,expected,risk,n,safe)
    }
    fun incidents(j:JSONObject,now:Long):LiveReport {
        val meta=validate(j,now,true)
        val sources=linkedSetOf<String>()
        val hits=j.array("incidents",500,0).mapNotNull {
            val event=it as JSONObject
            val span=event.span()
            require(meta.ranges.any {it.first<=span.first && it.last>=span.last})
            val source=event.label("sourceId")
            sources+=capabilities.sources.getValue(source)
            val direction=event.label("direction")
            if(direction=="opposite")return@mapNotNull null
            require(direction=="along_route")
            val observed=event.time("observedAt")
            require(observed in (now-300000)..(meta.generated+30000))
            if(!event.isNull("endAt") && event.time("endAt")<=departure)return@mapNotNull null
            if(!event.isNull("startAt") && event.time("startAt")>arrival)return@mapNotNull null
            val seconds=if(event.isNull("delaySeconds"))null else event.integer("delaySeconds",0,86400)
            val category=event.label("category")
            val major=event.label("severity") in setOf("major","critical","severe")
            TrafficPolicy.Hit(distances[span.first],distances[span.last],((seconds?:0)+59).toInt()/60,
                seconds==null && (major || category=="jam"),event.get("closed") as Boolean,
                "$category [#"+span.first+".."+span.last+"]",source+":"+event.label("id"))
        }
        val eta=if(!j.isNull("expectedDurationSeconds") && meta.coverage>=99.99999 &&
            departure in j.time("windowStart") until j.time("windowEnd")) j.integer("expectedDurationSeconds",1) else null
        return meta.copy(hits=hits,eta=eta,source=sources.ifEmpty {capabilities.sources.values.toSet()}.joinToString().take(512))
    }
}
