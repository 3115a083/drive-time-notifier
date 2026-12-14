package de.drivetime.notifier.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

private val Context.dataStore by preferencesDataStore("settings")

enum class RoutingProvider(
    val id: String,
    val displayName: String,
    val reliabilityScore: Int,
    val trafficAware: Boolean,
    val keyRequired: Boolean,
    val costRisk: Boolean
) {
    TOMTOM("tomtom", "TomTom Routing", 5, true, true, true),
    VALHALLA("valhalla", "Valhalla", 4, false, false, false),
    OPENROUTESERVICE("openrouteservice", "openrouteservice", 4, false, true, false),
    OSRM("osrm", "OSRM", 3, false, false, false),
    GRAPHHOPPER("graphhopper", "GraphHopper", 4, false, true, false),
    GOOGLE("google", "Google Routes", 5, true, true, true),
    HERE("here", "HERE Routing", 5, true, true, true);

    companion object {
        fun fromId(id: String?): RoutingProvider = entries.firstOrNull { it.id == id } ?: VALHALLA
    }
}

enum class AppLanguage(val id: String) {
    ENGLISH("en"), GERMAN("de");
    companion object {
        fun fromId(id: String?): AppLanguage = entries.firstOrNull { it.id == id }
            ?: if (Locale.getDefault().language.equals("de", true)) GERMAN else ENGLISH
    }
}

