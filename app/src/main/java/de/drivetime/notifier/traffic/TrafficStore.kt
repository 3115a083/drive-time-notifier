package de.drivetime.notifier.traffic

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.trafficDataStore by preferencesDataStore("motorway_alerts_v1")
data class WatchedDrive(val id:String,val revision:String=UUID.randomUUID().toString(),val origin:String,val destination:String,
    val departure:Long,val arrival:Long,val baselineMinutes:Int,val bufferMinutes:Int,val polyline:String,
    val enabled:Boolean=true,val sections:List<MotorwaySection> = emptyList(),val prepared:Boolean=false,
    val checkedAt:Long=0,val status:String="queued",val detail:String="",val notified:Boolean=false,
    val nextPoint:Int=0,val reports:Map<String,List<TrafficPolicy.Hit>> = emptyMap(),val reportTime:Long=0,val leadOverride:Int?=null,val classified:List<IntRange> = emptyList(),
    val provider:String?=null,val personal:Int?=null,val driveSeconds:Long?=null,val weatherStatus:String="")
data class TrafficState(val enabled:Boolean=false,val leadMinutes:Int=60,val thresholdMinutes:Int=10,
    val drives:List<WatchedDrive> = emptyList(),val deleted:Set<String> = emptySet(),val ready:Boolean=false,val error:Boolean=false,val weather:Boolean=false)

