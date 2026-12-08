package de.drivetime.notifier.traffic

import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import de.drivetime.notifier.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrafficRecalculationTest {
    @Test fun staticProviderOffersMapsWithOriginalArrivalAndSections() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val store=TrafficStore(context)
        val settings=SettingsStore(context)
        val old=runBlocking {settings.flow.first()}
        val drive=WatchedDrive("recalculate-test",origin="Teststart",destination="Testziel",departure=System.currentTimeMillis()+7200000,
            arrival=System.currentTimeMillis()+8000000,baselineMinutes=0,bufferMinutes=5,polyline="")
        runBlocking {
            settings.update(old.copy(routingProvider=RoutingProvider.VALHALLA,language=AppLanguage.GERMAN))
            store.update {TrafficState(enabled=true,drives=listOf(drive),ready=true)}
        }
        try {
            val assessment=TrafficAssessment(30,false,false,listOf("A3 Abschnitt A","A3 Abschnitt B"),listOf(
                TrafficDetail("A3 Abschnitt A",12,false),TrafficDetail("A3 Abschnitt B",18,false)))
            val message=TrafficNotifications.message(AppLanguage.GERMAN,drive,assessment)
            assertTrue(message.contains("30 Min."));assertTrue(message.contains("A3 Abschnitt A: etwa 12 Min."))
            assertTrue(message.contains("A3 Abschnitt B: etwa 18 Min."))
            val intent=Intent(context,TrafficRecalculateActivity::class.java).putExtra("drive",drive.id).putExtra("revision",drive.revision)
            ActivityScenario.launch<TrafficRecalculateActivity>(intent).use {
                val device=UiDevice.getInstance(instrumentation)
                assertTrue(device.wait(Until.hasObject(By.text("Mit Verkehr neu berechnen")),10000))
                assertTrue(device.hasObject(By.textContains("Gewünschte Ankunft:")))
                assertTrue(device.hasObject(By.textContains("Teststart → Testziel")))
                assertTrue(device.hasObject(By.textContains("Ankunft bis")))
            }
        } finally {
            runBlocking {settings.update(old);store.update {TrafficState(ready=true)}}
        }
    }
}
