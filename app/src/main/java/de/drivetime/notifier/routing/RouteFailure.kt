package de.drivetime.notifier.routing

import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.ui.tr

class RouteFailure(val stage:String,cause:Exception):Exception("Routing stage: $stage",cause) {
    fun description(language:AppLanguage):String {
        val where=when(stage) {
            "origin"->tr(language,"Start address lookup failed.","Startadresse konnte nicht aufgelöst werden.")
            "destination"->tr(language,"Destination address lookup failed.","Zieladresse konnte nicht aufgelöst werden.")
            else->tr(language,"All selected routing services failed.","Alle gewählten Routendienste sind fehlgeschlagen.")
        }
        val reason=when {
            de.drivetime.notifier.debug.NetworkStageDiagnostics.isTimeout(this)->tr(language,"Network timeout.","Netzwerk-Zeitüberschreitung.")
            cause?.message.orEmpty().contains("Request cap reached")->tr(language,"Configured request limit reached.","Eingestelltes Anfragelimit erreicht.")
            cause?.message.orEmpty().contains("API key missing")->tr(language,"An API key is missing.","Ein API-Schlüssel fehlt.")
            cause?.message.orEmpty().contains("Address not found")->tr(language,"No address match. Check the calendar location.","Kein Adresstreffer. Prüfe den Kalenderort.")
            else->tr(language,"Check service status and network diagnostics.","Prüfe Dienstestatus und Netzwerkdiagnose.")
        }
        return "$where $reason"
    }
}
