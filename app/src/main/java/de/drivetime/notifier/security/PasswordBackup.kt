package de.drivetime.notifier.security

import de.drivetime.notifier.data.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class BackupImportResult(
    val settings: AppSettings,
    val apiKeys: Map<RoutingProvider, String>
)

object PasswordBackup {
    private val MAGIC = byteArrayOf(0x44, 0x54, 0x4E, 0x42, 0x01) // DTNB + v1
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val MAX_BACKUP_BYTES = 4 * 1024 * 1024

    fun export(
        output: OutputStream,
        settings: AppSettings,
        keyStore: SecureApiKeyStore,
        password: CharArray
    ) {
        require(password.size >= 8) { "Password must contain at least 8 characters." }

        val root = JSONObject()
            .put("formatVersion", 1)
            .put("settings", settingsToJson(settings))
            .put("apiKeys", JSONObject().apply {
                RoutingProvider.entries.forEach { provider ->
                    keyStore.read(provider)?.takeIf { it.isNotBlank() }?.let { put(provider.id, it) }
                }
            })

        val plain = root.toString().toByteArray(Charsets.UTF_8)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain)

        output.buffered().use { out ->
            out.write(MAGIC)
            out.write(salt)
            out.write(iv)
            out.write(encrypted)
            out.flush()
        }
        password.fill('\u0000')
    }

    fun hasValidHeader(input: InputStream): Boolean {
        val header = ByteArray(MAGIC.size)
        var offset = 0
        while (offset < header.size) {
            val read = input.read(header, offset, header.size - offset)
            if (read <= 0) return false
            offset += read
        }
        return header.contentEquals(MAGIC)
    }

    fun import(input: InputStream, password: CharArray): BackupImportResult {
        require(password.size >= 8) { "Password must contain at least 8 characters." }
        val bytes = input.buffered().use { readLimited(it) }
        require(bytes.size > MAGIC.size + 16 + 12 + 16) { "Backup file is incomplete." }
        require(bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "Not a Drive Time Notifier backup." }

        var offset = MAGIC.size
        val salt = bytes.copyOfRange(offset, offset + 16).also { offset += 16 }
        val iv = bytes.copyOfRange(offset, offset + 12).also { offset += 12 }
        val encrypted = bytes.copyOfRange(offset, bytes.size)

        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val plain = try {
            cipher.doFinal(encrypted)
        } catch (_: Exception) {
            throw IllegalArgumentException("Wrong password or damaged backup file.")
        } finally {
            password.fill('\u0000')
        }

        val root = JSONObject(String(plain, Charsets.UTF_8))
        require(root.optInt("formatVersion", -1) == 1) { "Unsupported backup version." }
        val settings = settingsFromJson(root.getJSONObject("settings"))
        val keys = buildMap {
            val json = root.optJSONObject("apiKeys") ?: JSONObject()
            RoutingProvider.entries.forEach { provider ->
                json.optString(provider.id).takeIf { it.isNotBlank() }?.let { put(provider, it) }
            }
        }
        plain.fill(0)
        return BackupImportResult(settings, keys)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(bytes, "AES").also { bytes.fill(0) }
    }

    private fun settingsToJson(s: AppSettings) = JSONObject().apply {
        put("homeName", s.homeName)
        put("homeAddress", s.homeAddress)
        put("savedPlaces", JSONArray(s.savedPlaces.toList()))
        put("calendarStartLocations", JSONArray(s.calendarStartLocations.toList()))
        put("exclusionRules", JSONArray(s.exclusionRules.toList()))
        put("bufferMinutes", s.bufferMinutes)
        put("shareOverlayEnabled", s.sharePopupEnabled)
        put("dynamicBufferEnabled", s.dynamicBufferEnabled)
        put("dynamicBufferLevel", s.dynamicBufferLevel.id)
        put("reminderLeadMinutes", s.reminderLeadMinutes)
        put("automaticEnabled", s.automaticEnabled)
        put("autoHour", s.autoHour)
        put("autoMinute", s.autoMinute)
        put("outputIcs", s.outputIcs)
        put("showParking", s.showParking)
        put("parkingResultLimit", s.parkingResultLimit)
        put("parkingMaxDistanceMeters", s.parkingMaxDistanceMeters)
        put("parkingFreeOnly", s.parkingFreeOnly)
        put("showChargingStations", s.showChargingStations)
        put("chargingResultLimit", s.chargingResultLimit)
        put("chargingConnector", s.chargingConnector.id)
        put("chargingConnectors", JSONArray(s.chargingConnectors.map { it.id }))
        put("chargingMaxDistanceMeters", s.chargingMaxDistanceMeters)
        put("chargingSpeedPreference", s.chargingSpeedPreference.id)
        put("chargingPreferredOperator", s.chargingPreferredOperator)
        put("chargingShowOtherOperators", s.chargingShowOtherOperators)
        put("chargingUseAutobahn", s.chargingUseAutobahn)
        put("chargingUseBNetzA", s.chargingUseBNetzA)
        put("chargingNavigateViaStation", s.chargingNavigateViaStation)
        put("targetCalendarId", s.targetCalendarId)
        put("sourceCalendarIds", JSONArray(s.sourceCalendarIds.toList()))
        put("calendarEventTitle", s.calendarEventTitle)
        put("routingProvider", s.routingProvider.id)
        put("osrmBaseUrl", s.osrmBaseUrl)
        put("valhallaBaseUrl", s.valhallaBaseUrl)
        put("photonBaseUrl", s.photonBaseUrl)
        put("photonEndpoints", JSONArray(s.photonEndpoints))
        put("routingServicesConfigured", s.routingServicesConfigured)
        put("overpassBaseUrl", s.overpassBaseUrl)
        put("overpassEndpoints", JSONArray(s.overpassEndpoints))
        put("overpassSplitRequests", s.overpassSplitRequests)
        put("language", s.language.id)
        put("appearance", s.appearance.id)
        put("palette", s.palette.id)
        put("fallbackProviderIds", JSONArray(s.fallbackProviderIds))
        put("providerCaps", JSONObject().apply {
            RoutingProvider.entries.forEach { put(it.id, s.providerCaps.forProvider(it)) }
        })
        put("providerPeriods", JSONObject().apply {
            RoutingProvider.entries.forEach { put(it.id, s.providerLimitPeriods.forProvider(it).id) }
        })
        put("providerTimeouts", JSONObject().apply {
            RoutingProvider.entries.forEach { put(it.id, s.providerTimeoutSeconds.forProvider(it)) }
        })
    }

    private fun settingsFromJson(j: JSONObject): AppSettings {
        val defaults = AppSettings()
        val capsJson = j.optJSONObject("providerCaps") ?: JSONObject()
        val periodsJson = j.optJSONObject("providerPeriods") ?: JSONObject()
        val timeoutsJson = j.optJSONObject("providerTimeouts") ?: JSONObject()
        var caps = defaults.providerCaps
        var periods = defaults.providerLimitPeriods
        var timeouts = defaults.providerTimeoutSeconds
        RoutingProvider.entries.forEach { provider ->
            caps = caps.withProvider(provider, capsJson.optInt(provider.id, caps.forProvider(provider)))
            periods = periods.withProvider(
                provider,
                LimitPeriod.fromId(periodsJson.optString(provider.id, periods.forProvider(provider).id))
            )
            timeouts = timeouts.withProvider(
                provider,
                timeoutsJson.optInt(provider.id, timeouts.forProvider(provider)).coerceIn(1, 300)
            )
        }
        return AppSettings(
            homeName = j.optString("homeName", defaults.homeName),
            homeAddress = j.optString("homeAddress", defaults.homeAddress),
            savedPlaces = j.stringSet("savedPlaces"),
            calendarStartLocations = j.stringSet("calendarStartLocations"),
            exclusionRules = j.stringSet("exclusionRules"),
            bufferMinutes = j.optInt("bufferMinutes", defaults.bufferMinutes),
            sharePopupEnabled = j.optBoolean("shareOverlayEnabled", defaults.sharePopupEnabled),
            dynamicBufferEnabled = j.optBoolean("dynamicBufferEnabled", defaults.dynamicBufferEnabled),
            dynamicBufferLevel = DynamicBufferLevel.fromId(j.optString("dynamicBufferLevel", defaults.dynamicBufferLevel.id)),
            reminderLeadMinutes = j.optInt("reminderLeadMinutes", defaults.reminderLeadMinutes),
            automaticEnabled = j.optBoolean("automaticEnabled", defaults.automaticEnabled),
            autoHour = j.optInt("autoHour", defaults.autoHour),
            autoMinute = j.optInt("autoMinute", defaults.autoMinute),
            outputIcs = j.optBoolean("outputIcs", defaults.outputIcs),
            showParking = j.optBoolean("showParking", defaults.showParking),
            parkingResultLimit = j.optInt("parkingResultLimit", defaults.parkingResultLimit).coerceIn(1, 50),
            parkingMaxDistanceMeters = j.optInt("parkingMaxDistanceMeters", defaults.parkingMaxDistanceMeters).coerceIn(100, 10_000),
            parkingFreeOnly = j.optBoolean("parkingFreeOnly", defaults.parkingFreeOnly),
            showChargingStations = j.optBoolean("showChargingStations", defaults.showChargingStations),
            chargingResultLimit = j.optInt("chargingResultLimit", defaults.chargingResultLimit).coerceIn(1, 50),
            chargingConnector = ChargingConnectorPreference.fromId(j.optString("chargingConnector", defaults.chargingConnector.id)),
            chargingConnectors = if (j.has("chargingConnectors")) {
                j.stringList("chargingConnectors")
                    .map { ChargingConnectorPreference.fromId(it) }
                    .filterNot { it == ChargingConnectorPreference.ANY }
                    .toSet()
            } else {
                ChargingConnectorPreference.fromId(j.optString("chargingConnector", defaults.chargingConnector.id))
                    .takeUnless { it == ChargingConnectorPreference.ANY }
                    ?.let(::setOf)
                    .orEmpty()
            },
            chargingMaxDistanceMeters = j.optInt("chargingMaxDistanceMeters", defaults.chargingMaxDistanceMeters).coerceIn(100, 10_000),
            chargingSpeedPreference = ChargingSpeedPreference.fromId(j.optString("chargingSpeedPreference", defaults.chargingSpeedPreference.id)),
            chargingPreferredOperator = j.optString("chargingPreferredOperator", defaults.chargingPreferredOperator),
            chargingShowOtherOperators = j.optBoolean("chargingShowOtherOperators", defaults.chargingShowOtherOperators),
            chargingUseAutobahn = j.optBoolean("chargingUseAutobahn", defaults.chargingUseAutobahn),
            chargingUseBNetzA = j.optBoolean("chargingUseBNetzA", defaults.chargingUseBNetzA),
            chargingNavigateViaStation = j.optBoolean("chargingNavigateViaStation", defaults.chargingNavigateViaStation),
            targetCalendarId = j.optLong("targetCalendarId", defaults.targetCalendarId),
            sourceCalendarIds = j.stringSet("sourceCalendarIds"),
            calendarEventTitle = j.optString("calendarEventTitle", defaults.calendarEventTitle),
            routingProvider = RoutingProvider.fromId(j.optString("routingProvider", defaults.routingProvider.id)),
            osrmBaseUrl = j.optString("osrmBaseUrl", defaults.osrmBaseUrl),
            valhallaBaseUrl = j.optString("valhallaBaseUrl", defaults.valhallaBaseUrl),
            photonBaseUrl = j.optString("photonBaseUrl", defaults.photonBaseUrl),
            photonEndpoints = j.stringList("photonEndpoints"),
            routingServicesConfigured = j.optBoolean("routingServicesConfigured", false),
            overpassBaseUrl = j.optString("overpassBaseUrl", defaults.overpassBaseUrl),
            overpassEndpoints = if (j.has("overpassEndpoints")) {
                j.stringList("overpassEndpoints").filter { it.startsWith("https://") }.distinct()
                    .ifEmpty { defaults.overpassEndpoints }
            } else listOf(j.optString("overpassBaseUrl", defaults.overpassBaseUrl)),
            overpassSplitRequests = j.optBoolean("overpassSplitRequests", defaults.overpassSplitRequests),
            language = AppLanguage.fromId(j.optString("language", defaults.language.id)),
            appearance = AppAppearance.fromId(j.optString("appearance", defaults.appearance.id)),
            palette = ColorPalette.fromId(j.optString("palette", defaults.palette.id)),
            providerCaps = caps,
            providerLimitPeriods = periods,
            providerTimeoutSeconds = timeouts,
            fallbackProviderIds = j.stringList("fallbackProviderIds")
                .filter { id -> RoutingProvider.entries.any { it.id == id } }
                .distinct()
        )
    }

    private fun readLimited(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_BACKUP_BYTES) { "Backup file is too large." }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun JSONObject.stringSet(name: String): Set<String> =
        stringList(name).toSet()

    private fun JSONObject.stringList(name: String): List<String> {
        val array = optJSONArray(name) ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                array.optString(i).takeIf { it.isNotBlank() }?.let(::add)
            }
        }
    }
}
