package de.drivetime.notifier.traffic

import android.app.NotificationManager
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.*
import androidx.work.testing.TestListenableWorkerBuilder
import de.drivetime.notifier.data.AppSettings
import de.drivetime.notifier.routing.PolylineEncoder
import org.osmdroid.util.GeoPoint
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class TrafficWorkerRecoveryTest {
    @Test fun nonMotorwayServerSuccessDoesNotRequireOverpass()=runBlocking {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val opts=TrafficOptions(c)
        val store=TrafficStore(c)
        val now=System.currentTimeMillis()
        val d=WatchedDrive("local",origin="A",destination="B",departure=now+1200000,arrival=now+3600000,
            baselineMinutes=0,bufferMinutes=0,provider="osrm",
            polyline=PolylineEncoder.encode(listOf(GeoPoint(50.0,8.0),GeoPoint(50.01,8.0))))
        var calls=0
        val factory=object:WorkerFactory(){
            override fun createWorker(appContext:Context,workerClassName:String,workerParameters:WorkerParameters):ListenableWorker=
                object:TrafficWorker(appContext,workerParameters){
                    override suspend fun liveReport(base:String,d:WatchedDrive,route:List<RoadPoint>,valid:suspend ()->Boolean):LiveReport {
                        assertTrue(valid());calls++
                        return LiveReport(emptyList(),listOf(0..1),100.0,now,now+240000,"test")
                    }
                    override suspend fun lookup(points:List<GeoPoint>,settings:AppSettings):List<MotorwaySection> =
                        throw AssertionError("Unexpected fallback")
                }
        }
        try {
            opts.prefs.edit().putString("url","https://example.invalid").putBoolean("server",true).putString("products","incidents").commit()
            store.update {TrafficState(enabled=true,drives=listOf(d),ready=true)}
            repeat(2) {
                val worker=TestListenableWorkerBuilder<TrafficWorker>(c,inputData=workDataOf("id" to d.id,"revision" to d.revision)).setWorkerFactory(factory).build()
                assertEquals(ListenableWorker.Result.success(),worker.doWork())
            }
            assertEquals(1,calls)
            assertEquals("checked",store.flow.first().drives.single().status)
        }finally{opts.prefs.edit().clear().commit();store.update {TrafficState(ready=true)}}
    }

    @Test fun savedDriveWarnsForA3DespiteA7FailureAndRetriesOnlyMissingRoad()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val c=instrumentation.targetContext
        if(android.os.Build.VERSION.SDK_INT>=33) instrumentation.uiAutomation.grantRuntimePermission(c.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        val store=TrafficStore(c)
        val route=listOf(RoadPoint(50.0,8.0),RoadPoint(50.01,8.0),RoadPoint(50.02,8.0))
        val sections=listOf(MotorwaySection("A3",route.take(2)),MotorwaySection("A7",route.takeLast(2)))
        val now=System.currentTimeMillis()
        val d=WatchedDrive("worker-recovery",origin="Start",destination="Ziel",departure=now+1200000,arrival=now+3600000,
            baselineMinutes=0,bufferMinutes=0,polyline=PolylineEncoder.encode(route.map {GeoPoint(it.lat,it.lon)}))
        val calls=mutableListOf<String>()
        var attempts=0
        val factory=object:WorkerFactory() {
            override fun createWorker(appContext:Context,workerClassName:String,workerParameters:WorkerParameters):ListenableWorker=
                object:TrafficWorker(appContext,workerParameters) {
                    override suspend fun lookup(points:List<GeoPoint>,settings:AppSettings):List<MotorwaySection>{
                        attempts++; if(attempts==1)throw java.io.IOException()
                        return sections
                    }
                    override suspend fun warnings(road:String):List<TrafficIncident>{
                        calls+=road
                        if(road=="A7" && calls.count {it=="A7"}==1)throw java.net.SocketTimeoutException()
                        return if(road=="A3")listOf(TrafficIncident("event","A3 Testabschnitt",route.take(2),18,false,true)) else emptyList()
                    }
                }
        }
        suspend fun run()=TestListenableWorkerBuilder<TrafficWorker>(c,inputData=workDataOf("id" to d.id,"revision" to d.revision)).setWorkerFactory(factory).build().doWork()
        store.update {TrafficState(enabled=true,drives=listOf(d),ready=true)}
        try {
            assertEquals(ListenableWorker.Result.retry(),run())
            assertEquals("failed_retry",store.flow.first().drives.single().status)
            assertEquals(ListenableWorker.Result.retry(),run())
            val partial=store.flow.first().drives.single()
            assertEquals("partial_retry",partial.status);assertTrue(partial.detail.contains("A7"));assertTrue(partial.detail.contains("18"))
            val manager=c.getSystemService(NotificationManager::class.java)
            kotlinx.coroutines.withTimeout(5000){while(manager.activeNotifications.none {it.tag==d.id})kotlinx.coroutines.delay(50)}
            assertEquals(ListenableWorker.Result.success(),run())
            val done=store.flow.first().drives.single()
            assertEquals("warning",done.status);assertTrue(done.checkedAt>0)
            assertEquals(listOf("A3","A7","A7"),calls);assertEquals(2,attempts)
        }finally{TrafficNotifications.cancel(c,d.id);store.update {TrafficState(ready=true)}}
    }
}
