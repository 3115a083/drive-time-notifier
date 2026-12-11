package de.drivetime.notifier.traffic

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.ui.NumberDraftField
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun stamp(t:Long)=Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))

@Composable
fun TrafficPreferences(language:AppLanguage) {
    val context=LocalContext.current
    val store=remember {TrafficStore(context)}
    val state by store.flow.collectAsState(initial=TrafficState())
    val scope=rememberCoroutineScope()
    var failure by remember {mutableStateOf(false)}
    var permissionTick by remember {mutableIntStateOf(0)}
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {permissionTick++}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {permissionTick++}
    fun save(enabled:Boolean?=null,lead:Int?=null,threshold:Int?=null) {
        scope.launch {
            try {TrafficScheduler.configure(context,enabled,lead,threshold);failure=false}
            catch(e:CancellationException){throw e}catch(_:Exception){failure=true}
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(tr(language,"Check motorways before departure","Autobahnen vor Abfahrt prüfen"),Modifier.weight(1f))
            Switch(checked=state.enabled,enabled=state.ready&&!state.error,onCheckedChange={
                save(enabled=it)
                if(it&&Build.VERSION.SDK_INT>=33)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            })
        }
        Text(tr(language,"Off by default. New route calculations save motorway sections locally and schedule one Android background check. No background location. Route geometry is sent to your configured Overpass service to identify motorways; Autobahn queries use road numbers only.",
            "Standardmäßig aus. Neue Routenberechnungen speichern Autobahnabschnitte lokal und planen eine Android-Hintergrundprüfung. Keine Hintergrundortung. Zur Abschnittserkennung geht die Routengeometrie an den eingestellten Overpass-Dienst; die Autobahn-Abfrage nutzt nur Autobahnnummern."),style=MaterialTheme.typography.bodySmall)
        if(state.ready&&!state.error) {
            NumberDraftField(state.leadMinutes,tr(language,"Check before departure (minutes)","Prüfung vor Abfahrt (Minuten)"),1,1440) {save(lead=it)}
            NumberDraftField(state.thresholdMinutes,tr(language,"Warn above possible lateness (minutes)","Warnschwelle für mögliche Verspätung (Minuten)"),1,180) {save(threshold=it)}
        }
        Text(tr(language,"Default: 60 minutes before departure, 10 minutes possible lateness beyond the buffer. Closures and congestion without a reliable duration produce a risk warning. Android power saving or missing internet can delay the check. Current reports are not a forecast.",
            "Vorgabe: 60 Minuten vor Abfahrt, 10 Minuten mögliche Verspätung über den Puffer hinaus. Sperrungen und Staus ohne zuverlässige Dauer ergeben eine Risikowarnung. Android-Energiesparen oder fehlendes Internet können die Prüfung verzögern. Aktuelle Meldungen sind keine Prognose."),style=MaterialTheme.typography.bodySmall)
        if(state.enabled&&!remember(permissionTick) {TrafficNotifications.allowed(context)}) {
            Text(tr(language,"Notifications are disabled. Enable them to receive warnings.","Benachrichtigungen sind gesperrt. Aktiviere sie, um Warnungen zu erhalten."),color=MaterialTheme.colorScheme.error)
            TextButton(onClick={context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))}) {
                Text(tr(language,"Notification settings","Benachrichtigungseinstellungen"))
            }
        }
        if(state.error||failure)Text(tr(language,"Traffic settings could not be loaded or saved.","Stau-Einstellungen konnten nicht geladen oder gespeichert werden."),color=MaterialTheme.colorScheme.error)
    }
}

@Composable
fun TrafficBell(language:AppLanguage,openInitially:Boolean=false) {
    val context=LocalContext.current
    val store=remember {TrafficStore(context)}
    val state by store.flow.collectAsState(initial=TrafficState())
    var open by rememberSaveable {mutableStateOf(openInitially)}
    if(state.enabled)IconButton(onClick={open=true}) {Icon(Icons.Outlined.Notifications,tr(language,"Monitored journeys","Fahrten mit Stauprüfung"))}
    if(open)TrafficDialog(language,state,onDismiss={open=false})
}

