package de.drivetime.notifier.traffic

import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import de.drivetime.notifier.routing.firstNonEmptyLookup
import de.drivetime.notifier.routing.normalizedRoutingAddress
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException

class TrafficTest {
    private val route=listOf(RoadPoint(50.0,8.0),RoadPoint(50.01,8.0),RoadPoint(50.02,8.0))
    private fun jam(points:List<RoadPoint> = route,id:String="1",delay:Int?=20)=TrafficIncident(id,"A3",points,delay,false,true)
    @Test fun dortmundEssenWestboundExcludesOppositeDirectionAndBeyondExit() {
        val west=listOf(RoadPoint(51.49,7.40),RoadPoint(51.49,7.36),RoadPoint(51.49,7.32))
        val road=west.zipWithNext().map {(a,b)->MotorwaySection("A40",listOf(a,b))}
        assertEquals(20,TrafficPolicy.assess(west,listOf(jam(west)),road).delayMinutes)
        assertEquals(0,TrafficPolicy.assess(west,listOf(jam(west.reversed())),road).delayMinutes)
        assertEquals(0,TrafficPolicy.assess(west,listOf(jam(listOf(RoadPoint(51.49,7.30),RoadPoint(51.49,7.28)))),road).delayMinutes)
        val run=orderedRuns(west,road.reversed()).single()
        assertEquals(west,run.points)
        assertEquals("Weststraße 12, 45127 Essen",shortAddress("Weststraße, 12, 45127, Essen, Nordrhein-Westfalen, Deutschland"))
    }
    @Test fun recalculationTokenIsSingleUseAndMapsLinkEncodesAddresses() {
        assertFalse(TrafficRecalculationGate.consume("forged"))
        val token=TrafficRecalculationGate.issue()
        assertTrue(TrafficRecalculationGate.consume(token));assertFalse(TrafficRecalculationGate.consume(token))
        val url=TrafficRecalculationGate.mapsUrl("Start & street","Ziel #2")
        assertTrue(url.contains("Start+%26+street"));assertTrue(url.contains("Ziel+%232"))
        assertFalse(url.contains("arrival_time"))
    }
    @Test fun separateJamsCombineButOverlappingReportsDoNotDoubleCount() {
        val a=listOf(RoadPoint(50.001,8.0),RoadPoint(50.005,8.0))
        val b=listOf(RoadPoint(50.015,8.0),RoadPoint(50.019,8.0))
        val result=TrafficPolicy.assess(route,listOf(jam(a,"first",12),jam(b,"second",18)))
        assertEquals(30,result.delayMinutes);assertEquals(2,result.details.size)
    }
    @Test fun testerUsesObservedDelayAndDoesNotInventEmptyReports() {
        assertNull(testAssessment(emptyList()))
        val match=testAssessment(listOf(jam(delay=17)))!!
        assertEquals(17,match.second.delayMinutes)
        assertEquals(route,match.first.points)
    }
    @Test fun matchingDirectionAndSections() {
        assertEquals(20,TrafficPolicy.assess(route,listOf(jam())).delayMinutes)
        assertEquals(0,TrafficPolicy.assess(route,listOf(jam(route.reversed()))).delayMinutes)
        assertEquals(0,TrafficPolicy.assess(route,listOf(jam(route.map {it.copy(lon=8.01)}))).delayMinutes)
        val unrelated=listOf(MotorwaySection("A3",route.map {it.copy(lon=9.0)}))
        assertEquals(0,TrafficPolicy.assess(route,listOf(jam()),unrelated).delayMinutes)
    }
    @Test fun deduplicatesOverlappingIncidents() {
        assertEquals(25,TrafficPolicy.assess(route,listOf(jam(),jam(id="2",delay=25),jam())).delayMinutes)
    }
    @Test fun partialRouteDoesNotInventExactMinutes() {
        val a=TrafficPolicy.assess(route.take(2),listOf(jam()))
        assertTrue(a.uncertain);assertEquals(0,a.delayMinutes)
    }
    @Test fun thresholdAccountsForBaselineAndBuffer() {
        val a=TrafficPolicy.assess(route,listOf(jam(delay=30)))
        assertTrue(a.significant(10,10,10));assertFalse(a.significant(10,11,10))
        assertTrue(TrafficPolicy.assess(route,listOf(jam(delay=null))).significant(30,30,30))
    }
    @Test fun crossingDoesNotCountAsFollowingRoad() {
        val crossing=listOf(RoadPoint(50.01,7.99),RoadPoint(50.01,8.01))
        assertEquals(0,TrafficPolicy.assess(route,listOf(jam(crossing))).delayMinutes)
    }
    @Test fun codecsAndDefaults() {
        assertFalse(TrafficCodec.decode(null).enabled);assertEquals(60,TrafficCodec.decode(null).leadMinutes)
        val d=WatchedDrive("a",origin="start",destination="end",departure=9000,arrival=12000,baselineMinutes=1,bufferMinutes=5,polyline="x",
            sections=listOf(MotorwaySection("A3",route.take(2))))
        val s=TrafficState(true,60,10,listOf(d),setOf("deleted"),true)
        assertEquals(s,TrafficCodec.decode(TrafficCodec.encode(s)))
    }
    @Test fun apiMinutesAndGeometry() {
        val root=JSONObject("""{"warning":[{"identifier":"x","title":"A3","delayTimeValue":"14","abnormalTrafficType":"QUEUING_TRAFFIC","geometry":{"type":"LineString","coordinates":[[8,50],[8,50.02]]}}]}""")
        val incident=AutobahnClient.parseWarnings(root,1).single()
        assertEquals(14,incident.delayMinutes);assertEquals(RoadPoint(50.0,8.0),incident.points.first())
        root.getJSONArray("warning").getJSONObject(0).put("future",true)
        assertTrue(AutobahnClient.parseWarnings(root,1).isEmpty())
    }
    @Test fun chargerSourceAndPowerRemainHonest() {
        val root=JSONObject("""{"electric_charging_station":[{"title":"A3 Test","coordinate":{"lat":"50.0","long":"8.0"},"description":["CCS","200+kW"]}]}""")
        val p=AutobahnClient.parseChargers(root).single()
        assertNull(p.maxPowerKw)
        assertTrue(de.drivetime.notifier.routing.RoutePoiSource.AUTOBAHN in p.sources)
        assertTrue(de.drivetime.notifier.data.ChargingConnectorPreference.CCS in p.connectorTypes)
        root.getJSONArray("electric_charging_station").getJSONObject(0).put("isBlocked","true")
        assertTrue(AutobahnClient.parseChargers(root).isEmpty())
    }
    @Test fun disconnectedSectionsDoNotCreateImaginaryRoad() {
        val sections=listOf(MotorwaySection("A3",listOf(route[0],RoadPoint(50.001,8.0))),
            MotorwaySection("A3",listOf(RoadPoint(50.019,8.0),route[2])))
        val middle=listOf(RoadPoint(50.008,8.0),RoadPoint(50.012,8.0))
        assertEquals(0,TrafficPolicy.assess(route,listOf(jam(middle)),sections).delayMinutes)
    }
    @Test fun roadNumbersAreNotArbitraryPaths() {
        assertEquals(listOf("A3","A45"),TrafficGeometry.roadRefs("A 3;A45;../A1;B8;A3"))
    }
    @Test fun geocodingFallbackContinuesOnEmptyAndErrors()=runBlocking {
        val calls=mutableListOf<String>()
        val result=firstNonEmptyLookup(listOf("empty","failed","ok")) {id->
            calls+=id
            when(id) {"empty"->emptyList();"failed"->throw java.io.IOException();else->listOf("match")}
        }
        assertEquals(listOf("match"),result);assertEquals(3,calls.size)
        assertEquals("Street 4, Town",normalizedRoutingAddress("  Street 4,\n Town  "))
    }
    @Test fun geocodingCancellationDoesNotRetry()=runBlocking {
        var calls=0
        try {firstNonEmptyLookup<String>(listOf("one","two")){calls++;throw CancellationException()};fail()}
        catch(_:CancellationException){assertEquals(1,calls)}
    }
    @Test fun scheduledTimeAndPastWindow() {
        assertEquals(3600000,TrafficScheduler.due(7200000,60,0))
        assertEquals(0,TrafficScheduler.due(30000,60,0))
    }
}
