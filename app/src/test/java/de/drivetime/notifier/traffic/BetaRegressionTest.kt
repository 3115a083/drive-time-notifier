package de.drivetime.notifier.traffic

import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.routing.*
import org.junit.Assert.*
import org.junit.Test

class BetaRegressionTest {
    private val key=ParkingKey(51.0,7.0,ParkingSearchOptions(),listOf("a"))
    private val drive=WatchedDrive("a",origin="Start",destination="Ziel",departure=1L,arrival=2L,
        baselineMinutes=7,bufferMinutes=4,polyline="",driveSeconds=1800)
    private val traffic=TrafficAssessment(20,false,false,emptyList(),listOf(
        TrafficDetail("A1",0,false),TrafficDetail("A3",20,false)))

    @Test fun matchingParkingOnly() {
        val cache=ParkingCache { 0 }
        cache.save(key,emptyList())
        assertNotNull(cache.find(key))
        assertNull(cache.find(key.copy(lon=8.0)))
        assertNull(cache.find(key.copy(options=ParkingSearchOptions(freeOnly=true))))
        assertNull(cache.find(key.copy(fingerprints=listOf("b"))))
    }

    @Test fun ageLimits() {
        var clock=0L
        val cache=ParkingCache { clock }
        cache.save(key,emptyList())
        clock=600000L
        assertNull(cache.find(key))
        assertNotNull(cache.find(key,true))
        clock=3600000L
        assertNull(cache.find(key,true))
    }

    @Test fun compactTraffic() {
        val msg=TrafficNotifications.message(AppLanguage.GERMAN,drive,traffic)
        assertTrue(msg.contains("Start → Ziel"))
        assertTrue(msg.contains("9 Min. verspätet"))
        assertFalse(msg.contains("A1"))
        assertTrue(msg.contains("A3"))
    }

    @Test fun detailsPreserveSectionsOmittedFromNotification() {
        val reports=traffic.copy(details=(1..6).map { TrafficDetail("A$it",it,false) })
        val compact=TrafficNotifications.message(AppLanguage.GERMAN,drive,reports)
        val full=TrafficNotifications.message(AppLanguage.GERMAN,drive,reports,compact=false)
        assertTrue(compact.contains("+2 weitere"))
        assertFalse(compact.contains("A6"))
        assertTrue(full.contains("A6"))
    }

    @Test fun etaIncludesBaseline() {
        val msg=TrafficNotifications.message(AppLanguage.GERMAN,drive,traffic,eta=2400L)
        assertTrue(msg.contains("6 Min. verspätet"))
    }
}
