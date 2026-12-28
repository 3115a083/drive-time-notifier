package de.drivetime.notifier.traffic

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TrafficProductsTest {
    @Test fun orderMigrationKeepsUnknownOrRepeatedIdsOut() {
        for(first in listOf(false,true)) {
            val order=TrafficOrder.restore(null,first)
            assertEquals(first,order.indexOf("server")<order.indexOf("motorway"))
            assertEquals(order,TrafficOrder.restore(order.joinToString(","),!first))
        }
        val order=TrafficOrder.restore("here,server,here,bad,tomtom",false)
        assertEquals(listOf("here","server","tomtom"),order.take(3))
        assertEquals(TrafficOrder.ids.toSet(),order.toSet())
        assertEquals(7,order.size)
    }

    @Test fun pointAndOffsetWithoutDelay() {
        val row=JSONObject("""{"incidents":[{"properties":{"startTime":"2026-01-01T10:00:00+01:00","id":"xx","iconCategory":8},"geometry":{"type":"Point","coordinates":[13.3777,52.5163]}}]}""")
        val item=RestrictedIncidents.tomtom(row,java.time.Instant.parse("2026-01-01T10:01:00Z").toEpochMilli()).single()
        assertTrue(item.blocked)
        assertNull(item.delayMinutes)
        assertEquals(testRoad.first(),item.points.single())
        assertTrue(TrafficPolicy.matches(testRoad,listOf(item)).single().blocked)
    }

    @Test fun trafficIntervalsMustBeContiguous() {
        val raw="""{"routes":[{"duration":"41.1s","travelAdvisory":{"speedReadingIntervals":[{"endPolylinePointIndex":2,"speed":"NORMAL"},{"startPolylinePointIndex":2,"endPolylinePointIndex":4,"speed":"SLOW"}]}}]}"""
        assertEquals(42L,TrafficProducts.google(JSONObject(raw)).seconds)
        assertTrue(runCatching {TrafficProducts.google(JSONObject(raw.replace("Index\":4","Index\":2")))}.isFailure)
        assertTrue(runCatching {TrafficProducts.google(JSONObject("{}"))}.isFailure)
    }

    @Test fun licensedReportUsesTravelTimePercentilesOnly() {
        val raw="""{"dateRanges":[{"@id":1,"name":"December"}],"timeSets":[{"@id":2,"name":"AM"}],"routes":[{"routeName":"Berlin","fullTraversal":true,"summaries":[{"dateRange":1,"timeSet":2,"travelTimePercentiles":[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19]}]}]}"""
        val zipped=java.io.ByteArrayOutputStream()
        java.util.zip.GZIPOutputStream(zipped).use {it.write(raw.toByteArray())}
        assertEquals(19.0,readDistributions(zipped.toByteArray().inputStream()).single().seconds.last(),0.0)
        for(invalid in listOf(raw.replace("travelTime","speed"),raw.replace("true","false"),raw.replace("18,19","18,1"))) {
            assertTrue(runCatching {readDistributions(invalid.byteInputStream())}.isFailure)
        }
    }

    @Test fun scenarioHasNoIncidentOrProbabilityFields() {
        val request=TrafficProducts.requests("google",testRoad,"test-only",pessimisticAt=1800000000000L).single()
        val buffer=okio.Buffer()
        request.body!!.writeTo(buffer)
        val body=JSONObject(buffer.readUtf8())
        assertEquals("PESSIMISTIC",body.getString("trafficModel"))
        assertTrue(body.has("departureTime"))
        assertFalse(body.has("probability"))
        assertTrue(request.header("X-Goog-FieldMask")!!.contains("speedReadingIntervals"))
    }

    @Test fun timeoutAndMalformedSuccessFail() = runBlocking {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/") { exchange->
            if(exchange.requestURI.path=="/slow")Thread.sleep(150)
            exchange.responseHeaders.add("Content-Type","application/json")
            exchange.sendResponseHeaders(200,1)
            exchange.responseBody.use {it.write(123)}
        }
        server.start()
        try {
            for(id in listOf("tomtom","here","google","stats")) {
                val request=TrafficProducts.requests(id,testRoad,"test-only","abc").single()
                fun local(suffix:String)=request.newBuilder().url("http://127.0.0.1:${server.address.port}/$suffix").build()
                val invalid=runCatching {TrafficProducts.exchange(local("invalid")){}}
                assertTrue(invalid.exceptionOrNull() is org.json.JSONException)
                val slow=runCatching {TrafficProducts.exchange(local("slow"),30){}}
                assertTrue(slow.exceptionOrNull() is java.io.IOException)
            }
        }finally{server.stop(0)}
    }

    @Test fun productRequestsAndHttpErrors() = runBlocking {
        val server=HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        server.createContext("/") { exchange->
            val code=exchange.requestURI.path.drop(1).toInt()
            val bytes=(if(code==200)"""{"incidents":[]}""" else "invalid").toByteArray()
            exchange.responseHeaders.add("Content-Type","application/json")
            exchange.responseHeaders.add("Retry-After","123")
            exchange.sendResponseHeaders(code,bytes.size.toLong())
            exchange.responseBody.use {it.write(bytes)}
        }
        server.start()
        try {
            for(id in listOf("tomtom","here","google","stats")) {
                val request=TrafficProducts.requests(id,testRoad,"test-only","abc").single()
                assertTrue(request.url.isHttps)
                when(id) {
                    "stats"->{assertEquals("GET",request.method);assertTrue(request.url.encodedPath.endsWith("/status/1/abc"))}
                    "google"->{assertEquals("POST",request.method);assertFalse(request.url.toString().contains("test-only"))}
                    "here"->assertTrue(request.url.queryParameter("in")!!.startsWith("corridor:"))
                    else->assertEquals(4,request.url.queryParameter("bbox")!!.split(',').size)
                }
                for(code in listOf(200,201,401,403,429,500,503)) {
                    var delay=0L
                    val local=request.newBuilder().url("http://127.0.0.1:${server.address.port}/$code").build()
                    val result=runCatching {TrafficProducts.exchange(local){delay=it}}
                    if(code==200)assertTrue(RestrictedIncidents.tomtom(result.getOrThrow(),0).isEmpty())
                    else assertEquals(code,(result.exceptionOrNull() as TrafficHttpFailure).status)
                    assertEquals(if(code==429 || code==503)123L else 0L,delay)
                }
            }
        }finally{server.stop(0)}
    }
}
