package de.drivetime.notifier.traffic

import kotlin.math.*
import org.json.JSONArray
import org.json.JSONObject

/** Local metric projection, only for matching German motorway segments. No GPS tracking. */
data class RoadPoint(val lat: Double, val lon: Double) {
    init { require(lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) }
    val x get() = lon * 71400.0
    val y get() = lat * 111200.0
}
data class MotorwaySection(val road: String, val points: List<RoadPoint>)
data class RoadMatch(val distance: Double, val position: Double)

class RouteIndex(points: List<RoadPoint>, private val breaks:Set<Int> = emptySet()) {
    private data class Segment(val a: RoadPoint, val b: RoadPoint, val start: Double, val length: Double)
    private val cells = mutableMapOf<Pair<Int,Int>, MutableList<Segment>>()
    init {
        require(points.size in 2..40000)
        var start = 0.0
        for ((segmentIndex,pair) in points.zipWithNext().withIndex()) {
            if(segmentIndex in breaks)continue
            val (a,b)=pair
            val length = hypot(b.x-a.x,b.y-a.y)
            if (length < 0.1) continue
            val count = ceil(length/100).toInt().coerceAtLeast(1)
            require(count <= 20000) { "Route segment too long" }
            for (i in 0 until count) {
                fun p(t:Double)=RoadPoint(a.lat+(b.lat-a.lat)*t,a.lon+(b.lon-a.lon)*t)
                val aa=p(i.toDouble()/count); val bb=p((i+1.0)/count)
                val s=Segment(aa,bb,start+length*i/count,length/count)
                for (x in floor(min(aa.x,bb.x)/100).toInt()..floor(max(aa.x,bb.x)/100).toInt())
                    for (y in floor(min(aa.y,bb.y)/100).toInt()..floor(max(aa.y,bb.y)/100).toInt())
                        cells.getOrPut(x to y) {mutableListOf()}.add(s)
            }
            start += length
            require(start <= 3000000) { "Route too long" }
        }
    }
    fun match(p:RoadPoint, direction:RoadPoint?=null, tolerance:Double=40.0):RoadMatch? {
        val x=floor(p.x/100).toInt(); val y=floor(p.y/100).toInt()
        var best:RoadMatch?=null
        for (xx in x-1..x+1) for (yy in y-1..y+1) for(s in cells[xx to yy].orEmpty()) {
            val dx=s.b.x-s.a.x; val dy=s.b.y-s.a.y
            if(direction!=null) {
                val vx=direction.x-p.x; val vy=direction.y-p.y
                if(hypot(vx,vy)>1 && (dx*vx+dy*vy)/(s.length*hypot(vx,vy))<0.6)continue
            }
            val t=((p.x-s.a.x)*dx+(p.y-s.a.y)*dy)/(s.length*s.length)
            val d=hypot(p.x-s.a.x-t.coerceIn(0.0,1.0)*dx,p.y-s.a.y-t.coerceIn(0.0,1.0)*dy)
            if(d<=tolerance && (best==null || d<best.distance))best=RoadMatch(d,s.start+t.coerceIn(0.0,1.0)*s.length)
        }
        return best
    }
}

object TrafficGeometry {
    fun roadRefs(raw:String):List<String> = raw.split(';').map {it.replace(" ","").uppercase()}
        .filter {it.matches(Regex("A[1-9][0-9]{0,2}"))}.distinct()
    fun points(array:JSONArray?, geoJson:Boolean=false):List<RoadPoint> {
        require((array?.length()?:0)<=20000)
        return (0 until (array?.length()?:0)).map {i->
            if(geoJson) {val p=array!!.getJSONArray(i);RoadPoint(p.getDouble(1),p.getDouble(0))}
            else {val p=array!!.getJSONObject(i);RoadPoint(p.getDouble("lat"),p.getDouble("lon"))}
        }
    }
    fun sections(route:List<RoadPoint>,ways:List<JSONObject>):List<MotorwaySection> {
        val index=RouteIndex(route)
        return buildList {
            for(way in ways) {
                val refs=roadRefs(way.optJSONObject("tags")?.optString("ref").orEmpty())
                if(refs.isEmpty())continue
                val raw=points(way.optJSONArray("geometry"))
                val ps=if(way.optJSONObject("tags")?.optString("oneway")=="-1")raw.reversed() else raw
                for((a,b) in ps.zipWithNext()) {
                    val middle=RoadPoint((a.lat+b.lat)/2,(a.lon+b.lon)/2)
                    // Directed way geometry rejects the opposite motorway carriageway.
                    if(index.match(middle,b,30.0)!=null)refs.forEach {add(MotorwaySection(it,listOf(a,b)))}
                }
            }
        }.also {require(it.size<=20000)}
    }
}

