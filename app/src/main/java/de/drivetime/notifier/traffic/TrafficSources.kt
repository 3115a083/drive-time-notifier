package de.drivetime.notifier.traffic

import androidx.compose.foundation.layout.*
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
import de.drivetime.notifier.routing.RequestBudgetStore
import de.drivetime.notifier.security.SecureApiKeyStore
import de.drivetime.notifier.ui.*
import kotlinx.coroutines.*

internal data class Source(val name:String,val score:String,val cost:String,val url:String="",val key:RoutingProvider?=null)
internal object TrafficProviderRegistry {
    val sources=listOf(
        Source("Autobahn GmbH / INRIX","Live 65","DE · Autobahn · 0 €","https://autobahn.api.bund.dev/"),
        Source("TomTom","ETA 90 · Live 95","20 000 Routing / 2 500 Incidents · / month","https://docs.tomtom.com/pricing",RoutingProvider.TOMTOM),
        Source("HERE","ETA 90 · Live 95","Base / contract","https://www.here.com/get-started/pricing",RoutingProvider.HERE),
        Source("Google Maps","ETA 90 · Congestion 65","Pro 5 000 / month · 10 USD / 1000","https://developers.google.com/maps/billing-and-pricing/pricing",RoutingProvider.GOOGLE),
        Source("TomTom Traffic Stats","P80–95 · 95","Evaluation / contract","https://docs.tomtom.com/traffic-stats/"),
        Source("Mobilithek","Live 70*","DATEX II · / feed","https://mobilithek.info/")
    )
}

@Composable
internal fun TrafficSources(l:AppLanguage) {
    val context=LocalContext.current
    val opts=remember {TrafficOptions(context)}
    val p=opts.prefs
    val scope=rememberCoroutineScope()
    var tick by remember {mutableIntStateOf(0)}
    var show by rememberSaveable {mutableStateOf(false)}
    var selected by rememberSaveable {mutableIntStateOf(-1)}
    fun t(en:String,de:String)=tr(l,en,de)
    fun save(key:String,value:Boolean) {
        TrafficServer.invalidate()
        p.edit().putBoolean(key,value).apply()
        tick++
        if(key!="forecast")scope.launch {TrafficScheduler.configure(context)}
    }
    val products=remember(tick){p.getString("products","").orEmpty()}
    Text(t("Forecast and live checks are independent.","Prognose und Live-Prüfung sind unabhängig."),style=MaterialTheme.typography.bodySmall)
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text(t("Additional forecast","Zusätzliche Verkehrsprognose"),Modifier.weight(1f))
        Switch(opts.forecast,{save("forecast",it)})
    }
    val count=listOf(opts.live,opts.motorway).count {it}
    OutlinedButton(onClick={show=true}) {
        Text(t("Sources","Quellen")+" · Live $count · "+t("Backups","Ersatzquellen")+" "+maxOf(0,count-1))
    }
    if(!show)return
    val handler=LocalUriHandler.current
    val sources=TrafficProviderRegistry.sources
    AlertDialog(onDismissRequest={show=false},confirmButton={TextButton(onClick={show=false}){Text(t("Close","Schließen"))}},
        title={Text(t("Traffic sources","Verkehrsquellen"))},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(t("Feature scope (provisional). Accuracy not measured. Missing: N/A.",
                "Funktionsumfang (vorläufig). Genauigkeit nicht gemessen. Fehlend: n. v."))
            Text(t("Only enable a trusted, licensed server. Route coordinates and times from OSRM/Valhalla will be sent for enabled checks.",
                "Nur vertrauenswürdige, lizenzierte Server aktivieren. Aktive Prüfungen senden Routenpunkte und Zeiten von OSRM/Valhalla."))
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={selected=99},modifier=Modifier.weight(1f)){Text(t("Own server","Eigener Server")+" · "+products.ifBlank {"?"})}
                Switch(opts.enabled,{save("server",it)},enabled=products.isNotEmpty())
            }
            TextButton(onClick={save("serverFirst",!opts.first)}) {Text(if(opts.first)"1. Server   2. Autobahn" else "1. Autobahn   2. Server")}
            sources.forEachIndexed {index,s->
                HorizontalDivider()
                Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={selected=index},modifier=Modifier.weight(1f)){Text(s.name+" · "+s.score)}
                    Switch(index==0 && opts.motorway,{save("motorway",it)},enabled=index==0)
                }
                Text(s.cost+" · "+if(index==0)t("No key","Kein Schlüssel") else t("New use locked","Neue Nutzung gesperrt"),style=MaterialTheme.typography.bodySmall)
            }
        }
    })
    if(selected<0)return
    val source=sources.getOrNull(selected)
    AlertDialog(onDismissRequest={selected=-1},confirmButton={TextButton(onClick={selected=-1}){Text(t("Done","Fertig"))}},
        title={Text(source?.name?:"HTTPS · v1")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(source==null)ServerEditor(l,opts){tick++;scope.launch {TrafficScheduler.configure(context)}}
                else {
                    Text(source.score+" · "+source.cost+" · 14.12.2026")
                    Text(t("Check contract and attribution before use. Routing settings remain separate.","Vertrag und Quellenangaben vor Nutzung prüfen. Routing bleibt separat konfiguriert."))
                    source.key?.let {provider->
                        val key=remember(provider){!SecureApiKeyStore(context).read(provider).isNullOrBlank()}
                        Text(if(key)t("Key from routing","Schlüssel aus Routing übernommen") else t("Key missing in routing","Schlüssel im Routing fehlt"))
                    }
                    TextButton(onClick={runCatching {handler.openUri(source.url)}}){Text(t("Terms and pricing","Tarif und Bedingungen"))}
                }
            }
        })
}

