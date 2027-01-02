package de.drivetime.notifier.routing

import androidx.test.ext.junit.runners.AndroidJUnit4
import de.drivetime.notifier.debug.RequestDebugLog
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.SocketTimeoutException

@RunWith(AndroidJUnit4::class)
class PhotonDiagnosticsTest {
    @Test fun geocodingUsesNextConfiguredEndpointAfterEmptyResponse() = runBlocking {
        val hosts=mutableListOf<String>()
        val client=OkHttpClient.Builder().addInterceptor { chain ->
            val host=chain.request().url.host;hosts+=host
            val body=if(host=="empty.example") """{"features":[]}""" else
                """{"features":[{"geometry":{"coordinates":[8.5,50.1]},"properties":{"name":"Test address"}}]}"""
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(200).message("OK").body(okhttp3.ResponseBody.create(null,body)).build()
        }.build()
        val result=PhotonSearchService("https://empty.example","test",listOf("https://ok.example"),client).geocode("Test\naddress")
        assertEquals(50.1,result.latitude!!,0.0)
        assertEquals(listOf("empty.example","ok.example"),hosts)
    }
    @Test fun timeoutRecoversBothAddressesButCustomSourcesStayExclusive() = runBlocking {
        val client=OkHttpClient.Builder().addInterceptor {throw SocketTimeoutException("fixture")}.build()
        val resolved=mutableListOf<String>()
        val backup:suspend (String)->de.drivetime.notifier.model.AddressSuggestion?={query->
            resolved+=query
            de.drivetime.notifier.model.AddressSuggestion(query,50.0,8.0)
        }
        val stock=PhotonSearchService("https://photon.komoot.io","test",client=client,fallbackLookup=backup)
        for(label in listOf("Fixture start","Fixture destination")) assertEquals(label,stock.geocode(label).label)
        val custom=PhotonSearchService("https://custom.example","test",client=client,fallbackLookup=backup)
        try {custom.geocode("Private fixture");fail("Custom source must not silently switch")}catch(_:java.io.IOException){}
        assertEquals(listOf("Fixture start","Fixture destination"),resolved)
    }

    @Test fun selectedCoordinatesSurvivePhotonOutage() = runBlocking {
        val url="https://selection.example"
        val choice=de.drivetime.notifier.model.AddressSuggestion("Selected fixture",51.1,8.5)
        PhotonSearchService.rememberChoice(listOf(url),choice)
        val client=OkHttpClient.Builder().addInterceptor {throw AssertionError("Unexpected second geocoding call")}.build()
        assertEquals(choice,PhotonSearchService(url,"test",client=client).geocode(choice.label))
    }

    @Test fun actualLookupTimeoutAppearsInExportWithoutQueryOrExceptionSecrets() = runBlocking {
        RequestDebugLog.clear()
        val client = OkHttpClient.Builder().addInterceptor {
            throw SocketTimeoutException("private-response secret-credential")
        }.build()
        val service = PhotonSearchService("https://example.org", "diagnostic-test", client = client)
        try {
            service.testEndpoint()
            fail("Expected timeout")
        } catch (error: java.io.IOException) {
            assertTrue(error.message.orEmpty().contains("Photon: address lookup timed out"))
        }
        val entries = RequestDebugLog.entries.value
        assertEquals(listOf("started", "timeout"), entries.map { it.result })
        val exported = RequestDebugLog.format()
        for (secret in listOf("Berlin", "private-response", "secret-credential", "example.org")) {
            assertFalse(exported.contains(secret))
        }
        RequestDebugLog.clear()
    }
}
