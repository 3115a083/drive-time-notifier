package de.drivetime.notifier.routing

import de.drivetime.notifier.network.*
import de.drivetime.notifier.model.AddressSuggestion
import de.drivetime.notifier.network.readStringLimited
import de.drivetime.notifier.network.awaitResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

class PhotonSearchService(
    private val baseUrl: String,
    private val userAgent: String,
    private val fallbackEndpoints: List<String> = emptyList(),
    private val client: OkHttpClient = OkHttpClient.Builder().endpointSecurity()
        .eventListenerFactory(NetworkPhaseTrace.factory)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
    private val fallbackLookup: (suspend (String)->AddressSuggestion?)? = null
) {
    companion object {
        private val chosen=java.util.Collections.synchronizedMap(
            object:LinkedHashMap<Pair<List<String>,String>,AddressSuggestion>(64,0.75f,true) {
                override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<List<String>,String>,AddressSuggestion>?)=size>64
            }
        )
        fun rememberChoice(endpoints:List<String>,value:AddressSuggestion) {
            if(value.latitude?.let {it in -90.0..90.0}==true && value.longitude?.let {it in -180.0..180.0}==true) chosen.put(endpoints.distinct() to normalizedRoutingAddress(value.label),value)
        }
    }
    internal suspend fun testEndpoint() { searchEndpoint(baseUrl,"Berlin","en",null,1) }

    suspend fun suggest(query: String, language: String): List<AddressSuggestion> = withContext(Dispatchers.IO) {
        val clean = normalizedRoutingAddress(query)
        if (clean.length < 3) return@withContext emptyList()

        val country = Locale.getDefault().country.trim().uppercase()
        val local = if (country.length == 2) search(clean, language, country, 6) else emptyList()
        if (local.isNotEmpty()) return@withContext local.take(6)

        val global = search(clean, language, null, 8)
        (local + global).distinctBy { it.label.lowercase() }.take(6)
    }

    suspend fun geocode(query: String): AddressSuggestion = withContext(Dispatchers.IO) {
        val clean = normalizedRoutingAddress(query)
        require(clean.isNotBlank()) { "Address is empty." }
        de.drivetime.notifier.sharing.SharedDestination.coordinates(clean)?.let { (lat, lon) ->
            return@withContext AddressSuggestion(clean, lat, lon)
        }
        chosen.get((listOf(baseUrl)+fallbackEndpoints).distinct() to clean)?.let {return@withContext it}
        try {
            val country = Locale.getDefault().country.trim().uppercase()
            if (country.length == 2) {
                search(clean, "en", country, 3).firstOrNull()?.let { return@withContext it }
            }
            search(clean, "en", null, 3).firstOrNull() ?: error("Address not found")
        } catch (e:kotlinx.coroutines.CancellationException) { throw e }
        catch (e:Exception) {
            // Respect custom/private geocoder choices. Use the Android backend only for stock configuration.
            if ((listOf(baseUrl)+fallbackEndpoints).all {it.trimEnd('/')=="https://photon.komoot.io"}) {
                fallbackLookup?.invoke(clean)?.let {return@withContext it}
            }
            throw e
        }
    }

    private suspend fun search(
        query: String,
        language: String,
        countryCode: String?,
        limit: Int
    ): List<AddressSuggestion> {
        return firstNonEmptyLookup(listOf(baseUrl) + fallbackEndpoints) { endpoint ->
            searchEndpoint(endpoint, query, language, countryCode, limit)
        }
    }

    private suspend fun searchEndpoint(endpoint: String, query: String, language: String, countryCode: String?, limit: Int): List<AddressSuggestion> {
        val base = endpoint.toHttpUrl()
        require(base.isHttps) { "Photon endpoint must use HTTPS." }
        val builder = base.newBuilder().apply {
            if(base.pathSegments.lastOrNull { it.isNotBlank() } != "api") addPathSegment("api")
        }
            .addQueryParameter("q", query)
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("lang", language)
        if (!countryCode.isNullOrBlank()) builder.addQueryParameter("countrycode", countryCode)

        val trace = NetworkPhaseTrace()
        val request = Request.Builder().endpointScope(endpoint).tag(NetworkPhaseTrace::class.java,trace)
            .url(builder.build())
            .header("User-Agent", userAgent)
            .get()
            .build()

        val diagnostics = de.drivetime.notifier.debug.NetworkStageDiagnostics(
            "Photon", "address lookup", client.callTimeoutMillis, client.connectTimeoutMillis, trace
        )
        val started = System.nanoTime()
        val at = System.currentTimeMillis()
        val fingerprint = EndpointSecurity.fingerprint(endpoint)
        try {
        val suggestions = client.newCall(request).awaitResponse().use { response ->
            check(response.isSuccessful) { "Photon HTTP ${response.code}" }
            val features = JSONObject(response.body?.readStringLimited().orEmpty()).getJSONArray("features")
            buildList {
                for (i in 0 until features.length()) {
                    val feature = features.getJSONObject(i)
                    val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                    val lat=coords.optDouble(1); val lon=coords.optDouble(0)
                    if(lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                    val p = feature.optJSONObject("properties") ?: continue
                    val label = listOf(
                        p.optString("name"),
                        p.optString("street"),
                        p.optString("housenumber"),
                        p.optString("postcode"),
                        p.optString("city"),
                        p.optString("state"),
                        p.optString("country")
                    ).filter { it.isNotBlank() }.distinct().joinToString(", ")
                    if (label.isNotBlank()) {
                        add(AddressSuggestion(label, coords.optDouble(1), coords.optDouble(0)))
                    }
                }
            }
        }
        ServiceMonitor.record(ServiceMonitor.endpointId("Photon", endpoint), fingerprint, true, (System.nanoTime()-started)/1_000_000, at)
        diagnostics.success()
        return suggestions
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            diagnostics.failure(cancelled)
            throw cancelled
        }
        catch (error: Exception) {
            diagnostics.failure(error)
            ServiceMonitor.record(ServiceMonitor.endpointId("Photon", endpoint), fingerprint, false, (System.nanoTime()-started)/1_000_000, at)
            if (de.drivetime.notifier.debug.NetworkStageDiagnostics.isTimeout(error)) {
                throw java.io.IOException("Photon: address lookup timed out (call limit ${client.callTimeoutMillis / 1000}s).", error)
            }
            if(EndpointSecurity.configured(endpoint)) throw java.io.IOException("Photon response could not be read.")
            throw error
        }
    }
}
