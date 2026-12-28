package de.drivetime.notifier.traffic

import de.drivetime.notifier.model.RouteEstimate
import de.drivetime.notifier.data.AppLanguage
import java.io.*
import java.util.zip.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WeatherPlanningTest {
    private val road=listOf(RoadPoint(50.0,8.0),RoadPoint(50.0,8.1))
    private fun archive(event:String,exclude:Boolean=false):ByteArray {
        val out=ByteArrayOutputStream()
        val polygon="49.99,8.04 50.01,8.04 50.01,8.06 49.99,8.06 49.99,8.04"
        val hole=if(exclude)"<geocode><valueName>EXCLUDE_POLYGON</valueName><value>$polygon</value></geocode>" else ""
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("warn.xml"))
            it.write("""<alert xmlns="urn:oasis:names:tc:emergency:cap:1.2"><status>Actual</status><msgType>Alert</msgType>
              <info><event>$event</event><onset>1970-01-01T00:00:04Z</onset><expires>1970-01-01T00:00:06Z</expires>
              <area><polygon>$polygon</polygon>$hole</area></info></alert>""".toByteArray())
        }
        return out.toByteArray()
    }
    @Test fun warningRequiresPlaceAndPassageTime(){
        for(event in listOf("FROST","SCHNEEFALL","STARKREGEN","GLÄTTE")){
            val alerts=WeatherAlerts.parse(archive(event))
            assertEquals(1,WeatherAlerts.match(road,0,10000,alerts).size)
            assertTrue(WeatherAlerts.match(road,3000,10000,alerts).isEmpty())
            assertTrue(WeatherAlerts.match(road.map {it.copy(lat=51.0)},0,10000,alerts).isEmpty())
            assertTrue(WeatherAlerts.match(road,0,10000,WeatherAlerts.parse(archive(event,true))).isEmpty())
        }
        assertTrue(WeatherAlerts.parse(archive("NEBEL")).isEmpty())
        assertTrue(runCatching {WeatherAlerts.parse(byteArrayOf(1,2))}.isFailure)
    }
    @Test fun independentPreferencesSurviveMigration(){
        for(weather in listOf(true,false))for(traffic in listOf(true,false)){
            val state=TrafficState(enabled=traffic,weather=weather,ready=true)
            assertEquals(state,TrafficCodec.decode(TrafficCodec.encode(state)))
        }
        val old=JSONObject(TrafficCodec.encode(TrafficState(enabled=true))).apply {remove("weather")}
        assertFalse(TrafficCodec.decode(old.toString()).weather)
    }
    @Test fun oneForecastAndNoDuplicateDelay()=runBlocking {
        val static=RouteEstimate(1200,1200,10000,"base",providerId="osrm")
        val eta=static.copy(durationSeconds=1500,providerId="here",encodedPolyline="replacement")
        val calls=mutableListOf<String>()
        val order=listOf("tomtom","tomtom","server","here","google")
        val result=firstEstimate(static,order,{it!="server"}){id->
            calls+=id
            if(id=="tomtom")throw IOException()
            eta
        }
        assertEquals(listOf("tomtom","here"),calls)
        assertEquals(1500L,result.durationSeconds)
        assertEquals(300L,result.trafficDelaySeconds)
        assertEquals("replacement",result.encodedPolyline)
        assertEquals(result,firstEstimate(result,order,{true}){throw AssertionError("duplicate")})
    }
    @Test fun regionChecksTimeAndDirection(){
        val data=JSONObject("""{"type":"FeatureCollection","features":[{"properties":{"id":"b","type":"ROAD_CLOSED","starttime":"1970-01-01T00:00:04Z","endtime":"1970-01-01T00:00:06Z","direction":"BOTH_DIRECTIONS"},"geometry":{"type":"LineString","coordinates":[[8,50],[8.1,50]]}}]}""")
        assertTrue(RegionalWorks.parse(data,6000,10000,AppLanguage.GERMAN).isEmpty())
        val incidents=RegionalWorks.parse(data,4000,5000,AppLanguage.GERMAN)
        assertTrue(TrafficPolicy.assess(road,incidents).blocked)
        assertTrue(TrafficPolicy.assess(road.reversed(),incidents).blocked)
    }
    @Test fun regionFilter(){
        assertFalse(RegionalWorks.applicable(testRoad))
        assertTrue(RegionalWorks.applicable(listOf(RoadPoint(48.1,8.1),RoadPoint(48.4,8.2))))
    }
}
