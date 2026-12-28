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
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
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
        TrafficSources(language)
        HorizontalDivider()
        Text(tr(language,"Weather · Germany","Wetter · Deutschland"),style=MaterialTheme.typography.titleSmall)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(tr(language,"Weather notifications","Wetterwarnungen"),Modifier.weight(1f))
            Switch(checked=state.weather,enabled=state.ready&&!state.error,onCheckedChange={value->
                scope.launch {
                    try {WeatherJobs.configure(context,value);failure=false}
                    catch(e:CancellationException){throw e}
                    catch(_:Exception){failure=true}
                }
                if(value && Build.VERSION.SDK_INT>=33)permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            })
        }
        Text(tr(language,"DWD warnings for frost, ice, snow and heavy rain. Route and time matching on device. No fixed extra minutes.",
            "DWD-Warnungen vor Frost, Glätte, Schnee und starkem Regen. Strecke und Zeit werden lokal geprüft. Kein pauschaler Zeitzuschlag."),style=MaterialTheme.typography.bodySmall)
        var testing by remember {mutableStateOf(false)}
        var weatherCheck by remember {mutableStateOf("")}
        TextButton(enabled=!testing,onClick={
            testing=true
            scope.launch {
                try {
                    DwdWarnings.load(force=true)
                    weatherCheck=tr(language,"DWD feed accessible","DWD-Feed erreichbar")
                }catch(e:CancellationException){throw e}
                catch(_:Exception){weatherCheck=tr(language,"DWD check failed","DWD-Prüfung fehlgeschlagen")}
                finally{testing=false}
            }
        }){Text(tr(language,"Test DWD (1 request)","DWD testen (1 Anfrage)"))}
        if(weatherCheck.isNotBlank())Text(weatherCheck)
        Text("DWD · © GeoBasis-DE / BKG 2021 "+tr(language,"(modified data)","(Daten modifiziert)"),style=MaterialTheme.typography.labelSmall)
        HorizontalDivider()
        Text(tr(language,"Traffic notifications","Verkehrsmeldungen"),style=MaterialTheme.typography.titleSmall)
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(tr(language,"Live route monitoring before departure","Live-Streckenprüfung vor Abfahrt"),Modifier.weight(1f))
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
        var testResult by remember { mutableStateOf("") }
        for(weather in listOf(false,true)) {
            if(if(weather) state.weather else state.enabled) {
                OutlinedButton(onClick={
                    testResult=when(TrafficNotifications.test(context,language,weather)){
                        Delivery.POSTED -> tr(language,"Test sent to Android.","Test an Android übergeben.")
                        Delivery.BLOCKED -> tr(language,"Channel blocked in Android.","Kanal in Android gesperrt.")
                        Delivery.FAILED -> tr(language,"Could not send test.","Test konnte nicht gesendet werden.")
                    }
                }) { Text(if(weather) tr(language,"Test weather notification","Wetterbenachrichtigung testen")
                    else tr(language,"Test traffic notification","Verkehrsbenachrichtigung testen")) }
            }
        }
        if(testResult.isNotEmpty())Text(testResult,style=MaterialTheme.typography.bodyMedium)
        if((state.enabled&&!remember(permissionTick) {TrafficNotifications.allowed(context)}) || (state.weather&&!remember(permissionTick){TrafficNotifications.allowed(context,WeatherJobs.channel)})) {
            Text(tr(language,"Notifications are disabled. Enable them to receive warnings.","Benachrichtigungen sind gesperrt. Aktiviere sie, um Warnungen zu erhalten."),color=MaterialTheme.colorScheme.error)
            TextButton(onClick={context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))}) {
                Text(tr(language,"Notification settings","Benachrichtigungseinstellungen"))
            }
        }
        if(state.error||failure)Text(tr(language,"Traffic settings could not be loaded or saved.","Stau-Einstellungen konnten nicht geladen oder gespeichert werden."),color=MaterialTheme.colorScheme.error)
    }
}

@Composable
fun TrafficBell(language:AppLanguage,openInitially:Boolean=false,initialDrive:String?=null) {
    val context=LocalContext.current
    val store=remember {TrafficStore(context)}
    val state by store.flow.collectAsState(initial=TrafficState())
    var open by rememberSaveable {mutableStateOf(openInitially)}
    var target by rememberSaveable {mutableStateOf(initialDrive)}
    val scope=rememberCoroutineScope()
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        scope.launch {
            try { TrafficScheduler.recoverDelivery(context.applicationContext) }
            catch(e:CancellationException){throw e}
            catch(e:Exception){de.drivetime.notifier.automation.AutomationRunLog.add(context,"traffic","recovery-failed",e.javaClass.simpleName)}
        }
    }
    LaunchedEffect(state.drives,state.ready){
        if(!state.ready||state.drives.isEmpty())return@LaunchedEffect
        val now=System.currentTimeMillis()
        if(state.drives.none {!it.enabled || it.departure<=now})
            kotlinx.coroutines.delay((state.drives.minOf {it.departure}-now).coerceAtLeast(1))
        TrafficScheduler.prune(context,System.currentTimeMillis())
    }
    if(state.enabled || state.weather)IconButton(onClick={target=null;open=true}) {Icon(Icons.Outlined.Notifications,tr(language,"Monitored journeys","Überwachte Fahrten"))}
    if(open)TrafficDialog(language,state,target,{target=it},{open=false;target=null})
}

