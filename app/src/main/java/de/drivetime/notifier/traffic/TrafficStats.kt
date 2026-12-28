package de.drivetime.notifier.traffic

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.InputStream
import java.util.zip.GZIPInputStream

internal data class TravelDistribution(val name:String,val dates:String,val times:String,val seconds:List<Double>)

internal fun readDistributions(input:InputStream):List<TravelDistribution> {
    val source=input.buffered()
    source.mark(2)
    val compressed=source.read()==31 && source.read()==139
    source.reset()
    val stream=if(compressed)GZIPInputStream(source) else source
    val buffer=okio.Buffer()
    stream.use {
        val chunk=ByteArray(8192)
        while(true){
            val n=it.read(chunk)
            if(n<0)break
            require(buffer.size+n<=8388608)
            buffer.write(chunk,0,n)
        }
    }
    val data=JSONObject(buffer.readUtf8())
    fun names(key:String):Map<Int,String> {
        val list=data.getJSONArray(key)
        require(list.length() in 1..512)
        return (0 until list.length()).associate {
            val row=list.getJSONObject(it)
            row.getInt("@id") to row.getString("name").take(100)
        }
    }
    val dates=names("dateRanges")
    val times=names("timeSets")
    val routes=data.getJSONArray("routes")
    require(routes.length() in 1..100)
    return buildList {
        for(i in 0 until routes.length()) {
            val route=routes.getJSONObject(i)
            if(!route.optBoolean("fullTraversal"))continue
            val rows=route.getJSONArray("summaries")
            for(j in 0 until rows.length()) {
                val summary=rows.getJSONObject(j)
                val values=summary.optJSONArray("travelTimePercentiles")?:continue
                require(values.length()==19 && size<200)
                val seconds=List(19){values.getDouble(it).also {s->require(s in 0.0..604800.0)}}
                require(seconds.zipWithNext().all {it.first<=it.second})
                add(TravelDistribution(route.getString("routeName").take(100),dates.getValue(summary.getInt("dateRange")),
                    times.getValue(summary.getInt("timeSet")),seconds))
            }
        }
    }.also {require(it.isNotEmpty())}
}

@Composable
internal fun StatsImport(l:AppLanguage) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var rows by remember {mutableStateOf(emptyList<TravelDistribution>())}
    var failed by remember {mutableStateOf(false)}
    var pending by remember {mutableStateOf(false)}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null) {
            rows=emptyList()
            failed=false
            pending=true
            scope.launch {
                try {
                    rows=withContext(Dispatchers.IO){
                        requireNotNull(context.contentResolver.openInputStream(uri)).use {readDistributions(it)}
                    }
                }catch(e:CancellationException){throw e}
                catch(_:Exception){failed=true}
                finally{pending=false}
            }
        }
    }
    Text(tr(l,"Use only authorized full traversal reports. Temporary display, no upload or job creation.",
        "Nur berechtigte Berichte für vollständige Fahrten nutzen. Temporäre Anzeige ohne Upload oder Auftrag."))
    OutlinedButton(enabled=!pending,onClick={launcher.launch(arrayOf("*/*"))}){
        Text(tr(l,"Open report (JSON or GZIP)","Bericht öffnen (JSON oder GZIP)"))
    }
    if(failed)Text(tr(l,"Missing percentiles, incompatible file or over 8 MiB.","Perzentile fehlen, Datei inkompatibel oder größer als 8 MiB."))
    for(row in rows) {
        Text(row.name+" · "+row.dates+" · "+row.times)
        Text(listOf(50,80,85,90,95).joinToString(" · "){"P$it "+kotlin.math.ceil(row.seconds[it/5-1]/60).toInt()+" min"})
    }
}
