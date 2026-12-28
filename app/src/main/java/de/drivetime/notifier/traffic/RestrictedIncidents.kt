package de.drivetime.notifier.traffic

import org.json.JSONObject
import kotlin.math.*

/** Decoders shared by explicit tests and scheduled checks. */
internal object RestrictedIncidents {
    fun boxes(route:List<RoadPoint>):List<List<Double>> {
        require(route.size in 2..12000)
        val boxes=mutableListOf<List<Double>>()
        var start=0
        while(start<route.lastIndex) {
            var end=start
            val a=route[start]
            var west=a.lon;var east=a.lon;var north=a.lat;var south=a.lat
            while(end<route.lastIndex) {
                val p=route[end+1]
                if(max(east,p.lon)-min(west,p.lon)>0.5 || max(north,p.lat)-min(south,p.lat)>0.4)break
                west=min(west,p.lon);east=max(east,p.lon);south=min(south,p.lat);north=max(north,p.lat)
                end++
            }
            require(end>start && boxes.size<40)
            boxes+=listOf(west-0.002,south-0.002,east+0.002,north+0.002)
            start=end
        }
        return boxes
    }
    fun hereCorridor(points:List<RoadPoint>):String {
        require(points.size in 2..1000)
        val alphabet="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val output=StringBuilder("BF")
        fun delta(x:Int) {
            var n=if(x<0)(x shl 1).inv() else x shl 1
            while(n>=32){output.append(alphabet[(n and 31) or 32]);n=n ushr 5}
            output.append(alphabet[n])
        }
        var lat=0;var lon=0
        for(p in points) {
            val a=(p.lat*100000).roundToInt();val b=(p.lon*100000).roundToInt()
            delta(a-lat);delta(b-lon);lat=a;lon=b
        }
        require(output.length<6000)
        return "corridor:$output;r=50"
    }
    fun tomtom(j:JSONObject,now:Long):List<TrafficIncident> {
        val array=j.getJSONArray("incidents")
        require(array.length()<=500)
        return (0 until array.length()).mapNotNull {i->
            val row=array.getJSONObject(i)
            val props=row.getJSONObject("properties")
            fun instant(field:String)=if(props.isNull(field)) null else
                java.time.OffsetDateTime.parse(props.getString(field)).toInstant().toEpochMilli()
            if((instant("endTime")?:Long.MAX_VALUE)<=now || (instant("startTime")?:Long.MIN_VALUE)>now)return@mapNotNull null
            instant("lastReportTime")?.let {require(it<=now+30000)}
            val g=row.getJSONObject("geometry")

            val coords=g.getJSONArray("coordinates")
            val points=if(g.getString("type")=="Point") {
                listOf(RoadPoint(coords.getDouble(1),coords.getDouble(0)))
            } else {
            require(g.getString("type")=="LineString" && coords.length() in 2..12000)
            List(coords.length()){val p=coords.getJSONArray(it);RoadPoint(p.getDouble(1),p.getDouble(0))}
            }
            val minutes=if(props.isNull("delay"))null else ((props.integer("delay")+59)/60).toInt()
            val category=props.getInt("iconCategory")
            TrafficIncident("tomtom:"+props.getString("id"),"TomTom #$category",points,minutes,category==8,category==6)
        }.distinctBy {it.id}
    }
    fun here(j:JSONObject,now:Long):List<TrafficIncident> {
        require(now-java.time.OffsetDateTime.parse(j.getString("sourceUpdated")).toInstant().toEpochMilli() in -30000..300000L)
        val results=j.getJSONArray("results")
        require(results.length()<=500)
        return List(results.length()){i->
            val row=results.getJSONObject(i)
            val detail=row.getJSONObject("incidentDetails")
            val links=row.getJSONObject("location").getJSONObject("shape").getJSONArray("links")
            val points=mutableListOf<RoadPoint>()
            for(k in 0 until links.length()){
                val ps=links.getJSONObject(k).getJSONArray("points")
                for(m in 0 until ps.length()){
                    val p=ps.getJSONObject(m)
                    points+=RoadPoint(p.getDouble("lat"),p.getDouble("lng"))
                    require(points.size<=12000)
                }
            }
            require(points.isNotEmpty())
            TrafficIncident("here:"+detail.getString("id"),"HERE",points,null,
                detail.optBoolean("roadClosed"),detail.optString("type")=="congestion")
        }
    }
}
