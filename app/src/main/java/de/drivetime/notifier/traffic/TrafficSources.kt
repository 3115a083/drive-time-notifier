package de.drivetime.notifier.traffic

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import de.drivetime.notifier.data.*
import de.drivetime.notifier.model.RouteEstimate
import de.drivetime.notifier.routing.*
import de.drivetime.notifier.security.SecureApiKeyStore
import de.drivetime.notifier.ui.*
import kotlinx.coroutines.*

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import de.drivetime.notifier.network.*
import kotlinx.coroutines.flow.first

internal data class Source(val name:String,val score:String,val description:String,val url:String,val key:RoutingProvider?)

@Composable
internal fun TrafficSources(l:AppLanguage) {
    val context=LocalContext.current
    val opts=remember {TrafficOptions(context)}
    val p=opts.prefs
    val scope=rememberCoroutineScope()
    var tick by remember {mutableIntStateOf(0)}
    var show by rememberSaveable {mutableStateOf(false)}
    fun t(en:String,de:String)=tr(l,en,de)
    fun save(key:String,value:Boolean) {
        TrafficServer.invalidate()
        p.edit().putBoolean(key,value).apply()
        tick++
        if(key!="forecast" && key!="scenario")scope.launch {TrafficScheduler.configure(context)}
    }
    val products=remember(tick){p.getString("products","").orEmpty()}
    Text(t("Forecast and live checks are independent.","Prognose und Live-Prüfung sind unabhängig."),style=MaterialTheme.typography.bodySmall)
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(t("Include expected delay when planning","Erwartete Verzögerung bei der Planung einrechnen"),Modifier.weight(1f))
        Switch(opts.forecast,{save("forecast",it)})
    }
    Text(t("Reuse the traffic ETA when available. Otherwise the first working forecast can replace the route. No double counting.",
        "Vorhandene Verkehrsprognose nutzen. Sonst kann der erste verfügbare Prognosedienst die Route neu berechnen. Verzögerungen zählen nur einmal."),style=MaterialTheme.typography.bodySmall)
    val count=opts.incidents.size+if(opts.motorway)1 else 0
    val eta=etaSources.count {opts.selected(it)}+if(opts.enabled && "forecast" in products)1 else 0
    OutlinedButton(onClick={show=true}) {
        Text(t("Sources","Quellen")+" · "+t("Events","Ereignisse")+" $count · ETA $eta · "+t("Event backups","Ereignis-Ersatzquellen")+" "+maxOf(0,opts.incidents.size-1))
    }
    if(!show)return
    val handler=LocalUriHandler.current
    val sources=mapOf(
        "tomtom" to Source("TomTom","9/10",t("Traffic forecasts, jams, accidents, roadworks and closures with delays.","Verkehrsprognosen, Staus, Unfälle, Baustellen und Sperrungen mit Zeitverlust."),"https://docs.tomtom.com/pricing",RoutingProvider.TOMTOM),
        "here" to Source("HERE","9/10",t("Traffic forecasts and current events along the route, including non-motorway roads.","Verkehrsprognosen und aktuelle Ereignisse entlang der Route, auch abseits der Autobahn."),"https://www.here.com/get-started/pricing",RoutingProvider.HERE),
        "google" to Source("Google Routes","6/10",t("Traffic-aware travel times and congestion segments; no detailed incident causes.","Verkehrsabhängige Fahrtzeiten und Stauabschnitte; keine detaillierten Ereignisursachen."),"https://developers.google.com/maps/billing-and-pricing/pricing",RoutingProvider.GOOGLE),
        "motorway" to Source("Autobahn GmbH","6/10",t("Current jams, roadworks and closures on German motorways.","Aktuelle Staus, Baustellen und Sperrungen auf deutschen Autobahnen."),"https://autobahn.api.bund.dev/",null),
        "mobilithek" to Source("Mobilithek","7/10",t("Official traffic reports; coverage and detail depend on the feed.","Amtliche Verkehrsmeldungen; Abdeckung und Datentiefe hängen vom Feed ab."),"https://mobilithek.info/offers/648516815296524288",null),
        "stats" to Source("TomTom Traffic Stats","9/10",t("Historical travel-time distributions and percentiles; no live alerts.","Historische Fahrtzeitverteilungen und Perzentile; keine Live-Warnungen."),"https://docs.tomtom.com/traffic-stats/",RoutingProvider.TOMTOM),
        "server" to Source(t("Own server","Eigener Server"),"–/10",t("Custom forecasts and incidents through a configurable HTTPS API.","Eigene Prognosen und Verkehrsmeldungen über eine konfigurierbare HTTPS-API."),"https://github.com/3115a083/drive-time-notifier/blob/feature/autobahn-alerts-v141/docs/TRAFFIC_SERVER_API.md",null)
    )
    val keys=remember {SecureApiKeyStore(context)}
    fun missing(id:String)=sources.getValue(id).key?.let {keys.read(it).isNullOrBlank()}?:false
    fun product(id:String)=when(id){"google"->"routes";"stats"->"status";"server"->"v1";else->"incidents"}
    fun monitor(id:String)="traffic:$id:"+product(id)
    fun fingerprint(id:String)=if(id=="server")EndpointSecurity.fingerprint(opts.url.orEmpty())
        else digest(monitor(id)+"|"+sources.getValue(id).key?.let {keys.read(it)}+"|"+(if(id=="stats")p.getString("job","") else ""))
    val health=remember {InterfaceHealthStore(context)}
    val order=remember(tick){opts.order}
    val categories=listOf(t("All","Alle"),t("Live traffic","Live-Verkehr"),t("Forecasts","Prognosen"),
        t("Roadworks","Baustellen"),t("Federal states","Bundesländer"),t("History","Historie"),t("Planned","Geplant"))
    var category by rememberSaveable {mutableIntStateOf(0)}
    val filtered=order.filter {id->when(category){
        1->id in setOf("here","tomtom","server","google","motorway")
        2->id in etaSources || id=="server"
        3->id in setOf("motorway","here","tomtom","server")
        4->false
        5->id=="stats"
        6->id=="mobilithek"
        else->true
    }}
    AlertDialog(onDismissRequest={show=false},confirmButton={TextButton(onClick={show=false}){Text(t("Close","Schließen"))}},
        title={Text(t("Traffic sources","Verkehrsquellen"))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(t("Estimated data scope. Accuracy not measured.","Geschätzter Datenumfang. Genauigkeit nicht gemessen."))
            Text(t("Enable only with product rights. Checks may cost money and share route data. Recalculation uses your addresses.",
                "Nur mit Produktberechtigung aktivieren. Prüfungen können kosten und Routendaten senden. Neuberechnung nutzt deine Adressen."))
            Text(t("Use one forecast at a time. TomTom and HERE provide details, Google supplies a travel time fallback. Regional works supplement the result.",
                "Eine Prognose pro Fahrt. TomTom und HERE liefern Ereignisse, Google ersatzweise Fahrtdauer. Regionale Baustellen ergänzen das Ergebnis."),style=MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                categories.forEachIndexed {i,label->FilterChip(selected=i==category,onClick={category=i},label={Text(label)})}
            }
            if(category in listOf(0,3,4)){
                Card {Column(Modifier.padding(12.dp)) {
                    Text("Baden-Württemberg · MobiData BW",style=MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Text(t("Supplementary roadworks and closures","Ergänzende Baustellen und Sperrungen"),Modifier.weight(1f))
                        Switch(opts.selected("bw"),{save("bw",it)})
                    }
                    Text(t("Regional feed, matched locally. No key. Requires live monitoring.","Regionaler Feed, lokal geprüft. Ohne Schlüssel. Benötigt Live-Streckenprüfung."),style=MaterialTheme.typography.bodySmall)
                    TextButton(onClick={handler.openUri("https://mobidata-bw.de/dataset/baustelleninformationen-baden-wurttemberg")}){
                        Text("MobiData BW · DL-DE BY 2.0")
                    }
                    var checking by remember {mutableStateOf(false)}
                    var report by remember {mutableStateOf("")}
                    TextButton(enabled=!checking,onClick={
                        checking=true
                        scope.launch {
                            try {
                                val now=System.currentTimeMillis()
                                RegionalWorks.load(now,now+3600000,l,true)
                                report=t("Reachable","Erreichbar")
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){report=failure(l,e)}
                            finally{checking=false}
                        }
                    }){Text(t("Test feed (1 call)","Feed testen (1 Anfrage)"))}
                    if(report.isNotEmpty())Text(report)
                }}
            }
            if(category==6)Text(t("Future option for road warnings and, if transit is added, public transport disruptions. Subscription approval required.",
                "Künftig für Straßenwarnungen und bei einer ÖPNV-Erweiterung auch für Störungsmeldungen. Freigabe je Angebot erforderlich."))
            OrderedServiceList(filtered,l,{sources.getValue(it).name},{newOrder->
                val replacements=newOrder.iterator()
                val merged=order.map {if(it in filtered)replacements.next() else it}
                p.edit().putString("order",merged.joinToString(",")).apply()
                tick++
                scope.launch {TrafficScheduler.configure(context)}
            },removable=false,badge={id->
                when(id) {
                    "motorway","mobilithek","server"->Icon(when(id){
                        "motorway"->Icons.Outlined.AddRoad
                        "server"->Icons.Outlined.Dns
                        else->Icons.Outlined.Storage
                    },sources.getValue(id).name,Modifier.size(28.dp))
                    else->ServiceImage(if(id=="stats")"tomtom" else id)
                }
            },summary={id->
                val s=sources.getValue(id)
                Text(s.description,style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(s.score,Modifier.weight(1f))
                    if(s.key!=null) {
                        Icon(Icons.Outlined.Payments,t("Possible charges","Kosten möglich"),Modifier.size(20.dp))
                        Icon(Icons.Outlined.Key,t("Routing key","Routing-Schlüssel"),Modifier.size(20.dp))
                    }
                    ServiceHealth(monitor(id),fingerprint(id),missing(id),l)
                }
                when(id) {
                    "mobilithek"->Text(t("Planned · requires an approved subscription","Geplant · freigegebenes Abo erforderlich"))
                    "stats"->Text(t("Report status and local files","Status und lokale Berichte"))
                    else->Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(when {
                            missing(id)->t("Routing key missing","Routing-Schlüssel fehlt")
                            id=="server" && products.isBlank()->t("Configure and test","Einrichten und testen")
                            s.key!=null->t("Product authorized, enable","Produkt berechtigt, aktivieren")
                            else->t("Enable","Aktivieren")
                        },Modifier.weight(1f))
                        Switch(opts.selected(id),{save(id,it)},enabled=opts.selected(id) || !missing(id))
                    }
                }
            }) {id->
                val s=sources.getValue(id)
                val revision by ServiceMonitor.changes.collectAsState()
                val status=remember(id,revision,fingerprint(id)){
                    if(ServiceMonitor.read(monitor(id),fingerprint(id))!=null)health.read(monitor(id),fingerprint(id)) else null
                }
                status?.let {Text(it.message+" · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.checkedAt)))}
                TextButton(onClick={runCatching {handler.openUri(s.url)}}){Text(if(id=="server")"API v1" else t("Terms and pricing","Tarif und Bedingungen"))}
                if(id=="google"){
                    Text(t("Optional additional calls can incur charges.","Optionale Zusatzanfragen können Kosten verursachen."))
                    for((option,label) in listOf(
                        "intensity" to t("Also request congestion with incident reports","Verkehrsintensität zusätzlich zu Ereignissen abfragen"),
                        "scenario" to t("Additional pessimistic scenario for Google estimates","Pessimistisches Zusatzszenario bei Google-Prognose")
                    ))Row(verticalAlignment=Alignment.CenterVertically){
                        Text(label,Modifier.weight(1f))
                        Switch(opts.selected(option),{save(option,it)},enabled=opts.selected("google"))
                    }
                }
                if(id=="server"){
                    Text(t("Your own operating costs may apply.","Eigene Betriebskosten möglich."))
                    ServerEditor(l,opts){tick++;scope.launch {TrafficScheduler.configure(context)}}
                } else if(id!="mobilithek") {
                    var pending by remember {mutableStateOf(false)}
                    var message by remember {mutableStateOf("")}
                    val localScope=rememberCoroutineScope()
                    val job=rememberTextDraft(p.getString("job","").orEmpty())
                    if(id=="stats")StatsImport(l)
                    if(id=="stats")OutlinedTextField(job.text,enabled=!pending,onValueChange={job.edit(it);message="";if(it.isEmpty() || it.matches(Regex("[a-zA-Z0-9_-]{1,128}"))){p.edit().putString("job",it).apply();tick++}},
                        label={Text("Traffic Stats Job ID")},singleLine=true)
                    if(id=="tomtom" || id=="here")Text(t(
                        "Automatic checks may make multiple routing and incident requests per trip. The tariff may charge per request.",
                        "Automatische Prüfungen können je Fahrt mehrere Routing- und Ereignisanfragen auslösen. Je nach Tarif kostet jede Anfrage."))
                    if(s.key!=null)Text(t("Shared key and limit in Routing. Test confirms product access for this request only.",
                        "Gemeinsamer Schlüssel und Limit unter Routing. Test prüft Produktzugriff nur für diese Anfrage."))
                    Text(when(id){
                        "stats"->t("1 status call, no new job. Confirm free access first.","1 Statusanfrage, kein neuer Auftrag. Kostenlosen Zugriff vorher prüfen.")
                        "motorway"->t("1 call for A1","1 Anfrage für die A1")
                        else->t("1 potentially billable test in Berlin.","1 eventuell kostenpflichtiger Test in Berlin.")
                    })
                    Button(enabled=!pending && !missing(id) && (id!="stats" || job.text.matches(Regex("[a-zA-Z0-9_-]{1,128}"))),onClick={
                        pending=true
                        val fp=fingerprint(id)
                        val start=System.currentTimeMillis()
                        message=t("Checking","Prüfung läuft")
                        localScope.launch {
                            try {
                                if(id=="motorway")AutobahnClient().warnings("A1")
                                else TrafficProducts.query(context,SettingsStore(context).flow.first(),id,testRoad,job.text){fp==fingerprint(id)}
                                if(fp==fingerprint(id)){
                                    health.save(monitor(id),fp,InterfaceCheckResult(InterfaceCheckState.VALID,t("Reachable","Erreichbar"),start))
                                    ServiceMonitor.record(monitor(id),fp,true,System.currentTimeMillis()-start,start)
                                    message=t("Reachable. Empty results do not prove clear roads.","Erreichbar. Leere Ergebnisse belegen keine freie Fahrt.")
                                }
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){if(fp==fingerprint(id)){
                                health.save(monitor(id),fp,InterfaceCheckResult(InterfaceCheckState.INVALID,failure(l,e),start))
                                ServiceMonitor.record(monitor(id),fp,false,System.currentTimeMillis()-start,start)
                                message=failure(l,e)
                            }}finally{pending=false}
                        }
                    }){Text(t("Test this service","Diesen Dienst testen"))}
                    Text(message)
                }
            }
        }
    })
}

