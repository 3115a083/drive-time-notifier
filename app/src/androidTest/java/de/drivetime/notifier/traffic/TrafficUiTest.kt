package de.drivetime.notifier.traffic

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import de.drivetime.notifier.data.AppLanguage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.*

class TrafficUiTest {
    @get:Rule val compose=createComposeRule()
    @Test fun bellShowsSavedJourneyAndDeleteRemovesIt() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val store=TrafficStore(context)
        val d=WatchedDrive("ui-traffic",origin="Start",destination="Ziel",departure=System.currentTimeMillis()+7200000,
            arrival=System.currentTimeMillis()+8000000,baselineMinutes=0,bufferMinutes=5,polyline="",prepared=true,status="scheduled")
        runBlocking {store.update {TrafficState(enabled=true,drives=listOf(d),ready=true)}}
        try {
            compose.setContent {MaterialTheme {TrafficBell(AppLanguage.GERMAN)}}
            compose.waitUntil(10000) {compose.onAllNodesWithContentDescription("Fahrten mit Stauprüfung").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithContentDescription("Fahrten mit Stauprüfung").performClick()
            compose.onNodeWithText("Start → Ziel").assertIsDisplayed()
            val device=androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val screenshot=java.io.File(context.getExternalFilesDir(null),"traffic-overview.png")
            assertTrue(device.takeScreenshot(screenshot))
            device.executeShellCommand("cp ${screenshot.absolutePath} /data/local/tmp/traffic-overview.png")
            compose.onNode(isToggleable()).performClick()
            compose.waitUntil(10000) {runBlocking {!store.flow.first().drives.single().enabled}}
            compose.onNodeWithContentDescription("Fahrt löschen").performClick()
            compose.onNodeWithText("Löschen",useUnmergedTree=true).performClick()
            compose.waitUntil(10000) {runBlocking {store.flow.first().drives.isEmpty()}}
        }finally {runBlocking {TrafficScheduler.configure(context,enabled=false);store.update {TrafficState(ready=true)}}}
    }
}