@Composable
private fun TrafficDialog(language:AppLanguage,state:TrafficState,onDismiss:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var deletion by remember {mutableStateOf<String?>(null)}
    var error by remember {mutableStateOf(false)}
    fun change(id:String,enabled:Boolean?=null,delete:Boolean=false) {
        scope.launch {
            try {TrafficScheduler.change(context,id,enabled,delete);error=false}
            catch(e:CancellationException){throw e}catch(_:Exception){error=true}
        }
    }
    Dialog(onDismissRequest=onDismiss,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Text(tr(language,"Monitored journeys","Fahrten mit Stauprüfung"),style=MaterialTheme.typography.titleLarge)
                Text(tr(language,"Turning a journey off cancels its check and warning. Delete removes its saved route. History and calendar entries remain separate.",
                    "Ausschalten stoppt Prüfung und Warnung der Fahrt. Löschen entfernt deren gespeicherte Route. Historie und Kalendereinträge bleiben unabhängig."))
                if(!state.enabled)Text(tr(language,"Global traffic checking is off.","Die Stauprüfung ist global ausgeschaltet."))
                if(state.error||error)Text(tr(language,"Traffic data unavailable.","Stauprüfungen nicht verfügbar."),color=MaterialTheme.colorScheme.error)
                if(state.drives.isEmpty())Text(tr(language,"No journeys yet. Calculate a future route with this feature enabled.","Noch keine Fahrten. Berechne bei aktivierter Funktion eine zukünftige Route."))
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    items(state.drives,key={it.id}) {d->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("${d.origin} → ${d.destination}",style=MaterialTheme.typography.titleSmall)
                                Text(tr(language,"Departure: ","Abfahrt: ")+stamp(d.departure))
                                Text(tr(language,"Check: ","Prüfung: ")+stamp(d.departure-state.leadMinutes*60000L))
                                Text(d.sections.map {it.road}.distinct().joinToString(", "))
                                val status=when(d.status) {
                                    "no_motorways"->tr(language,"No matched German motorway sections.","Keine passenden deutschen Autobahnabschnitte erkannt.")
                                    "scheduled"->tr(language,"Scheduled by Android.","Von Android eingeplant.")
                                    "checked"->tr(language,"No significant matching warning reported. This does not guarantee a clear route.","Keine erhebliche passende Warnung gemeldet. Dies garantiert keine freie Strecke.")
                                    "warning"->d.detail
                                    "partial","partial_retry"->d.detail+if(d.status=="partial_retry")tr(language," Retry scheduled."," Erneute Prüfung eingeplant.") else ""
                                    "failed","failed_retry"->when(d.detail) {
                                        "geometry"->tr(language,"No usable route geometry. Recalculate route.","Keine nutzbare Streckengeometrie. Bitte Fahrt neu berechnen.")
                                        "reports"->tr(language,"Traffic report check incomplete.","Verkehrsmeldungen unvollständig geprüft.")
                                        else->tr(language,"Motorway lookup incomplete.","Autobahnabschnitte nicht vollständig ermittelt.")
                                    }+if(d.status=="failed_retry")tr(language," Retry scheduled."," Erneuter Versuch eingeplant.") else ""
                                    else->tr(language,"Identifying motorway sections…","Autobahnabschnitte werden ermittelt…")
                                }
                                Text(status)
                                if(d.status in setOf("failed","failed_retry","partial","partial_retry","no_motorways") &&
                                    d.detail!="geometry" && state.enabled && d.enabled && d.departure>System.currentTimeMillis()) {
                                    TextButton(onClick={scope.launch {
                                        try {TrafficScheduler.retry(context,d.id,d.revision)} catch(e:CancellationException){throw e}catch(_:Exception){error=true}
                                    }}) {Text(if(d.prepared && d.sections.isNotEmpty())tr(language,"Retry traffic check","Stauprüfung wiederholen")
                                        else tr(language,"Retry motorway search","Abschnittssuche wiederholen"))}
                                }
                                if(d.checkedAt>0)Text(tr(language,"Checked: ","Geprüft: ")+stamp(d.checkedAt))
                                if((d.status=="warning" || (d.status.startsWith("partial") && TrafficPolicy.combine(d.reports.values.flatten()).significant(d.baselineMinutes,d.bufferMinutes,state.thresholdMinutes)))&&!d.notified)Text(tr(language,"Notification could not be delivered. Check permissions.","Benachrichtigung konnte nicht zugestellt werden. Berechtigungen prüfen."))
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text(tr(language,"Check and notify","Prüfen und benachrichtigen"),Modifier.weight(1f))
                                    Switch(checked=d.enabled,onCheckedChange={change(d.id,it)},enabled=state.enabled&&d.departure>System.currentTimeMillis())
                                    IconButton(onClick={deletion=d.id}) {Icon(Icons.Outlined.Delete,tr(language,"Delete journey","Fahrt löschen"))}
                                }
                            }
                        }
                    }
                }
                TextButton(onClick=onDismiss) {Text(tr(language,"Close","Schließen"))}
            }
        }
    }
    deletion?.let {id->AlertDialog(onDismissRequest={deletion=null},title={Text(tr(language,"Delete monitoring?","Stauprüfung löschen?"))},
        confirmButton={TextButton(onClick={change(id,delete=true);deletion=null}) {Text(tr(language,"Delete","Löschen"))}},
        dismissButton={TextButton(onClick={deletion=null}) {Text(tr(language,"Cancel","Abbrechen"))}})}
}
