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
            compose.onNodeWithText("Eigener Server",substring=true).performClick()
            compose.onNodeWithText("HTTPS URL").assertExists()
        } finally {opts.prefs.edit().clear().commit()}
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