data class TrafficIncident(val id:String,val title:String,val points:List<RoadPoint>,val delayMinutes:Int?,val blocked:Boolean,val congestion:Boolean)
data class TrafficDetail(val title:String,val minutes:Int?,val blocked:Boolean)
data class TrafficAssessment(val delayMinutes:Int,val uncertain:Boolean,val blocked:Boolean,val titles:List<String>,val details:List<TrafficDetail> = emptyList()) {
    fun significant(baselineMinutes:Int,bufferMinutes:Int,threshold:Int) = blocked || uncertain || delayMinutes-baselineMinutes-bufferMinutes>=threshold
}
object TrafficPolicy {
    data class Hit(val start:Double,val end:Double,val delay:Int,val uncertain:Boolean,val blocked:Boolean,val title:String,val id:String)
    fun assess(route:List<RoadPoint>,incidents:List<TrafficIncident>,sections:List<MotorwaySection>?=null)=combine(matches(route,incidents,sections))
    fun matches(route:List<RoadPoint>,incidents:List<TrafficIncident>,sections:List<MotorwaySection>?=null):List<Hit> {
        val index=RouteIndex(route)
        val motorway=sections?.takeIf {it.isNotEmpty()}?.let {RouteIndex(it.flatMap {s->s.points}, (1 until it.size*2 step 2).toSet())}
        return incidents.distinctBy {it.id}.mapNotNull {incident->
            if(incident.points.size==1) {
                val point=incident.points.single()
                if(motorway!=null && motorway.match(point)==null)return@mapNotNull null
                val m=index.match(point)?:return@mapNotNull null
                return@mapNotNull Hit(m.position,m.position,incident.delayMinutes?:0,
                    incident.congestion && incident.delayMinutes==null,incident.blocked,incident.title,incident.id)
            }
            var length=0.0;var overlap=0.0;val positions=mutableListOf<Double>()
            for((a,b) in incident.points.zipWithNext()) {
                val len=hypot(b.x-a.x,b.y-a.y);length+=len
                val n=ceil(len/50).toInt().coerceAtLeast(1)
                require(n<=20000)
                for(i in 0 until n) {
                    val t=(i+0.5)/n; val p=RoadPoint(a.lat+(b.lat-a.lat)*t,a.lon+(b.lon-a.lon)*t)
                    if(motorway!=null && motorway.match(p,b)==null)continue
                    val m=index.match(p,b) ?: continue
                    overlap+=len/n;positions+=m.position
                }
            }
            if(overlap<min(100.0,length*0.8)||positions.isEmpty())return@mapNotNull null
            val full=overlap>=length*0.8
            Hit(positions.min(),positions.max(),if(full)incident.delayMinutes?:0 else 0,
                incident.congestion && (!full||incident.delayMinutes==null),incident.blocked,incident.title,incident.id)
        }
    }
    fun combine(all:List<Hit>):TrafficAssessment {
        val hits=all.distinctBy {it.id}.sortedBy {it.start}
        // Never add overlapping reports, including duplicated reports from different feeds.
        var total=0;var end=-1.0;var group=0
        for(hit in hits) {
            if(hit.start>end+100) {total+=group;group=hit.delay} else group=max(group,hit.delay)
            end=max(end,hit.end)
        }
        return TrafficAssessment(total+group,hits.any {it.uncertain},hits.any {it.blocked},hits.map {it.title}.distinct(),
            hits.map {TrafficDetail(it.title,if(it.uncertain||it.blocked)null else it.delay,it.blocked)}.distinct())
    }
}