enum class AppAppearance(val id: String) {
    SYSTEM("system"), LIGHT("light"), DARK("dark");
    companion object {
        fun fromId(id: String?): AppAppearance = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class ColorPalette(val id: String, val label: String) {
    MATERIAL_YOU("material_you", "Material You"),
    VIOLET("violet", "Violet"),
    OCEAN("ocean", "Ocean"),
    FOREST("forest", "Forest"),
    SUNSET("sunset", "Sunset"),
    ROSE("rose", "Rose"),
    GRAPHITE("graphite", "Graphite");

    companion object {
        fun fromId(id: String?): ColorPalette = when (id) {
            "proton" -> MATERIAL_YOU
            "aurora" -> VIOLET
            else -> entries.firstOrNull { it.id == id } ?: MATERIAL_YOU
        }
    }
}

enum class LimitPeriod(val id: String) {
    DAILY("daily"), WEEKLY("weekly"), MONTHLY("monthly");
    companion object {
        fun fromId(id: String?): LimitPeriod = entries.firstOrNull { it.id == id } ?: DAILY
    }
}

data class ProviderCaps(
    val valhalla: Int = 100,
    val openRouteService: Int = 2_000,
    val osrm: Int = 100,
    val graphHopper: Int = 500,
    val google: Int = 5_000,
    val here: Int = 1_000,
    val tomTom: Int = 2_500
) {
    fun forProvider(provider: RoutingProvider): Int = when (provider) {
        RoutingProvider.VALHALLA -> valhalla
        RoutingProvider.OPENROUTESERVICE -> openRouteService
        RoutingProvider.OSRM -> osrm
        RoutingProvider.GRAPHHOPPER -> graphHopper
        RoutingProvider.GOOGLE -> google
        RoutingProvider.HERE -> here
        RoutingProvider.TOMTOM -> tomTom
    }

    fun withProvider(provider: RoutingProvider, value: Int): ProviderCaps = when (provider) {
        RoutingProvider.VALHALLA -> copy(valhalla = value)
        RoutingProvider.OPENROUTESERVICE -> copy(openRouteService = value)
        RoutingProvider.OSRM -> copy(osrm = value)
        RoutingProvider.GRAPHHOPPER -> copy(graphHopper = value)
        RoutingProvider.GOOGLE -> copy(google = value)
        RoutingProvider.HERE -> copy(here = value)
        RoutingProvider.TOMTOM -> copy(tomTom = value)
    }
}

data class ProviderLimitPeriods(
    val valhalla: LimitPeriod = LimitPeriod.DAILY,
    val openRouteService: LimitPeriod = LimitPeriod.DAILY,
    val osrm: LimitPeriod = LimitPeriod.DAILY,
    val graphHopper: LimitPeriod = LimitPeriod.DAILY,
    val google: LimitPeriod = LimitPeriod.DAILY,
    val here: LimitPeriod = LimitPeriod.DAILY,
    val tomTom: LimitPeriod = LimitPeriod.DAILY
) {
    fun forProvider(provider: RoutingProvider): LimitPeriod = when (provider) {
        RoutingProvider.VALHALLA -> valhalla
        RoutingProvider.OPENROUTESERVICE -> openRouteService
        RoutingProvider.OSRM -> osrm
        RoutingProvider.GRAPHHOPPER -> graphHopper
        RoutingProvider.GOOGLE -> google
        RoutingProvider.HERE -> here
        RoutingProvider.TOMTOM -> tomTom
    }

    fun withProvider(provider: RoutingProvider, value: LimitPeriod): ProviderLimitPeriods = when (provider) {
        RoutingProvider.VALHALLA -> copy(valhalla = value)
        RoutingProvider.OPENROUTESERVICE -> copy(openRouteService = value)
        RoutingProvider.OSRM -> copy(osrm = value)
        RoutingProvider.GRAPHHOPPER -> copy(graphHopper = value)
        RoutingProvider.GOOGLE -> copy(google = value)
        RoutingProvider.HERE -> copy(here = value)
        RoutingProvider.TOMTOM -> copy(tomTom = value)
    }
}

data class ProviderTimeouts(
    val valhalla: Int = 18,
    val openRouteService: Int = 18,
    val osrm: Int = 14,
    val graphHopper: Int = 18,
    val google: Int = 22,
    val here: Int = 18,
    val tomTom: Int = 16
) {
    fun forProvider(provider: RoutingProvider): Int = when (provider) {
        RoutingProvider.VALHALLA -> valhalla
        RoutingProvider.OPENROUTESERVICE -> openRouteService
        RoutingProvider.OSRM -> osrm
        RoutingProvider.GRAPHHOPPER -> graphHopper
        RoutingProvider.GOOGLE -> google
        RoutingProvider.HERE -> here
        RoutingProvider.TOMTOM -> tomTom
    }

    fun withProvider(provider: RoutingProvider, value: Int): ProviderTimeouts = when (provider) {
        RoutingProvider.VALHALLA -> copy(valhalla = value)
        RoutingProvider.OPENROUTESERVICE -> copy(openRouteService = value)
        RoutingProvider.OSRM -> copy(osrm = value)
        RoutingProvider.GRAPHHOPPER -> copy(graphHopper = value)
        RoutingProvider.GOOGLE -> copy(google = value)
        RoutingProvider.HERE -> copy(here = value)
        RoutingProvider.TOMTOM -> copy(tomTom = value)
    }
}

data class AppSettings(
    val homeName: String = "Standard",
    val homeAddress: String = "",
    val savedPlaces: Set<String> = emptySet(),
    val calendarStartLocations: Set<String> = emptySet(),
    val exclusionRules: Set<String> = emptySet(),
    val bufferMinutes: Int = 15,
    val sharePopupEnabled: Boolean = false,
    val dynamicBufferEnabled: Boolean = false,
    val dynamicBufferLevel: DynamicBufferLevel = DynamicBufferLevel.BALANCED,
    val reminderLeadMinutes: Int = 0,
    val automaticEnabled: Boolean = false,
    val autoHour: Int = 21,
    val autoMinute: Int = 0,
    val outputIcs: Boolean = false,
    val showParking: Boolean = false,
    val parkingResultLimit: Int = 10,
    val parkingMaxDistanceMeters: Int = 1_500,
    val parkingFreeOnly: Boolean = false,
    val showChargingStations: Boolean = false,
    val chargingResultLimit: Int = 5,
    val chargingConnector: ChargingConnectorPreference = ChargingConnectorPreference.ANY,
    val chargingConnectors: Set<ChargingConnectorPreference> = emptySet(),
    val chargingMaxDistanceMeters: Int = 1_500,
    val chargingSpeedPreference: ChargingSpeedPreference = ChargingSpeedPreference.ANY,
    val chargingPreferredOperator: String = "",
    val chargingShowOtherOperators: Boolean = true,
    val chargingUseAutobahn: Boolean = false,
    val chargingUseBNetzA: Boolean = false,
    val chargingNavigateViaStation: Boolean = false,
    val targetCalendarId: Long = -1L,
    val sourceCalendarIds: Set<String> = emptySet(),
    val calendarEventTitle: String = "",
    val routingProvider: RoutingProvider = RoutingProvider.VALHALLA,
    val routingServicesConfigured: Boolean = false,
    val osrmBaseUrl: String = "https://router.project-osrm.org",
    val valhallaBaseUrl: String = "https://valhalla1.openstreetmap.de",
    val photonBaseUrl: String = "https://photon.komoot.io",
    val photonEndpoints: List<String> = emptyList(),
    val overpassBaseUrl: String = "https://overpass-api.de/api/interpreter",
    val overpassEndpoints: List<String> = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
        "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
    ),
    val overpassSplitRequests: Boolean = true,
    val networkDebugVisible: Boolean = false,
    val language: AppLanguage = if (Locale.getDefault().language.equals("de", true)) AppLanguage.GERMAN else AppLanguage.ENGLISH,
    val appearance: AppAppearance = AppAppearance.SYSTEM,
    val palette: ColorPalette = ColorPalette.MATERIAL_YOU,
    val providerCaps: ProviderCaps = ProviderCaps(),
    val providerLimitPeriods: ProviderLimitPeriods = ProviderLimitPeriods(),
    val providerTimeoutSeconds: ProviderTimeouts = ProviderTimeouts(),
    val fallbackProviderIds: List<String> = listOf(RoutingProvider.OSRM.id)
)

class SettingsStore(private val context: Context) {
    private object K {
        val HOME_NAME = stringPreferencesKey("home_name")
        val HOME = stringPreferencesKey("home_address")
        val PLACES = stringSetPreferencesKey("saved_places")
        val CALENDAR_START_LOCATIONS = stringSetPreferencesKey("calendar_start_locations")
        val EXCLUSION_RULES = stringSetPreferencesKey("exclusion_rules")
        val SHARE_POPUP = booleanPreferencesKey("share_overlay_enabled")
        val BUFFER = intPreferencesKey("buffer_minutes")
        val DYNAMIC_BUFFER = booleanPreferencesKey("dynamic_buffer_enabled")
        val DYNAMIC_BUFFER_LEVEL = stringPreferencesKey("dynamic_buffer_level")
        val REMINDER = intPreferencesKey("reminder_lead")
        val AUTO = booleanPreferencesKey("automatic_enabled")
        val HOUR = intPreferencesKey("auto_hour")
        val MINUTE = intPreferencesKey("auto_minute")
        val ICS = booleanPreferencesKey("output_ics")
        val PARKING = booleanPreferencesKey("show_parking")
        val PARKING_RESULT_LIMIT = intPreferencesKey("parking_result_limit")
        val PARKING_MAX_DISTANCE = intPreferencesKey("parking_max_distance_meters")
        val PARKING_FREE_ONLY = booleanPreferencesKey("parking_free_only")
        val CHARGING = booleanPreferencesKey("show_charging_stations")
        val CHARGING_RESULT_LIMIT = intPreferencesKey("charging_result_limit")
        val CHARGING_CONNECTOR = stringPreferencesKey("charging_connector")
        val CHARGING_CONNECTORS = stringSetPreferencesKey("charging_connectors")
        val CHARGING_MAX_DISTANCE = intPreferencesKey("charging_max_distance_meters")
        val CHARGING_SPEED = stringPreferencesKey("charging_speed_preference")
        val CHARGING_OPERATOR = stringPreferencesKey("charging_preferred_operator")
        val CHARGING_OTHER_OPERATORS = booleanPreferencesKey("charging_show_other_operators")
        val CHARGING_AUTOBAHN = booleanPreferencesKey("charging_use_autobahn")
        val CHARGING_BNETZA = booleanPreferencesKey("charging_use_bnetza")
        val CHARGING_NAVIGATE = booleanPreferencesKey("charging_navigate_via_station")
        val TARGET = longPreferencesKey("target_calendar_id")
        val SOURCES = stringSetPreferencesKey("source_calendar_ids")
        val EVENT_TITLE = stringPreferencesKey("calendar_event_title")
        val ROUTING = stringPreferencesKey("routing_provider")
        val SERVICE_LIST_CONFIGURED = booleanPreferencesKey("service_list_configured")
        val OSRM = stringPreferencesKey("osrm_base_url")
        val VALHALLA = stringPreferencesKey("valhalla_base_url")
        val PHOTON = stringPreferencesKey("photon_base_url")
        val PHOTON_ENDPOINTS = stringPreferencesKey("photon_endpoints")
        val OVERPASS = stringPreferencesKey("overpass_base_url")
        val OVERPASS_ENDPOINTS = stringPreferencesKey("overpass_endpoints")
        val OVERPASS_SPLIT = booleanPreferencesKey("overpass_split_requests")
        val NETWORK_DEBUG_VISIBLE = booleanPreferencesKey("network_debug_visible")
        val LEGACY_NOMINATIM = stringPreferencesKey("nominatim_base_url")
        val LANGUAGE = stringPreferencesKey("app_language")
        val APPEARANCE = stringPreferencesKey("appearance")
        val PALETTE = stringPreferencesKey("palette")
        val CAP_VALHALLA = intPreferencesKey("cap_valhalla")
        val CAP_ORS = intPreferencesKey("cap_openrouteservice")
        val CAP_GOOGLE = intPreferencesKey("cap_google")
        val CAP_HERE = intPreferencesKey("cap_here")
        val CAP_GRAPHHOPPER = intPreferencesKey("cap_graphhopper")
        val CAP_OSRM = intPreferencesKey("cap_osrm")
        val CAP_TOMTOM = intPreferencesKey("cap_tomtom")
        val PERIOD_VALHALLA = stringPreferencesKey("period_valhalla")
        val PERIOD_ORS = stringPreferencesKey("period_openrouteservice")
        val PERIOD_GOOGLE = stringPreferencesKey("period_google")
        val PERIOD_HERE = stringPreferencesKey("period_here")
        val PERIOD_GRAPHHOPPER = stringPreferencesKey("period_graphhopper")
        val PERIOD_OSRM = stringPreferencesKey("period_osrm")
        val PERIOD_TOMTOM = stringPreferencesKey("period_tomtom")
        val TIMEOUT_VALHALLA = intPreferencesKey("timeout_valhalla_seconds")
        val TIMEOUT_ORS = intPreferencesKey("timeout_openrouteservice_seconds")
        val TIMEOUT_GOOGLE = intPreferencesKey("timeout_google_seconds")
        val TIMEOUT_HERE = intPreferencesKey("timeout_here_seconds")
        val TIMEOUT_GRAPHHOPPER = intPreferencesKey("timeout_graphhopper_seconds")
        val TIMEOUT_OSRM = intPreferencesKey("timeout_osrm_seconds")
        val TIMEOUT_TOMTOM = intPreferencesKey("timeout_tomtom_seconds")
        val FALLBACK_PROVIDERS = stringPreferencesKey("fallback_providers")
        val CAP_DEFAULTS_VERSION = intPreferencesKey("cap_defaults_version")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { p ->
        val migratedCaps = (p[K.CAP_DEFAULTS_VERSION] ?: 0) < 2
        val legacyOverpass = p[K.OVERPASS] ?: "https://overpass-api.de/api/interpreter"
        val overpassEndpoints = p[K.OVERPASS_ENDPOINTS]
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.startsWith("https://") }
            ?.distinct()
            ?.toList()
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(
                legacyOverpass,
                "https://overpass.private.coffee/api/interpreter",
                "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
            ).distinct()
        AppSettings(
            homeName = p[K.HOME_NAME]?.takeIf { it.isNotBlank() } ?: "Standard",
            homeAddress = p[K.HOME].orEmpty(),
            savedPlaces = p[K.PLACES] ?: emptySet(),
            calendarStartLocations = p[K.CALENDAR_START_LOCATIONS] ?: emptySet(),
            exclusionRules = p[K.EXCLUSION_RULES] ?: emptySet(),
            bufferMinutes = p[K.BUFFER] ?: 15,
            sharePopupEnabled = p[K.SHARE_POPUP] ?: false,
            dynamicBufferEnabled = p[K.DYNAMIC_BUFFER] ?: false,
            dynamicBufferLevel = DynamicBufferLevel.fromId(p[K.DYNAMIC_BUFFER_LEVEL]),
            reminderLeadMinutes = p[K.REMINDER] ?: 0,
            automaticEnabled = p[K.AUTO] ?: false,
            autoHour = p[K.HOUR] ?: 21,
            autoMinute = p[K.MINUTE] ?: 0,
            outputIcs = p[K.ICS] ?: false,
            showParking = p[K.PARKING] ?: false,
            parkingResultLimit = (p[K.PARKING_RESULT_LIMIT] ?: 10).coerceIn(1, 50),
            parkingMaxDistanceMeters = (p[K.PARKING_MAX_DISTANCE] ?: 1_500).coerceIn(100, 10_000),
            parkingFreeOnly = p[K.PARKING_FREE_ONLY] ?: false,
            showChargingStations = p[K.CHARGING] ?: false,
            chargingResultLimit = (p[K.CHARGING_RESULT_LIMIT] ?: 5).coerceIn(1, 50),
            chargingConnector = ChargingConnectorPreference.fromId(p[K.CHARGING_CONNECTOR]),
            chargingConnectors = p[K.CHARGING_CONNECTORS]
                ?.map { ChargingConnectorPreference.fromId(it) }
                ?.filterNot { it == ChargingConnectorPreference.ANY }
                ?.toSet()
                ?: ChargingConnectorPreference.fromId(p[K.CHARGING_CONNECTOR])
                    .takeUnless { it == ChargingConnectorPreference.ANY }
                    ?.let(::setOf)
                    .orEmpty(),
            chargingMaxDistanceMeters = (p[K.CHARGING_MAX_DISTANCE] ?: 1_500).coerceIn(100, 10_000),
            chargingSpeedPreference = ChargingSpeedPreference.fromId(p[K.CHARGING_SPEED]),
            chargingPreferredOperator = p[K.CHARGING_OPERATOR].orEmpty(),
            chargingShowOtherOperators = p[K.CHARGING_OTHER_OPERATORS] ?: true,
            chargingUseAutobahn = p[K.CHARGING_AUTOBAHN] ?: false,
            chargingUseBNetzA = p[K.CHARGING_BNETZA] ?: false,
            chargingNavigateViaStation = p[K.CHARGING_NAVIGATE] ?: false,
            targetCalendarId = p[K.TARGET] ?: -1L,
            sourceCalendarIds = p[K.SOURCES] ?: emptySet(),
            calendarEventTitle = p[K.EVENT_TITLE].orEmpty(),
            routingProvider = RoutingProvider.fromId(p[K.ROUTING]),
            routingServicesConfigured = p[K.SERVICE_LIST_CONFIGURED] ?: false,
            osrmBaseUrl = p[K.OSRM] ?: "https://router.project-osrm.org",
            valhallaBaseUrl = p[K.VALHALLA] ?: "https://valhalla1.openstreetmap.de",
            photonBaseUrl = p[K.PHOTON] ?: "https://photon.komoot.io",
            photonEndpoints = p[K.PHOTON_ENDPOINTS]?.split("\n")?.filter { it.isNotBlank() }.orEmpty(),
            overpassBaseUrl = overpassEndpoints.first(),
            overpassEndpoints = overpassEndpoints,
            overpassSplitRequests = p[K.OVERPASS_SPLIT] ?: true,
            networkDebugVisible = p[K.NETWORK_DEBUG_VISIBLE] ?: false,
            language = AppLanguage.fromId(p[K.LANGUAGE]),
            appearance = AppAppearance.fromId(p[K.APPEARANCE]),
            palette = ColorPalette.fromId(p[K.PALETTE]),
            providerCaps = ProviderCaps(
                valhalla = p[K.CAP_VALHALLA] ?: 100,
                openRouteService = if (migratedCaps && (p[K.CAP_ORS] == null || p[K.CAP_ORS] == 250)) 2_000 else p[K.CAP_ORS] ?: 2_000,
                osrm = p[K.CAP_OSRM] ?: 100,
                graphHopper = if (migratedCaps && (p[K.CAP_GRAPHHOPPER] == null || p[K.CAP_GRAPHHOPPER] == 400)) 500 else p[K.CAP_GRAPHHOPPER] ?: 500,
                google = if (migratedCaps && (p[K.CAP_GOOGLE] == null || p[K.CAP_GOOGLE] == 100)) 5_000 else p[K.CAP_GOOGLE] ?: 5_000,
                here = if (migratedCaps && (p[K.CAP_HERE] == null || p[K.CAP_HERE] == 100)) 1_000 else p[K.CAP_HERE] ?: 1_000,
                tomTom = if (migratedCaps && (p[K.CAP_TOMTOM] == null || p[K.CAP_TOMTOM] == 100)) 2_500 else p[K.CAP_TOMTOM] ?: 2_500
            ),
            providerLimitPeriods = ProviderLimitPeriods(),
    providerTimeoutSeconds = ProviderTimeouts(
        valhalla = (p[K.TIMEOUT_VALHALLA] ?: 18).coerceIn(1, 300),
        openRouteService = (p[K.TIMEOUT_ORS] ?: 18).coerceIn(1, 300),
        osrm = (p[K.TIMEOUT_OSRM] ?: 14).coerceIn(1, 300),
        graphHopper = (p[K.TIMEOUT_GRAPHHOPPER] ?: 18).coerceIn(1, 300),
        google = (p[K.TIMEOUT_GOOGLE] ?: 22).coerceIn(1, 300),
        here = (p[K.TIMEOUT_HERE] ?: 18).coerceIn(1, 300),
        tomTom = (p[K.TIMEOUT_TOMTOM] ?: 16).coerceIn(1, 300)
    ),
            fallbackProviderIds = (p[K.FALLBACK_PROVIDERS] ?: RoutingProvider.OSRM.id)
                .split(",")
                .map { it.trim() }
                .filter { id -> RoutingProvider.entries.any { it.id == id } }
                .distinct()
        )
    }

