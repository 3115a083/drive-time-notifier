package de.drivetime.notifier.traffic

import de.drivetime.notifier.core.DynamicArrivalBuffer
import de.drivetime.notifier.data.*
import de.drivetime.notifier.model.RouteEstimate
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.time.Instant

class TrafficContractTest {
    private fun fixture(name:String):JSONObject {
        val path="docs/traffic-server/examples/$name.json"
        return JSONObject(listOf(File(path),File("../$path")).first {it.isFile}.readText())
    }
    private val now=Instant.parse("2026-12-14T06:55:30Z").toEpochMilli()
    private val caps=Capabilities.parse(fixture("capabilities"))
    private val query=TrafficQuery("sample",listOf(RoadPoint(50.0,8.0),RoadPoint(50.01,8.0),RoadPoint(50.02,8.0)),
        now+270000,now+3870000,2400,caps)
    private val settings=AppSettings(bufferMinutes=5,dynamicBufferEnabled=true)
    @Test fun plannedTrafficIsCountedOnce() {
        val f=query.forecast(fixture("forecast"),now)
        val route=RouteEstimate(3000,2400,100,"",forecast=f)
        fun total(r:RouteEstimate,s:AppSettings=settings)=r.durationSeconds/60+DynamicArrivalBuffer.totalMinutes(s,r)
        assertEquals(61L,total(route))
        assertEquals(55L,total(route,settings.copy(dynamicBufferEnabled=false)))
        assertEquals(65L,total(route.copy(durationSeconds=3600)))
        assertEquals(25,route.relativeExtensionPercent)
        assertEquals(65.0,f.risk!!,0.001)
    }
    @Test fun disabledMeansLegacyForAllLevels() {
        for(level in DynamicBufferLevel.entries)for(minutes in listOf(10,30,45,90,120,240)) {
            val s=settings.copy(dynamicBufferLevel=level)
            val r=RouteEstimate(minutes*60L,minutes*50L,1,"")
            assertEquals(DynamicArrivalBuffer.totalMinutes(s,r.durationSeconds,r.trafficDelaySeconds),DynamicArrivalBuffer.totalMinutes(s,r))
        }
    }
    @Test fun unknownIsNotZero() {
        val f=query.forecast(fixture("forecast").put("sampleCount",29),now)
        assertNull(f.risk)
        assertTrue(f.quantiles.isEmpty())
        assertNull(query.forecast(fixture("forecast").put("calibrated",false),now).quantiles[90])
        assertNull(RouteEstimate(1800,0,1,"").relativeExtensionPercent)
    }
    @Test fun rejectMismatchedOrExpiredForecast() {
        for(j in listOf(fixture("invalid"),fixture("forecast").put("routeId","wrong"),fixture("forecast").put("schemaVersion",2),
            fixture("forecast").put("trafficThresholdDelaySeconds",30),fixture("forecast").put("coveragePercent",20),
            fixture("forecast").put("expectedDurationSeconds",-1),fixture("forecast").put("windowEnd","2026-12-14T06:59:00Z")))
            assertTrue(runCatching {query.forecast(j,now)}.isFailure)
        assertTrue(runCatching {query.forecast(fixture("forecast"),now+300000)}.isFailure)
    }
    @Test fun partialEmptyAndStaleDiffer() {
        assertEquals(50.0,query.incidents(fixture("partial"),now).coverage,0.01)
        assertTrue(query.incidents(fixture("empty"),now).hits.isEmpty())
        assertTrue(runCatching {query.incidents(fixture("stale"),now)}.isFailure)
        val i=fixture("incidents")
        assertEquals(20,query.incidents(i,now).hits.single().delay)
        val e=i.getJSONArray("incidents").getJSONObject(0)
        e.put("direction","opposite")
        assertTrue(query.incidents(i,now).hits.isEmpty())
        e.put("direction","along_route").put("delaySeconds",-1)
        assertTrue(runCatching {query.incidents(i,now)}.isFailure)
    }
    @Test fun liveEtaDoesNotSpendThePersonalReserveTwice() {
        val d=WatchedDrive("id",origin="A",destination="B",departure=now+600000,arrival=now+4260000,
            baselineMinutes=10,bufferMinutes=11,polyline="",personal=5,driveSeconds=3000)
        assertFalse(compareEta(d,3360,10,now)!!.atRisk)
        assertTrue(compareEta(d,3361,10,now)!!.atRisk)
        assertFalse(compareEta(d,4259,10,now)!!.late)
        val late=compareEta(d,4260,10,now)!!
        assertTrue(late.late && late.now)
        assertEquals(now,late.departure)
    }
    @Test fun providerSpecificGeometryAndNoInventedDelay(){
        val points=listOf(RoadPoint(50.10228,8.69821),RoadPoint(50.10201,8.69567),RoadPoint(50.10063,8.69150),RoadPoint(50.09878,8.68752))
        assertEquals("corridor:BFoz5xJ67i1B1B7PzIhaxL7Y;r=50",RestrictedIncidents.hereCorridor(points))
        assertTrue(RestrictedIncidents.boxes(List(20){RoadPoint(50.0,7.0+it*0.1)}).size>1)
        val here=JSONObject("""{"sourceUpdated":"2026-12-14T06:55:00Z","results":[{"incidentDetails":{"id":"a","type":"congestion"},"location":{"shape":{"links":[{"points":[{"lat":50,"lng":8},{"lat":50.01,"lng":8}]}]}}}]}""")
        assertNull(RestrictedIncidents.here(here,now).single().delayMinutes)
        val tt=JSONObject("""{"incidents":[{"properties":{"lastReportTime":"2026-12-14T06:55:00Z","delay":420,"id":"a","iconCategory":6},"geometry":{"type":"LineString","coordinates":[[8,50],[8,50.01]]}}]}""")
        assertEquals(7,RestrictedIncidents.tomtom(tt,now).single().delayMinutes)
    }
    @Test fun privacyAndSourceBoundaries() {
        for(id in listOf(null,"google","tomtom","here","unknown"))assertFalse(ProviderPolicy.exportable(id))
        for(url in listOf("http://example.org","https://user@example.org","https://example.org/?key=x","https://example.org/../a"))assertNull(ProviderPolicy.endpoint(url))
        val body=query.body()
        assertFalse(body.has("origin"))
        assertEquals(8.0,body.getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0).getDouble(0),0.0)
    }
}
