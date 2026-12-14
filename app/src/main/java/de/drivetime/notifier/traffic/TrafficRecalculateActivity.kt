package de.drivetime.notifier.traffic

import android.app.AlertDialog
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import de.drivetime.notifier.MainActivity
import de.drivetime.notifier.data.SettingsStore
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Only our immutable notification PendingIntent can invoke this non-exported entry point. */
class TrafficRecalculateActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            try {
                val state=TrafficStore(this@TrafficRecalculateActivity).flow.first()
                val preview=intent.getStringExtra("drive")==TEST_DRIVE
                val drive=if(preview) WatchedDrive(TEST_DRIVE,origin=intent.getStringExtra("test_origin").orEmpty(),destination=intent.getStringExtra("test_destination").orEmpty(),arrival=intent.getLongExtra("test_arrival",0),departure=0,bufferMinutes=0,baselineMinutes=0,polyline="") else state.drives.firstOrNull {it.id==intent.getStringExtra("drive")&&it.revision==intent.getStringExtra("revision")}
                val settings=SettingsStore(this@TrafficRecalculateActivity).flow.first()
                if(drive==null||(!preview&&!state.enabled)||!drive.enabled||drive.arrival<=System.currentTimeMillis()) {
                    Toast.makeText(this@TrafficRecalculateActivity,tr(settings.language,"This journey is no longer active.","Diese Fahrt ist nicht mehr aktiv."),Toast.LENGTH_LONG).show()
                    finish();return@launch
                }
                val date=Instant.ofEpochMilli(drive.arrival).atZone(ZoneId.systemDefault())
                if(settings.routingProvider.trafficAware) {
                    val token=TrafficRecalculationGate.issue()
                    startActivity(Intent(this@TrafficRecalculateActivity,MainActivity::class.java)
                        .putExtra("traffic_recalculation_token",token)
                        .putExtra("share_buffer_minutes",drive.bufferMinutes)
                        .putExtra("origin",drive.origin).putExtra("destination",drive.destination)
                        .putExtra("datetime",date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))))
                    finish()
                } else {
                    val arrival=date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                    val text=tr(settings.language,
                        "${drive.origin} → ${drive.destination}\nDesired arrival: $arrival\n\nGoogle Maps does not accept arrival times through its documented app link. Select ‘Arrive by’ in Maps and enter this time. Start and destination will be transferred.",
                        "${drive.origin} → ${drive.destination}\nGewünschte Ankunft: $arrival\n\nGoogle Maps übernimmt über seinen dokumentierten App-Link keine Ankunftszeit. Wähle dort ‘Ankunft bis’ und trage diese Zeit ein. Start und Ziel werden übergeben.")
                    val dialog=AlertDialog.Builder(this@TrafficRecalculateActivity)
                        .setTitle(tr(settings.language,"Recalculate with traffic","Mit Verkehr neu berechnen"))
                        .setMessage(text)
                        .setPositiveButton(tr(settings.language,"Open Google Maps","Google Maps öffnen")) {_,_->openMaps(drive)}
                        .setNeutralButton(tr(settings.language,"Copy arrival time","Ankunftszeit kopieren"),null)
                        .setNegativeButton(android.R.string.cancel){_,_->finish()}
                        .setOnCancelListener {finish()}.create()
                    dialog.setOnShowListener {
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Arrival",arrival))
                        }
                    }
                    dialog.show()
                }
            }catch(e:CancellationException){throw e}catch(_:Exception) {
                Toast.makeText(this@TrafficRecalculateActivity,"Drive Time Notifier: unable to open journey / Fahrt nicht verfügbar",Toast.LENGTH_LONG).show();finish()
            }
        }
    }
    private fun openMaps(d:WatchedDrive) {
        val url=TrafficRecalculationGate.mapsUrl(d.origin,d.destination)
        if(url.length>2048) {
            Toast.makeText(this,"Address too long / Adresse zu lang",Toast.LENGTH_LONG).show();finish();return
        }
        val view=Intent(Intent.ACTION_VIEW,Uri.parse(url))
        try {startActivity(Intent(view).setPackage("com.google.android.apps.maps"))}
        catch(_:ActivityNotFoundException) {
            // Select a browser, so our own Maps-link share handler cannot intercept the fallback.
            view.selector=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
            try {startActivity(view)}catch(_:ActivityNotFoundException) {
                Toast.makeText(this,"No maps app or browser / Keine Karten-App oder Browser",Toast.LENGTH_LONG).show()
            }
        }
        finish()
    }
}

/** A public MainActivity extra alone must never authorize automatic network requests. */
object TrafficRecalculationGate {
    private val tokens=mutableMapOf<String,Long>()
    @Synchronized fun issue():String {
        tokens.entries.removeAll {it.value<System.currentTimeMillis()-60000}
        if(tokens.size>=8)tokens.clear()
        return UUID.randomUUID().toString().also {tokens[it]=System.currentTimeMillis()}
    }
    @Synchronized fun consume(token:String?):Boolean {
        val issued=tokens.remove(token)?:return false
        return System.currentTimeMillis()-issued in 0L..60000L
    }
    fun mapsUrl(origin:String,destination:String):String {
        fun encode(s:String)=java.net.URLEncoder.encode(s,"UTF-8")
        return "https://www.google.com/maps/dir/?api=1&travelmode=driving&origin=${encode(origin)}&destination=${encode(destination)}"
    }
}
