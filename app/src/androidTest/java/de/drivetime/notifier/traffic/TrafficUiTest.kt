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
    @Test fun expiredJourneysAreRemovedAndTripsSortByTheirOwnCheckTime() {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val store=TrafficStore(c);val now=System.currentTimeMillis()
        fun trip(id:String,hours:Int,lead:Int)=WatchedDrive(id,origin=id,destination="Ziel",departure=now+hours*3600000L,
            arrival=now+(hours+1)*3600000L,baselineMinutes=0,bufferMinutes=0,polyline="",leadOverride=lead)
        val later=trip("Alpha",3,10);val earlier=trip("Zulu",4,180)
        runBlocking {store.update {TrafficState(enabled=true,drives=listOf(later,trip("Expired",-1,60),earlier),ready=true)}}
        try {
            compose.setContent {MaterialTheme {TrafficBell(AppLanguage.GERMAN,true)}}
            compose.waitUntil(10000) {runBlocking {store.flow.first().drives.size==2}}
            val first=compose.onNodeWithText("Zulu → Ziel").fetchSemanticsNode().boundsInRoot
            val second=compose.onNodeWithText("Alpha → Ziel").fetchSemanticsNode().boundsInRoot
            assertTrue(first.top<second.top)
            compose.onNodeWithText("Expired → Ziel").assertDoesNotExist()
        } finally {runBlocking {store.update {TrafficState(ready=true)}}}
    }

    @Test fun failedSectionLookupCanBeRetriedWithoutLosingCheckpoint() {
        val c=InstrumentationRegistry.getInstrumentation().targetContext
        val store=TrafficStore(c)
        val now=System.currentTimeMillis()
        val d=WatchedDrive("retry-ui",origin="Start",destination="Ziel",departure=now+3600000,
            arrival=now+7200000,baselineMinutes=0,bufferMinutes=0,polyline="",nextPoint=255,status="failed",detail="sections")
        runBlocking {store.update {TrafficState(enabled=true,drives=listOf(d),ready=true)}}
        try {
            compose.setContent {MaterialTheme {TrafficBell(AppLanguage.GERMAN,openInitially=true)}}
            compose.waitUntil(10000) {compose.onAllNodesWithContentDescription("Abschnittssuche wiederholen").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithContentDescription("Abschnittssuche wiederholen").performClick()
            compose.waitUntil(10000) {runBlocking {store.flow.first().drives.single().revision!=d.revision}}
            val latest=runBlocking {store.flow.first().drives.single()}
            assertEquals(255,latest.nextPoint)
            assertEquals(d.id,latest.id)
        }finally {runBlocking {TrafficScheduler.change(c,d.id,delete=true);store.update {TrafficState(ready=true)}}}
    }
    @Test fun testerPostsMarkedAndroidNotificationWithoutAddingWatchedTrip() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val c=instrumentation.targetContext
        if(android.os.Build.VERSION.SDK_INT>=33)
            instrumentation.uiAutomation.grantRuntimePermission(c.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        val store=TrafficStore(c)
        val before=runBlocking {store.flow.first()}
        val manager=c.getSystemService(android.app.NotificationManager::class.java)
        TrafficNotifications.cancel(c,TEST_DRIVE)
        try {
            compose.setContent { MaterialTheme {TrafficTester(AppLanguage.GERMAN) {
                listOf(TrafficIncident("fixture","A3 Testabschnitt",listOf(RoadPoint(50.0,8.0),RoadPoint(50.01,8.0)),18,false,true))
            }}}
            compose.onNodeWithText("Stau-Tester").performClick()
            compose.waitUntil(10000) {manager.activeNotifications.any {it.tag==TEST_DRIVE}}
            val n=manager.activeNotifications.first {it.tag==TEST_DRIVE}.notification
            assertEquals("Stauwarnung",n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
            assertTrue(n.extras.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT).toString().contains("A3 Testabschnitt: etwa 18 Min."))
            assertTrue(n.actions.any {it.title=="Strecke neu berechnen"})
            assertEquals(before,runBlocking {store.flow.first()})
        } finally {TrafficNotifications.cancel(c,TEST_DRIVE)}
    }
    @Test fun localTestsUseIndependentChannelsWithoutLiveIncidents() {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val c=instrumentation.targetContext
        if(android.os.Build.VERSION.SDK_INT>=33)
            instrumentation.uiAutomation.grantRuntimePermission(c.packageName,android.Manifest.permission.POST_NOTIFICATIONS)
        val manager=c.getSystemService(android.app.NotificationManager::class.java)
        val channels=setOf("motorway_alerts",WeatherJobs.channel)
        try {
            for(weather in listOf(false,true))
                assertEquals(Delivery.POSTED,TrafficNotifications.test(c,AppLanguage.GERMAN,weather))
            compose.waitUntil(10000) {
                manager.activeNotifications.filter {it.id==7404}.map {it.notification.channelId}.toSet()==channels
            }
        } finally { channels.forEach {manager.cancel("test-$it",7404)} }
    }

    @Test fun bellShowsSavedJourneyAndDeleteRemovesIt() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val store=TrafficStore(context)
        val d=WatchedDrive("ui-traffic",origin="Start",destination="Ziel",departure=System.currentTimeMillis()+7200000,
            arrival=System.currentTimeMillis()+8000000,baselineMinutes=0,bufferMinutes=5,
            polyline=de.drivetime.notifier.routing.PolylineEncoder.encode(listOf(org.osmdroid.util.GeoPoint(51.5,7.46),org.osmdroid.util.GeoPoint(51.45,7.01))),
            sections=listOf(MotorwaySection("A40",listOf(RoadPoint(51.5,7.46),RoadPoint(51.45,7.01)))),prepared=true,status="scheduled")
        runBlocking {store.update {TrafficState(enabled=true,drives=listOf(d),ready=true)}}
        try {
            compose.setContent {MaterialTheme {TrafficBell(AppLanguage.GERMAN)}}
            compose.waitUntil(10000) {compose.onAllNodesWithContentDescription("Überwachte Fahrten").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithContentDescription("Überwachte Fahrten").performClick()
            compose.onNodeWithText("Start → Ziel").assertIsDisplayed()
            val device=androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            val screenshot=java.io.File(context.getExternalFilesDir(null),"traffic-overview.png")
            assertTrue(device.takeScreenshot(screenshot))
            device.executeShellCommand("cp ${screenshot.absolutePath} /data/local/tmp/traffic-overview.png")
            compose.onAllNodes(isToggleable()).assertCountEquals(0)
            compose.onNodeWithText("Prüfung ausstehend").assertIsDisplayed()
            compose.onNodeWithText("Start → Ziel").performClick()
            val list=compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex))
            compose.waitUntil(10000) {
                runCatching {list.performScrollToNode(hasText("A40",substring=true))}.isSuccess
            }
            compose.onNodeWithText("A40",substring=true).assertIsDisplayed()
            list.performScrollToNode(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextReplacement("35")
            compose.waitUntil(10000) {runBlocking {store.flow.first().drives.single().leadOverride==35}}
            compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsActions.ScrollToIndex)).performScrollToIndex(0)
            compose.onNodeWithText("Alle Fahrten").performClick()
            compose.onNodeWithContentDescription("Fahrt löschen").performClick()
            compose.onNodeWithText("Löschen",useUnmergedTree=true).performClick()
            compose.waitUntil(10000) {runBlocking {store.flow.first().drives.isEmpty()}}
        }finally {runBlocking {TrafficScheduler.configure(context,enabled=false);store.update {TrafficState(ready=true)}}}
    }
}
