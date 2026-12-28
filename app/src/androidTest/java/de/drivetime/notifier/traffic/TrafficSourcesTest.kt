package de.drivetime.notifier.traffic

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import de.drivetime.notifier.data.*
import de.drivetime.notifier.routing.RequestBudgetStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class TrafficSourcesTest {
    @get:Rule val compose=createComposeRule()
    private val context=InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun independentChoicesAndSourceStatus() {
        val opts=TrafficOptions(context)
        val before=runBlocking {TrafficStore(context).flow.first().enabled}
        opts.prefs.edit().clear().commit()
        try {
            compose.setContent {MaterialTheme {Column {TrafficSources(AppLanguage.GERMAN)}}}
            compose.onNode(isToggleable()).performClick()
            compose.waitForIdle()
            assertTrue(opts.forecast)
            assertFalse(opts.enabled)
            assertEquals(before,runBlocking {TrafficStore(context).flow.first().enabled})
            compose.onNodeWithText("Quellen",substring=true).performClick()
            compose.onNodeWithText("Genauigkeit nicht gemessen",substring=true).assertExists()
            compose.onNodeWithText("Eigener Server",substring=true).performScrollTo().performClick()
            compose.onNodeWithText("HTTPS URL").assertExists().performScrollTo().performTextReplacement("https://offline.invalid")
            compose.onNodeWithText("Header hinzufügen").performScrollTo().performClick()
            compose.onNodeWithText("Header-Name").performScrollTo().performTextInput("X-Example")
            compose.onNodeWithText("Speichern").assertIsNotEnabled()
            compose.onNodeWithText("Header-Wert").performScrollTo().performTextInput("test-value")
            compose.onNodeWithText("Speichern").performScrollTo().performClick()
            compose.waitForIdle()
            val base=requireNotNull(opts.url)
            assertTrue(base.startsWith("https://offline.invalid"))
            assertEquals("X-Example",de.drivetime.notifier.network.EndpointSecurity.headers(base)?.single()?.name)
            compose.onNodeWithText("HTTPS URL").performScrollTo().performTextReplacement("https://another.invalid")
            compose.onNodeWithText("Header-Wert").assertDoesNotExist()
            compose.onNodeWithText("Speichern").performScrollTo().performClick()
            compose.waitForIdle()
            assertNull(de.drivetime.notifier.network.EndpointSecurity.headers(requireNotNull(opts.url)))
            de.drivetime.notifier.network.EndpointSecurity.saveHeaders(base,emptyList())
            assertFalse(opts.enabled)
        } finally {opts.prefs.edit().clear().commit()}
    }

    @Test fun categoryChangeKeepsOrderAndDoesNotActivateRegionalFeed() {
        val opts=TrafficOptions(context)
        opts.prefs.edit().clear().commit()
        val initial=opts.order
        compose.setContent {MaterialTheme {Column {TrafficSources(AppLanguage.GERMAN)}}}
        compose.onNodeWithText("Quellen",substring=true).performClick()
        compose.onNodeWithText("Bundesländer").performScrollTo().performClick()
        compose.onNodeWithText("Baden-Württemberg · MobiData BW").assertExists()
        compose.onNodeWithText("TomTom").assertDoesNotExist()
        compose.onNodeWithText("Geplant").performScrollTo().performClick()
        compose.onNodeWithText("Mobilithek").assertExists()
        assertFalse(opts.selected("bw"))
        assertEquals(initial,opts.order)
    }

    @Test fun separateInstancesCannotExceedSharedLimit() {
        val platform="fixture-"+java.util.UUID.randomUUID()
        val period=LimitPeriod.DAILY
        val accepted=runBlocking {
            (1..30).map {i->async(Dispatchers.IO){
                runCatching {RequestBudgetStore(context).reserve(platform,7,period,product=if(i%2==0)"routing" else "incident")}.isSuccess
            }}.awaitAll().count {it}
        }
        assertEquals(7,accepted)
        val budget=RequestBudgetStore(context)
        assertEquals(7,budget.used(platform,period))
        budget.cooldown(platform,"routing",60)
        assertTrue(runCatching {budget.reserve(platform,8,period,product="routing")}.isFailure)
        budget.reserve(platform,8,period,product="incident")
    }
}
