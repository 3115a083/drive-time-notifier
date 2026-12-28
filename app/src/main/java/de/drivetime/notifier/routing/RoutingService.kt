package de.drivetime.notifier.routing

import android.content.Context
import de.drivetime.notifier.data.AppSettings
import de.drivetime.notifier.data.RoutingProvider
import de.drivetime.notifier.data.routingOrder
import de.drivetime.notifier.model.AddressSuggestion
import de.drivetime.notifier.model.RouteEstimate
import de.drivetime.notifier.model.RouteRequest
import de.drivetime.notifier.security.SecureApiKeyStore

interface RoutingService {
    suspend fun route(request: RouteRequest): RouteEstimate
}

interface CancelableRoutingService : RoutingService {
    fun cancelActiveCalls()
}

interface AddressSearchService {
    suspend fun suggest(query: String, language: String): List<AddressSuggestion>
}

data class ResolvedRoutePoints(
    val originLatitude: Double,
    val originLongitude: Double,
    val destinationLatitude: Double,
    val destinationLongitude: Double
)

private class FallbackRoutingService(
    private val context: Context,
    private val settings: AppSettings,
    private val automated: Boolean
) : CancelableRoutingService {
    @Volatile
    private var activeService: UnifiedRoutingService? = null

    override suspend fun route(request: RouteRequest): RouteEstimate {
        val geocoder = PhotonSearchService(settings.photonBaseUrl, context.packageName, settings.photonEndpoints, fallbackLookup = { PlatformAddressLookup.find(context.applicationContext,it) })
        val origin = try { geocoder.geocode(request.origin) }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){throw RouteFailure("origin", e)}
        val destination = try { geocoder.geocode(request.destination) }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){throw RouteFailure("destination", e)}
        val points = ResolvedRoutePoints(
            originLatitude = origin.latitude ?: error("Origin latitude missing."),
            originLongitude = origin.longitude ?: error("Origin longitude missing."),
            destinationLatitude = destination.latitude ?: error("Destination latitude missing."),
            destinationLongitude = destination.longitude ?: error("Destination longitude missing.")
        )

        val providers = settings.routingOrder()

        val failures = mutableListOf<String>()
        val keyStore = SecureApiKeyStore(context)
        val attempted=mutableSetOf<String>()
        for (provider in providers) {
            if(!attempted.add(provider.id))continue
            if (provider.keyRequired && keyStore.read(provider).isNullOrBlank()) {
                failures += "${provider.displayName}: API key missing"
                continue
            }
            val service = UnifiedRoutingService(
                context = context,
                settings = settings.copy(routingProvider = provider),
                keyStore = keyStore,
                budget = RequestBudgetStore(context),
                automated = automated
            )
            activeService = service
            val result = runCatching { service.routeResolved(request, points) }
            activeService = null
            if (result.exceptionOrNull() is kotlinx.coroutines.CancellationException) throw result.exceptionOrNull()!!
            result.getOrNull()?.let { return de.drivetime.notifier.traffic.enrichTraffic(context,settings,it.copy(providerId = provider.id),request,points,attempted,automated) }
            val message = result.exceptionOrNull()?.message.orEmpty().ifBlank { "unknown error" }
            failures += "${provider.displayName}: $message"
        }

        throw RouteFailure("providers", IllegalStateException(failures.joinToString(" | ")) )
    }

    override fun cancelActiveCalls() {
        activeService?.cancelActiveCalls()
    }
}

object RoutingServiceFactory {
    fun create(context: Context, settings: AppSettings, automated: Boolean = false): RoutingService =
        FallbackRoutingService(context, settings, automated)

    fun addressSearch(context: Context, settings: AppSettings): AddressSearchService =
        object : AddressSearchService {
            override suspend fun suggest(query: String, language: String): List<AddressSuggestion> =
                PhotonSearchService(settings.photonBaseUrl, context.packageName, settings.photonEndpoints).suggest(query, language)
        }
}
