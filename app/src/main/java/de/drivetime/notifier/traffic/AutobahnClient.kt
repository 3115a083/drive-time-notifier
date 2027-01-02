package de.drivetime.notifier.traffic

import de.drivetime.notifier.network.awaitResponse
import de.drivetime.notifier.network.readStringLimited
import de.drivetime.notifier.routing.*
import de.drivetime.notifier.data.ChargingConnectorPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit

class AutobahnClient {
    private val client=OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS)
        .callTimeout(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private suspend fun fetch(road:String,kind:String):JSONObject {
        require(road.matches(Regex("A[1-9][0-9]{0,2}")))
        val request=Request.Builder().url("https://verkehr.autobahn.de/o/autobahn/$road/services/$kind")
            .header("User-Agent","DriveTimeNotifier/1.4.1 (+https://github.com/3115a083/drive-time-notifier)")
            .header("Accept","application/json").build()
        return client.newCall(request).awaitResponse().use {
            check(it.isSuccessful) {"Autobahn HTTP ${it.code}"}
            JSONObject(it.body.readStringLimited(8L*1024*1024))
        }
    }
    suspend fun warnings(road:String):List<TrafficIncident> = withContext(Dispatchers.IO) {
        parseWarnings(fetch(road,"warning"),System.currentTimeMillis())
    }
    suspend fun chargers(road:String,destination:GeoPoint,radius:Int):List<RoutePoi> = withContext(Dispatchers.IO) {
        parseChargers(fetch(road,"electric_charging_station")).mapNotNull {poi->
            val d=ChargingStationSelector.haversineMeters(poi.point,destination).toInt()
            if(d<=radius)poi.copy(distanceFromDestinationMeters=d) else null
        }
    }
    companion object {
        fun parseWarnings(root:JSONObject,now:Long):List<TrafficIncident> {
            val array=root.getJSONArray("warning")
            require(array.length()<=10000)
            return (0 until array.length()).mapNotNull {i->
                val o=array.getJSONObject(i)
                if(o.optBoolean("future",false))return@mapNotNull null
                val end=runCatching {OffsetDateTime.parse(o.optString("endTimestamp")).toInstant().toEpochMilli()}.getOrNull()
                if(end!=null && end<now)return@mapNotNull null
                val geometry=o.optJSONObject("geometry")
                if(geometry?.optString("type")!="LineString")return@mapNotNull null
                val ps=TrafficGeometry.points(geometry.optJSONArray("coordinates"),true)
                if(ps.size<2)return@mapNotNull null
                val delay=o.optString("delayTimeValue").toIntOrNull()?.takeIf {it in 0..1440}
                val type=o.optString("abnormalTrafficType")
                TrafficIncident(o.getString("identifier").take(300),o.optString("title").take(200),ps,delay,
                    o.optBoolean("isBlocked",false),type in setOf("QUEUING_TRAFFIC","STATIONARY_TRAFFIC","SLOW_TRAFFIC") || (delay?:0)>0)
            }
        }
        fun parseChargers(root:JSONObject):List<RoutePoi> {
            val array=root.getJSONArray("electric_charging_station")
            require(array.length()<=10000)
            return (0 until array.length()).mapNotNull {i->
                val o=array.getJSONObject(i)
                if(o.optBoolean("isBlocked")||o.optBoolean("future"))return@mapNotNull null
                val c=o.optJSONObject("coordinate")?:return@mapNotNull null
                val lat=c.optDouble("lat");val lon=c.optDouble("long")
                if(!lat.isFinite()||!lon.isFinite()||lat !in -90.0..90.0||lon !in -180.0..180.0)return@mapNotNull null
                val a=o.optJSONArray("description")
                val lines=(0 until (a?.length()?:0)).map {a!!.optString(it).take(1000)}
                val text=lines.joinToString("\n")
                val connectors=buildSet {
                    if(text.contains("CCS",true)||text.contains("Combo",true))add(ChargingConnectorPreference.CCS)
                    if(text.contains("Typ 2",true)||text.contains("Type 2",true))add(ChargingConnectorPreference.TYPE2)
                    if(text.contains("CHAdeMO",true))add(ChargingConnectorPreference.CHADEMO)
                }
                // "200+kW" is a lower bound, not a known maximum. Keep power unknown in that case.
                val power=Regex("(?i)([0-9]+(?:[.,][0-9]+)?)\\s*kW\\b").findAll(text)
                    .mapNotNull {it.groupValues[1].replace(',','.').toDoubleOrNull()}.maxOrNull()
                RoutePoi(GeoPoint(lat,lon),RoutePoi.Kind.CHARGING_STATION,o.optString("title").take(200),
                    operator=lines.firstOrNull {it.startsWith("Ladesäulenbetreiber:")}?.substringAfter(':')?.trim(),
                    connectorTypes=connectors,maxPowerKw=power,
                    sources=setOf(RoutePoiSource.AUTOBAHN))
            }
        }
    }
}
