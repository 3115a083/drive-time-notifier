package de.drivetime.notifier.traffic

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import androidx.work.WorkInfo
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrafficPersistenceTest {
    @Test fun onlyUnsentUpcomingWarningsAreRequeuedAfterGrant()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val c=instrumentation.targetContext
        if(android.os.Build.VERSION.SDK_INT>=33)
            instrumentation.uiAutomation.grantRuntimePermission(c.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        val store=TrafficStore(c)
        val before=store.flow.first()
        val now=System.currentTimeMillis()
        val blocked=WatchedDrive("delivery-recovery",origin="A",destination="B",departure=now+7200000,
            arrival=now+8000000,baselineMinutes=0,bufferMinutes=5,polyline="",prepared=true,
            sections=listOf(MotorwaySection("A3",listOf(RoadPoint(50.0,8.0),RoadPoint(50.01,8.0)))),
            checkedAt=now,status="warning",notified=false)
        val posted=blocked.copy(id="posted",notified=true)
        val expired=blocked.copy(id="expired",departure=now-1)
        try {
            store.update {TrafficState(enabled=true,drives=listOf(blocked,posted,expired),ready=true)}
            TrafficScheduler.recoverDelivery(c)
            val after=store.flow.first().drives
            assertNotEquals(blocked.revision,after.first().revision)
            assertEquals(0L,after.first().checkedAt)
            assertEquals(listOf(posted,expired),after.drop(1))
            TrafficScheduler.recoverDelivery(c)
            assertEquals(after,store.flow.first().drives)
        } finally {
            WorkManager.getInstance(c).cancelUniqueWork("traffic-"+blocked.id).result.get()
            store.update {before}
        }
        Unit
    }

    @Test fun schedulingDisableDeleteAndStaleResults()=runBlocking {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val store=TrafficStore(c);val now=System.currentTimeMillis()
        val drive=WatchedDrive("schedule-test",origin="Teststart",destination="Testziel",departure=now+7200000,
            arrival=now+8000000,baselineMinutes=0,bufferMinutes=5,polyline="",prepared=true,
            sections=listOf(MotorwaySection("A3",listOf(RoadPoint(50.0,8.0),RoadPoint(50.01,8.0)))))
        store.update {TrafficState(enabled=true,drives=listOf(drive),ready=true)}
        try {
            TrafficScheduler.configure(c,lead=60)
            val wm=WorkManager.getInstance(c)
            withTimeout(10000) {while(wm.getWorkInfosForUniqueWork("traffic-schedule-test").get().none {it.state==WorkInfo.State.ENQUEUED})delay(50)}
            val scheduled=wm.getWorkInfosForUniqueWork("traffic-schedule-test").get().first {it.state==WorkInfo.State.ENQUEUED}
            assertTrue(scheduled.nextScheduleTimeMillis in now+3590000..now+3610000)
            val revision=store.flow.first().drives.single().revision
            TrafficScheduler.change(c,drive.id,false)
            var notified=false
            store.complete(drive.id,revision,{it.copy(status="warning")},{notified=true})
            assertFalse(notified);assertFalse(store.flow.first().drives.single().enabled)
            TrafficScheduler.change(c,drive.id,true)
            val enabled=store.flow.first().drives.single()
            TrafficScheduler.change(c,drive.id,delete=true)
            store.complete(drive.id,enabled.revision,{it.copy(status="warning")},{notified=true})
            assertFalse(notified);assertTrue(store.flow.first().drives.isEmpty())
            assertTrue(drive.id in store.flow.first().deleted)
            withTimeout(10000) {while(wm.getWorkInfosForUniqueWork("traffic-schedule-test").get().any {!it.state.isFinished})delay(50)}
        }finally {TrafficScheduler.configure(c,enabled=false);store.update {TrafficState(ready=true)}}
    }
}