@Composable
private fun ServerEditor(l:AppLanguage,opts:TrafficOptions,change:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val address=rememberTextDraft(opts.url.orEmpty())
    val base=ProviderPolicy.endpoint(address.text)
    var revision by remember {mutableIntStateOf(0)}
    var result by remember {mutableStateOf("")}
    var pending by remember {mutableStateOf(false)}
    val prefs=opts.prefs
    fun edit(){revision++;result=""}
    OutlinedTextField(address.text,{address.edit(it);edit()},label={Text("HTTPS URL")},isError=base==null,singleLine=true)
    val used=RequestBudgetStore(context).used("traffic_server",LimitPeriod.DAILY)
    NumberDraftField(opts.cap,tr(l,"Local daily limit","Lokales Tageslimit")+" ($used)",1,1000000){
        prefs.edit().putInt("cap",it).apply()
    }
    if(base!=null) {
        key(base) {EndpointAuthEditor(base,l){edit();if(base==opts.url){prefs.edit().putBoolean("server",false).apply();change()}}}
        Button(enabled=!pending,onClick={
            val token=revision
            pending=true
            scope.launch {
                try {
                    val caps=TrafficServer(context,base).test {revision==token}
                    if(token==revision){
                        result=caps.products.joinToString()+" · "+caps.sources.values.joinToString()
                        prefs.edit().putString("url",base).putBoolean("server",false).putString("products",caps.products.joinToString()).apply()
                        change()
                    }
                }catch(e:CancellationException){throw e}
                catch(_:Exception){if(token==revision)result=tr(l,"Test failed","Test fehlgeschlagen")+" · HTTP "+prefs.getInt("http",0)}
                finally {pending=false}
            }
        }) {Text(tr(l,"Test and save (2 calls, disables source)","Testen und speichern (2 Anfragen, deaktiviert Quelle)"))}
    }
    Text(result)
}

@Composable
internal fun ForecastSummary(route:RouteEstimate,l:AppLanguage,personal:Int) {
    if(!route.forecastRequested)return
    val f=route.forecast
    val unknown=tr(l,"unknown","unbekannt")
    val name=RoutingProvider.entries.firstOrNull {it.id==route.providerId}?.displayName
    Text((if(route.providerId=="google")"Google Maps" else name?:"?")+" · "+(f?.source?:tr(l,"No extra forecast","Keine Zusatzprognose")))
    if(f?.freeFlow!=null || route.providerId in listOf("tomtom","here","google"))
        Text(tr(l,"Included difference","Enthaltene Zeitdifferenz")+" "+route.trafficDelaySeconds+" s")
    Text(tr(l,"Personal buffer","Persönlicher Puffer")+" $personal min · "+tr(l,"Extension","Verlängerung")+" "+
        (route.relativeExtensionPercent?.let {"$it%"}?:unknown))
    Text(tr(l,"Historical risk ≥5 min","Historisches Risiko ab 5 min")+" · "+(f?.risk?.let {"$it%"}?:unknown))
    if(f!=null) {
        Text("n = "+(f.samples?:unknown)+" · "+tr(l,"Coverage","Abdeckung")+" "+f.coverage.toInt()+"% · "+java.time.Instant.ofEpochMilli(f.generated))
        if(f.unstable || f.quantiles.values.any {it-route.durationSeconds>10800})
            Text(tr(l,"Check time window and reserve","Zeitfenster und Reserve prüfen"),color=MaterialTheme.colorScheme.error)
    }
}