object TrafficCodec {
    fun encode(s:TrafficState):String=JSONObject().put("version",1).put("weather",s.weather).put("enabled",s.enabled).put("lead",s.leadMinutes)
        .put("threshold",s.thresholdMinutes).put("deleted",JSONArray(s.deleted.toList())).put("drives",JSONArray(s.drives.map {d->
            JSONObject().put("id",d.id).put("revision",d.revision).put("origin",d.origin).put("destination",d.destination)
                .put("departure",d.departure).put("arrival",d.arrival).put("baseline",d.baselineMinutes).put("buffer",d.bufferMinutes)
                .put("weatherStatus",d.weatherStatus).put("provider",d.provider).put("personal",d.personal).put("driveSeconds",d.driveSeconds).put("polyline",d.polyline).put("enabled",d.enabled).put("prepared",d.prepared).put("checked",d.checkedAt)
                .put("status",d.status).put("detail",d.detail).put("notified",d.notified)
                .put("classified",JSONArray(d.classified.map {JSONArray(listOf(it.first,it.last))})).put("leadOverride",d.leadOverride).put("nextPoint",d.nextPoint).put("reportTime",d.reportTime)
                .put("reports",JSONObject().apply {d.reports.forEach {(road,hits)->put(road,JSONArray(hits.map {h->
                    JSONArray(listOf(h.start,h.end,h.delay,h.uncertain,h.blocked,h.title,h.id))
                }))}})
                .put("sections",JSONArray(d.sections.map {section->JSONObject().put("road",section.road)
                    .put("points",JSONArray(section.points.map {p->JSONObject().put("lat",p.lat).put("lon",p.lon)}))}))
        })).toString()
    fun decode(raw:String?):TrafficState {
        if(raw==null)return TrafficState(ready=true)
        require(raw.length<=24*1024*1024)
        val o=JSONObject(raw);require(o.getInt("version")==1)
        val a=o.getJSONArray("drives");require(a.length()<=100)
        val drives=(0 until a.length()).map {i->val d=a.getJSONObject(i);val sections=d.getJSONArray("sections")
            require(sections.length()<=20000)
            WatchedDrive(d.getString("id"),d.getString("revision"),d.getString("origin"),d.getString("destination"),
                d.getLong("departure"),d.getLong("arrival"),d.getInt("baseline"),d.getInt("buffer"),d.getString("polyline"),
                d.getBoolean("enabled"),(0 until sections.length()).map {j->val s=sections.getJSONObject(j)
                    MotorwaySection(s.getString("road"),TrafficGeometry.points(s.getJSONArray("points")))},
                d.getBoolean("prepared"),d.getLong("checked"),d.getString("status"),d.getString("detail"),d.getBoolean("notified"),d.optInt("nextPoint"),
                d.optJSONObject("reports")?.let {r->r.keys().asSequence().associateWith {road->
                    val hits=r.getJSONArray(road); (0 until hits.length()).map {index-> val h=hits.getJSONArray(index)
                        TrafficPolicy.Hit(h.getDouble(0),h.getDouble(1),h.getInt(2),h.getBoolean(3),h.getBoolean(4),h.getString(5),h.getString(6))
                    }
                }}?:emptyMap(),d.optLong("reportTime"),d.optInt("leadOverride").takeIf {it in 1..1440},
                d.optJSONArray("classified")?.let {r->(0 until r.length()).mapNotNull {i->val a=r.getJSONArray(i);val f=a.getInt(0);val l=a.getInt(1);if(f in 0..11999 && l in f..11999) f..l else null}}?:emptyList(),
                if(d.isNull("provider"))null else d.getString("provider"),d.optInt("personal",-1).takeIf {it>=0},d.optLong("driveSeconds").takeIf {it>0},d.optString("weatherStatus",""))
        }
        val deleted=o.optJSONArray("deleted")?:JSONArray()
        return TrafficState(o.getBoolean("enabled"),o.getInt("lead").coerceIn(1,1440),o.getInt("threshold").coerceIn(1,180),
            drives,(0 until deleted.length()).map {deleted.getString(it)}.toSet(),ready=true,weather=o.optBoolean("weather",false))
    }
}
class TrafficStore(context:Context) {
    private val data=context.applicationContext.trafficDataStore
    val flow=data.data.map {TrafficCodec.decode(it[key])}.catch {e->
        if(e is kotlinx.coroutines.CancellationException)throw e
        emit(TrafficState(ready=true,error=true))
    }.flowOn(Dispatchers.IO)
    suspend fun update(transform:(TrafficState)->TrafficState):TrafficState=withContext(Dispatchers.IO) { mutex.withLock {
        var result=TrafficState()
        data.edit {p->result=transform(TrafficCodec.decode(p[key]));p[key]=TrafficCodec.encode(result).also {require(it.length<=24*1024*1024) {"Traffic storage limit reached"}}}
        result
    } }
    internal suspend fun weatherResult(id:String,token:String,status:String,notify:()->Delivery) {
        mutex.withLock {
            data.edit {p->
                val state=TrafficCodec.decode(p[key])
                if(!state.weather)return@edit
                val d=state.drives.firstOrNull {it.id==id && it.enabled && it.departure>System.currentTimeMillis()}?:return@edit
                if(WeatherJobs.key(d)!=token)return@edit
                val saved=when(notify()) {
                    Delivery.POSTED -> status
                    Delivery.BLOCKED -> "blocked"
                    Delivery.FAILED -> "delivery_failed"
                }
                p[key]=TrafficCodec.encode(state.copy(drives=state.drives.map {if(it.id==id)it.copy(weatherStatus=saved) else it}))
            }
        }
    }
    /** Notification and disable/delete share this lock; stale workers cannot resurrect removed trips. */
    suspend fun complete(id:String,revision:String,change:(WatchedDrive)->WatchedDrive,notify:(WatchedDrive)->Unit={}) = withContext(Dispatchers.IO) {
        mutex.withLock {
            data.edit {p->
                val state=TrafficCodec.decode(p[key])
                val d=state.drives.firstOrNull {it.id==id&&it.revision==revision&&it.enabled}?:return@edit
                if(!state.enabled || d.departure<=System.currentTimeMillis())return@edit
                val next=change(d)
                val encoded=TrafficCodec.encode(state.copy(drives=state.drives.map {if(it.id==id)next else it}))
                require(encoded.length<=24*1024*1024)
                notify(next)
                p[key]=encoded
            }
        }
    }
    companion object {private val key=stringPreferencesKey("state");private val mutex=Mutex()}
}