private fun checkTime(d:WatchedDrive,s:TrafficState)=d.departure-(d.leadOverride?:s.leadMinutes)*60000L
internal fun monitorLabel(d:WatchedDrive,l:AppLanguage):String = when {
    d.needsDeliveryRecovery() -> tr(l,"Warning not sent","Warnung nicht gesendet")
    d.status=="checked" && d.checkedAt>0 -> tr(l,"No significant delay","Keine erhebliche Verzögerung")
    d.notified -> tr(l,"Warning sent to Android","Warnung an Android übergeben")
    d.status=="no_source" -> tr(l,"No applicable source","Keine passende Quelle")
    d.status=="no_motorways" -> tr(l,"No motorway found","Keine Autobahn erkannt")
    d.status.startsWith("failed") || d.status.startsWith("partial") -> tr(l,"Check incomplete","Prüfung unvollständig")
    else -> tr(l,"Check pending","Prüfung ausstehend")
}

private fun stageText(d:WatchedDrive,l:AppLanguage):String = when(d.status) {
    "no_source"->monitorLabel(d,l)
    "blocked"->tr(l,"Traffic notifications blocked in Android.","Verkehrsbenachrichtigungen in Android gesperrt.")+"\n"+d.detail
    "delivery_failed"->monitorLabel(d,l)+"\n"+d.detail
    "checked"->d.detail+tr(l,"Checked: no significant matching report.","Geprüft: keine erhebliche passende Meldung.")
    "warning","partial","partial_retry"->d.detail
    "failed","failed_retry"->when(d.detail){
        "geometry"->tr(l,"No usable route geometry. Recalculate this journey.","Keine nutzbare Streckengeometrie. Fahrt neu berechnen.")
        "reports"->tr(l,"Traffic check incomplete.","Verkehrsprüfung unvollständig.")
        else->tr(l,"Some sections remain unidentified.","Weitere Teilstücke noch ungeklärt.")
    }
    "no_motorways"->tr(l,"No motorway sections identified.","Keine Autobahnabschnitte erkannt.")
    "scheduled"->tr(l,"Traffic check scheduled.","Verkehrsprüfung eingeplant.")
    else->tr(l,"Identifying sections.","Abschnittssuche läuft.")
}
@Composable
private fun TrafficDialog(language:AppLanguage,state:TrafficState,selected:String?,select:(String?)->Unit,onDismiss:()->Unit) {
    val context=LocalContext.current;val scope=rememberCoroutineScope()
    var deletion by remember {mutableStateOf<String?>(null)}
    var error by remember {mutableStateOf(false)}
    fun perform(block:suspend ()->Unit){scope.launch {try {block();error=false}catch(e:CancellationException){throw e}catch(_:Exception){error=true}}}
    val drives=state.drives.filter {it.enabled && it.departure>System.currentTimeMillis()}.sortedWith(compareBy({checkTime(it,state)},{it.departure},{it.id}))
    val detail=drives.find {it.id==selected}
    @Composable fun badge(d:WatchedDrive){
        val retry=d.status in setOf("failed","partial","delivery_failed","blocked") || d.needsDeliveryRecovery()
        val icon=when {
            retry -> Icons.Outlined.Cancel
            d.notified -> Icons.Outlined.WarningAmber
            d.status=="checked" && d.checkedAt>0 -> Icons.Outlined.CheckCircle
            else -> Icons.Outlined.Schedule
        }
        if(retry) {
            val label=if(d.prepared || d.needsDeliveryRecovery())tr(language,"Retry traffic check","Stauprüfung wiederholen")
                else tr(language,"Retry motorway search","Abschnittssuche wiederholen")
            IconButton(onClick={perform {TrafficScheduler.retry(context,d.id,d.revision)}}){
                Icon(icon,label,tint=MaterialTheme.colorScheme.error)
            }
        } else Icon(icon,null,tint=MaterialTheme.colorScheme.primary)
    }
    Dialog(onDismissRequest={if(detail!=null)select(null) else onDismiss()},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(horizontal=16.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if(detail==null)tr(language,"Monitored journeys","Überwachte Fahrten") else
                        tr(language,"Journey details","Fahrtdetails"),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    IconButton(onClick=onDismiss){Icon(Icons.Outlined.Close,tr(language,"Close","Schließen"))}
                }
                if(error||state.error)Text(tr(language,"Could not load or save changes.","Änderung oder Laden fehlgeschlagen."))
                if(detail==null) {
                    if(drives.isEmpty())Text(tr(language,"No upcoming monitored journeys.","Keine bevorstehenden überwachten Fahrten."))
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)){
                        items(drives,key={it.id}) {d->
                            de.drivetime.notifier.ui.JourneyRow(
                                "${shortAddress(d.origin)} → ${shortAddress(d.destination)}",
                                tr(language,"Departure ","Abfahrt ")+stamp(d.departure),
                                tr(language,"Delete journey","Fahrt löschen"),
                                { select(d.id) }, { deletion=d.id }, { if(state.enabled) badge(d) }) {
                                if(state.enabled) Text(monitorLabel(d,language),style=MaterialTheme.typography.labelLarge)
                                if(state.weather) Text(when(d.weatherStatus){
                                    ""->tr(language,"Weather pending","Wetterprüfung ausstehend")
                                    "clear"->tr(language,"No weather warning","Keine Wetterwarnung")
                                    "failed"->tr(language,"Weather check failed","Wetterprüfung fehlgeschlagen")
                                    "blocked","delivery_failed"->tr(language,"Weather warning not sent","Wetterwarnung nicht gesendet")
                                    else->tr(language,"Weather warning","Wetterwarnung")
                                },style=MaterialTheme.typography.labelLarge)
                                Text(tr(language,"Check ","Prüfung ")+stamp(checkTime(d,state)),style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                } else key(detail.id) {
                    val d=detail
                    val g=journeyGeometry(d)
                    LazyColumn(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        item {TextButton(onClick={select(null)}) {Text(tr(language,"All journeys","Alle Fahrten"))}}
                        item {Text("${d.origin} → ${d.destination}",style=MaterialTheme.typography.titleMedium)
                            Text(tr(language,"Departure: ","Abfahrt: ")+stamp(d.departure))}
                        item {if(g!=null)JourneyMap(g,language) else LinearProgressIndicator()}
                        if(state.weather)item {
                            val label=when(d.weatherStatus){
                                ""->tr(language,"Scheduled","Geplant")
                                "blocked","delivery_failed"->tr(language,"Warning not sent. Check Android notification settings.","Warnung nicht gesendet. Android-Benachrichtigungen prüfen.")
                                "failed"->tr(language,"Check failed","Prüfung fehlgeschlagen")
                                "clear"->tr(language,"No matching warning","Keine passende Warnung")
                                else->WeatherHazard.entries.filter {it.name in d.weatherStatus.split(",")}.joinToString {tr(language,it.en,it.de)}
                            }
                            Text(tr(language,"Weather","Wetter")+" · DWD · "+label)
                        }
                        if(state.enabled)item {Row(verticalAlignment=Alignment.CenterVertically){badge(d);Text(stageText(d,language))}}
                        if(d.status=="blocked" || d.weatherStatus=="blocked")item {
                            OutlinedButton(onClick={
                                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
                            }) { Text(tr(language,"Notification settings","Benachrichtigungseinstellungen")) }
                        }
                        item {Text(tr(language,"Planned check: ","Geplante Prüfung: ")+stamp(checkTime(d,state)))
                            if(d.checkedAt>0) Text(tr(language,"Last checked: ","Zuletzt geprüft: ")+stamp(d.checkedAt))
                            NumberDraftField(d.leadOverride?:state.leadMinutes,tr(language,"Minutes before departure","Minuten vor Abfahrt"),1,1440,d.id){v->perform {TrafficScheduler.setLead(context,d.id,v)}}}
                        if(state.enabled)item {Text(tr(language,"Known motorway sections in travel order","Erkannte Autobahnabschnitte in Fahrtrichtung"),style=MaterialTheme.typography.titleSmall)
                            if(!d.prepared)Text(tr(language,"Additional sections may still be missing.","Weitere Teilstücke können noch fehlen."))}
                        if(state.enabled)items(g?.runs.orEmpty()) {run->
                            val a=run.points.first();val b=run.points.last()
                            val bearing=(Math.toDegrees(kotlin.math.atan2(b.x-a.x,b.y-a.y))+360)%360
                            val dirs=if(language==AppLanguage.GERMAN)listOf("N","NO","O","SO","S","SW","W","NW") else listOf("N","NE","E","SE","S","SW","W","NW")
                            val extent=if(run.startKm!=null && run.endKm!=null) " · km %.1f → %.1f".format(run.startKm,run.endKm) else ""
                            Text("●  ${run.road} · ${dirs[((bearing+22.5)/45).toInt()%8]}$extent",color=Color(colorFor(run.road)))
                        }
                        if(g?.runs?.isNotEmpty()==true)item {Text(tr(language,"Distances from journey start.","Kilometer ab Fahrtbeginn."),style=MaterialTheme.typography.bodySmall)}
                    }
                }
            }
        }
    }
    deletion?.let {id->AlertDialog(onDismissRequest={deletion=null},title={Text(tr(language,"Delete monitoring?","Stauprüfung löschen?"))},
        confirmButton={TextButton(onClick={perform {TrafficScheduler.change(context,id,delete=true)};deletion=null}) {Text(tr(language,"Delete","Löschen"))}},
        dismissButton={TextButton(onClick={deletion=null}) {Text(tr(language,"Cancel","Abbrechen"))}})}
}
