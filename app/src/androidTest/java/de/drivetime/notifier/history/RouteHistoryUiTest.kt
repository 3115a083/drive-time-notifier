package de.drivetime.notifier.history

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import de.drivetime.notifier.MainActivity
import de.drivetime.notifier.data.*
import de.drivetime.notifier.model.*
import de.drivetime.notifier.routing.PolylineEncoder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint

@RunWith(AndroidJUnit4::class)
class RouteHistoryUiTest {
    @Test fun historyButtonTracksEnabledSetting()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val c=instrumentation.targetContext
        val device=UiDevice.getInstance(instrumentation)
        SettingsStore(c).update(AppSettings(language=AppLanguage.GERMAN))
        val store=RouteHistoryStore(c)
        store.configure(false,50)
        device.wakeUp()
        device.pressHome()
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync { c.startActivity(Intent(c,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
        try {
            assertTrue(device.wait(Until.hasObject(By.desc("Einstellungen")),15000))
            assertFalse(device.hasObject(By.desc("Suchhistorie")))
            store.configure(true,50)
            assertTrue(device.wait(Until.hasObject(By.desc("Suchhistorie")),10000))
            store.configure(false,50)
            assertTrue(device.wait(Until.gone(By.desc("Suchhistorie")),10000))
        }finally {store.configure(false,50)}
    }

    @Test fun iconIsLeftOfSettingsAndHistoryCanBeViewedWithoutRecalculation()=runBlocking {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val device=UiDevice.getInstance(instrumentation)
        fun find(selector:BySelector):UiObject2 = device.wait(Until.findObject(selector),10_000)
            ?: throw AssertionError("UI element did not appear: "+selector)
        val store=RouteHistoryStore(context)
        SettingsStore(context).update(AppSettings(language=AppLanguage.GERMAN))
        store.configure(true,50)
        val now=System.currentTimeMillis()
        val route=RouteEstimate(600,600,1200,
            PolylineEncoder.encode(listOf(GeoPoint(52.52,13.40),GeoPoint(52.50,13.42))),providerId="osrm")
        store.record {RouteHistoryEntry("ui-test",now,now,HistoryTrigger.APP_ACTION,
            RouteRequest("Teststart","Testziel",now+3_600_000),route,now+2_000_000,now+2_600_000,15)}
        try {
            device.wakeUp()
            device.pressHome()
            instrumentation.runOnMainSync {
                context.startActivity(Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            val opened=device.wait(Until.hasObject(By.desc("Suchhistorie")),15_000)
            if(!opened) {
                val image=java.io.File(context.getExternalFilesDir(null),"history-start-failure.png")
                val tree=java.io.File(context.getExternalFilesDir(null),"history-start-failure.xml")
                device.takeScreenshot(image);device.dumpWindowHierarchy(tree)
                device.executeShellCommand("cp ${image.absolutePath} /data/local/tmp/${image.name}")
                device.executeShellCommand("cp ${tree.absolutePath} /data/local/tmp/${tree.name}")
            }
            assertTrue("Main history button was not accessible",opened)
            val history=find(By.desc("Suchhistorie"))
            val settings=find(By.desc("Einstellungen"))
            assertTrue(history.visibleBounds.centerX()<settings.visibleBounds.centerX())
            history.click()
            assertTrue(device.wait(Until.hasObject(By.text("Teststart → Testziel")),10_000))
            fun localStamp(time:Long)=java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
            assertTrue(device.hasObject(By.text("Geplante Ankunft "+localStamp(now+3_600_000))))
            assertTrue(device.hasObject(By.text("Gesucht am "+localStamp(now))))
            find(By.text("Teststart → Testziel")).click()
            assertTrue(device.wait(Until.hasObject(By.text("Neu berechnen")),10_000))
            assertTrue(device.hasObject(By.text("Als Vorlage verwenden")))
            assertTrue(device.hasObject(By.text("Im Kalender speichern")))
            assertTrue(device.hasObject(By.textContains("Gespeichertes Ergebnis.")))
            val capture=java.io.File(context.getExternalFilesDir(null),"history-detail.png")
            assertTrue(device.takeScreenshot(capture))
            device.executeShellCommand("cp ${capture.absolutePath} /data/local/tmp/${capture.name}")
            val mapBounds=find(By.desc("Gespeicherte Route, Offline-Karte")).visibleBounds
            val captionBounds=find(By.textContains("Offline: gespeicherter Verlauf")).visibleBounds
            assertTrue("History caption overlaps the map",captionBounds.top>=mapBounds.bottom)
            // Reading history must leave the stored calculation unchanged.
            assertEquals(now,store.flow.first().entries.single().calculatedAt)
            find(By.desc("Historie schließen")).click()
            find(By.desc("Suchhistorie")).click()
            find(By.text("Historieneinstellungen")).click()
            assertTrue(device.wait(Until.hasObject(By.text("Maximale Eintragszahl")),10_000))
            val input=find(By.clazz("android.widget.EditText").text("50"))
            input.click()
            input.text="2"
            assertTrue("Entry-limit edit was not reflected in the field",
                device.wait(Until.hasObject(By.clazz("android.widget.EditText").text("2")),5000))
            // Close the IME before clicking the action below the input. With the
            // keyboard open its accessible node can exist outside the usable viewport.
            device.pressBack()
            device.waitForIdle()
            assertTrue("Settings closed instead of dismissing the keyboard",
                device.hasObject(By.text("Maximale Eintragszahl")))
            val apply=find(By.text("Eintragsgrenze übernehmen"))
            assertTrue("Limit action must be enabled after changing the number",apply.isEnabled)
            apply.click()
            // UiAutomator injects the tap before Compose has necessarily handled it.
            // Drain UI work first, then observe disk state off the instrumentation thread.
            // A loaded software emulator can take longer than the old 10-second budget.
            device.waitForIdle()
            try {
                withContext(Dispatchers.IO) {
                    withTimeout(30_000) { store.flow.first { it.limit == 2 } }
                }
            } catch(error:TimeoutCancellationException) {
                val state=store.flow.first()
                throw AssertionError("Limit was not saved: limit=${state.limit}, error=${state.error}, actionEnabled=${apply.isEnabled}",error)
            }
            assertEquals(2,store.flow.first().limit)
        } finally {
            store.configure(false,50)
        }
    }
}