    suspend fun update(s: AppSettings, previous: AppSettings? = null) = context.dataStore.edit { p ->
        p.applyChangedValues(encode(s), previous?.let(::encode))
        p.remove(K.LEGACY_NOMINATIM)
    }

    private fun encode(s: AppSettings): Preferences = mutablePreferencesOf().also { p ->
        p[K.HOME_NAME] = s.homeName.trim().ifBlank { "Standard" }.take(80)
        p[K.HOME] = s.homeAddress
        p[K.PLACES] = s.savedPlaces
        p[K.CALENDAR_START_LOCATIONS] = s.calendarStartLocations
        p[K.EXCLUSION_RULES] = s.exclusionRules
        p[K.SHARE_POPUP] = s.sharePopupEnabled
        p[K.BUFFER] = s.bufferMinutes.coerceIn(0, 180)
        p[K.DYNAMIC_BUFFER] = s.dynamicBufferEnabled
        p[K.DYNAMIC_BUFFER_LEVEL] = s.dynamicBufferLevel.id
        p[K.REMINDER] = s.reminderLeadMinutes.coerceIn(0, 180)
        p[K.AUTO] = s.automaticEnabled
        p[K.HOUR] = s.autoHour.coerceIn(0, 23)
        p[K.MINUTE] = s.autoMinute.coerceIn(0, 59)
        p[K.ICS] = s.outputIcs
        p[K.PARKING] = s.showParking
        p[K.PARKING_RESULT_LIMIT] = s.parkingResultLimit.coerceIn(1, 50)
        p[K.PARKING_MAX_DISTANCE] = s.parkingMaxDistanceMeters.coerceIn(100, 10_000)
        p[K.PARKING_FREE_ONLY] = s.parkingFreeOnly
        p[K.CHARGING] = s.showChargingStations
        p[K.CHARGING_RESULT_LIMIT] = s.chargingResultLimit.coerceIn(1, 50)
        p[K.CHARGING_CONNECTOR] = s.chargingConnectors.firstOrNull()?.id ?: ChargingConnectorPreference.ANY.id
        p[K.CHARGING_CONNECTORS] = s.chargingConnectors.filterNot { it == ChargingConnectorPreference.ANY }.map { it.id }.toSet()
        p[K.CHARGING_MAX_DISTANCE] = s.chargingMaxDistanceMeters.coerceIn(100, 10_000)
        p[K.CHARGING_SPEED] = s.chargingSpeedPreference.id
        p[K.CHARGING_OPERATOR] = s.chargingPreferredOperator.trim().take(80)
        p[K.CHARGING_OTHER_OPERATORS] = s.chargingShowOtherOperators
        p[K.CHARGING_AUTOBAHN] = s.chargingUseAutobahn
        p[K.CHARGING_BNETZA] = s.chargingUseBNetzA
        p[K.CHARGING_NAVIGATE] = s.chargingNavigateViaStation
        p[K.TARGET] = s.targetCalendarId
        p[K.SOURCES] = s.sourceCalendarIds
        p[K.EVENT_TITLE] = s.calendarEventTitle.trim().take(120)
        p[K.ROUTING] = s.routingProvider.id
        p[K.SERVICE_LIST_CONFIGURED] = s.routingServicesConfigured
        p[K.OSRM] = sanitizeHttpsBaseUrl(s.osrmBaseUrl, "https://router.project-osrm.org")
        p[K.VALHALLA] = sanitizeHttpsBaseUrl(s.valhallaBaseUrl, "https://valhalla1.openstreetmap.de")
        p[K.PHOTON] = sanitizeHttpsBaseUrl(s.photonBaseUrl, "https://photon.komoot.io")
        p[K.PHOTON_ENDPOINTS] = s.photonOrder().mapNotNull(de.drivetime.notifier.network.HttpsEndpoint::normalize).distinct().take(8).joinToString("\n")
        val overpassEndpoints = sanitizeHttpsEndpointList(s.overpassEndpoints.ifEmpty { listOf(s.overpassBaseUrl) })
        p[K.OVERPASS] = overpassEndpoints.first()
        p[K.OVERPASS_ENDPOINTS] = overpassEndpoints.joinToString("\n")
        p[K.OVERPASS_SPLIT] = s.overpassSplitRequests
        p[K.NETWORK_DEBUG_VISIBLE] = s.networkDebugVisible
        p[K.LANGUAGE] = s.language.id
        p[K.APPEARANCE] = s.appearance.id
        p[K.PALETTE] = s.palette.id
        p[K.CAP_VALHALLA] = sanitizeCap(s.providerCaps.valhalla)
        p[K.CAP_ORS] = sanitizeCap(s.providerCaps.openRouteService)
        p[K.CAP_GOOGLE] = sanitizeCap(s.providerCaps.google)
        p[K.CAP_HERE] = sanitizeCap(s.providerCaps.here)
        p[K.CAP_GRAPHHOPPER] = sanitizeCap(s.providerCaps.graphHopper)
        p[K.CAP_OSRM] = sanitizeCap(s.providerCaps.osrm)
        p[K.CAP_TOMTOM] = sanitizeCap(s.providerCaps.tomTom)
        p[K.PERIOD_VALHALLA] = LimitPeriod.DAILY.id
        p[K.PERIOD_ORS] = LimitPeriod.DAILY.id
        p[K.PERIOD_GOOGLE] = LimitPeriod.DAILY.id
        p[K.PERIOD_HERE] = LimitPeriod.DAILY.id
        p[K.PERIOD_GRAPHHOPPER] = LimitPeriod.DAILY.id
        p[K.PERIOD_OSRM] = LimitPeriod.DAILY.id
        p[K.PERIOD_TOMTOM] = LimitPeriod.DAILY.id
        p[K.TIMEOUT_VALHALLA] = sanitizeTimeout(s.providerTimeoutSeconds.valhalla)
        p[K.TIMEOUT_ORS] = sanitizeTimeout(s.providerTimeoutSeconds.openRouteService)
        p[K.TIMEOUT_GOOGLE] = sanitizeTimeout(s.providerTimeoutSeconds.google)
        p[K.TIMEOUT_HERE] = sanitizeTimeout(s.providerTimeoutSeconds.here)
        p[K.TIMEOUT_GRAPHHOPPER] = sanitizeTimeout(s.providerTimeoutSeconds.graphHopper)
        p[K.TIMEOUT_OSRM] = sanitizeTimeout(s.providerTimeoutSeconds.osrm)
        p[K.TIMEOUT_TOMTOM] = sanitizeTimeout(s.providerTimeoutSeconds.tomTom)
        p[K.CAP_DEFAULTS_VERSION] = 2
        p[K.FALLBACK_PROVIDERS] = s.fallbackProviderIds
            .filter { id -> RoutingProvider.entries.any { it.id == id } }
            .distinct()
            .joinToString(",")
        p.remove(K.LEGACY_NOMINATIM)
    }

    private fun sanitizeCap(value: Int) = value.coerceIn(1, 1_000_000)
    private fun sanitizeTimeout(value: Int) = value.coerceIn(1, 300)

    private fun sanitizeHttpsBaseUrl(value: String, fallback: String): String {
        return de.drivetime.notifier.network.HttpsEndpoint.normalize(value) ?: fallback
    }

    private fun sanitizeHttpsEndpointList(values: List<String>): List<String> = values
        .mapNotNull(de.drivetime.notifier.network.HttpsEndpoint::normalize)
        .distinct()
        .take(8)
        .ifEmpty { listOf("https://overpass-api.de/api/interpreter") }
}