@Composable
private fun ServerEditor(l:AppLanguage,opts:TrafficOptions,change:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val address=rememberTextDraft(opts.url.orEmpty())
    val base=ProviderPolicy.endpoint(address.text)?.takeUnless {it.trimEnd('/').endsWith("/v1")}
    var revision by remember {mutableIntStateOf(0)}
    var result by remember {mutableStateOf("")}
    var pending by remember {mutableStateOf(false)}
    val prefs=opts.prefs
    fun t(en:String,de:String)=tr(l,en,de)
    fun edit(){revision++;result=""}
    Text(t("HTTPS base URL without /v1 or query","HTTPS-Basisadresse ohne /v1 oder Suchparameter"))
    OutlinedTextField(address.text,{address.edit(it);edit()},label={Text("HTTPS URL")},isError=base==null,singleLine=true)
    val used=RequestBudgetStore(context).used("traffic_server",LimitPeriod.DAILY)
    NumberDraftField(opts.cap,t("Local daily limit","Lokales Tageslimit")+" ($used)",1,1000000){
        prefs.edit().putInt("cap",it).apply()
        edit()
    }
    val holder=androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    if(base==null)Text(t("Enter a valid address to assign headers.","Gültige Adresse zum Zuordnen der Header eingeben."))
    else holder.SaveableStateProvider(digest(base)) {
        val headers=rememberSaveable(saver=HeaderEditorState.Saver) {
            HeaderEditorState(EndpointSecurity.headers(base).orEmpty().map {HeaderDraft(name=it.name,value=it.value,saved=it)})
        }
        Text(t("Optional headers for ","Optionale Header für ")+base)
        HeaderFields(headers,l,::edit)
        val valid=headers.persistable()?.takeIf {headers.rows.all {row->EndpointHeaderPolicy.valid(row.name,row.value)}}
        val unreadable=EndpointSecurity.configured(base) && EndpointSecurity.headers(base)==null
        if(unreadable)Text(t("Unreadable credentials. Replace before saving.","Zugangsdaten unlesbar. Vor dem Speichern ersetzen."))
        val canSave=valid!=null && (!unreadable || valid.isNotEmpty())
        fun save() {
            check(canSave)
            val modified=EndpointSecurity.headers(base).orEmpty()!=valid || unreadable
            if(modified || base!=opts.url){
                prefs.edit().remove("products").remove("attribution").remove("verified").putString("url",base).apply()
                TrafficServer.invalidate()
                ServiceMonitor.invalidate("traffic:server:v1")
                if(modified)EndpointSecurity.saveHeaders(base,requireNotNull(valid))
                headers.committed()
                change()
            }
        }
        OutlinedButton(enabled=canSave && !pending,onClick={
            save()
            result=t("Saved locally","Lokal gespeichert")
        }) {Text(t("Save","Speichern"))}
        Text(t("2–4 calls. Health, capabilities and declared products on a public Berlin example.",
            "2–4 Anfragen. Status, Fähigkeiten und angegebene Produkte mit Berliner Beispielstrecke."))
        Button(enabled=canSave && !pending,onClick={
            save()
            val token=revision
            val fp=EndpointSecurity.fingerprint(base)
            fun current()=revision==token && opts.url==base && EndpointSecurity.fingerprint(base)==fp
            pending=true
            val start=System.currentTimeMillis()
            scope.launch {
                try {
                    val caps=TrafficServer(context,base).test {current()}
                    if(current()){
                        prefs.edit().putString("products",caps.products.joinToString()).putString("verified",fp)
                            .putString("attribution",caps.sources.values.joinToString()).apply()
                        result=t("Reachable","Erreichbar")
                        InterfaceHealthStore(context).save("traffic:server:v1",fp,InterfaceCheckResult(InterfaceCheckState.VALID,result,start))
                        ServiceMonitor.record("traffic:server:v1",fp,true,System.currentTimeMillis()-start,start)
                        change()
                    }
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(current()){
                    result=failure(l,e)
                    InterfaceHealthStore(context).save("traffic:server:v1",fp,InterfaceCheckResult(InterfaceCheckState.INVALID,result,start))
                    ServiceMonitor.record("traffic:server:v1",fp,false,System.currentTimeMillis()-start,start)
                }}
                finally {pending=false}
            }
        }) {Text(if(pending)t("Checking","Prüfung läuft") else t("Save and test","Speichern und testen"))}
    }
    Text(t("Saved address","Gespeicherte Adresse")+" · "+(opts.url?:"–"))
    Text(prefs.getString("products","").orEmpty().ifBlank {t("Test required before automatic use","Vor automatischer Nutzung testen")})
    Text(prefs.getString("attribution","").orEmpty())
    Text(result)
}

private fun failure(l:AppLanguage,e:Exception)=when {
    e is TrafficLimit || e is TrafficHttpFailure && e.status==429->tr(l,"Limit reached","Limit erreicht")
    e is TrafficHttpFailure && e.status in listOf(401,403)->tr(l,"Access denied","Zugang verweigert")
    e is TrafficHttpFailure->"HTTP "+e.status
    e is java.io.IOException->tr(l,"Network error","Netzwerkfehler")
    else->tr(l,"Incompatible response or settings","Antwort oder Einstellungen inkompatibel")
}

@Composable
internal fun ForecastSummary(route:RouteEstimate,l:AppLanguage) {
    if(!route.forecastRequested)return
    val f=route.forecast
    val unknown=tr(l,"unknown","unbekannt")
    val name=RoutingProvider.entries.firstOrNull {it.id==route.providerId}?.displayName
    val provider=if(route.providerId=="google")"Google Maps" else name?:"?"
    Text(when {
        f!=null->provider+" · "+f.source
        route.extraTrafficProvider!=null->provider
        else->provider+" · "+tr(l,"No traffic forecast available","Keine Verkehrsprognose verfügbar")
    })
    route.extraTrafficProvider?.let {id->
        if(id!=route.providerId)Text(tr(l,"Recalculated from addresses","Aus Adressen neu berechnet"))
        route.pessimisticSeconds?.let {Text(tr(l,"Google Maps · Pessimistic scenario","Google Maps · Pessimistisches Szenario")+" "+((it+59)/60)+" min")}

        route.typicalSeconds?.let {Text(tr(l,"Historical duration","Historische Fahrtdauer")+" "+((it+59)/60)+" min")}
    }
    route.relativeExtensionPercent?.let { Text(tr(l,"Extension","Verlängerung")+" $it%") }
    f?.risk?.let { Text(tr(l,"Historical risk ≥5 min","Historisches Risiko ab 5 min")+" · $it%") }
    if(f!=null) {
        Text("n = "+(f.samples?:unknown)+" · "+tr(l,"Coverage","Abdeckung")+" "+f.coverage.toInt()+"% · "+java.time.Instant.ofEpochMilli(f.generated))
        if(f.unstable || f.quantiles.values.any {it-route.durationSeconds>10800})
            Text(tr(l,"Check time window and reserve","Zeitfenster und Reserve prüfen"),color=MaterialTheme.colorScheme.error)
    }
}
