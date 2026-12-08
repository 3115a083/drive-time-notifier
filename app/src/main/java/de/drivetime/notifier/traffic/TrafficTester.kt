package de.drivetime.notifier.traffic

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.ui.tr
import kotlinx.coroutines.*

internal const val TEST_DRIVE = "debug-autobahn-preview"

internal fun testAssessment(incidents:List<TrafficIncident>):Pair<TrafficIncident,TrafficAssessment>? {
    val incident=incidents.filter { (it.congestion || it.blocked) && it.points.size in 2..2000 }
        .maxByOrNull { it.delayMinutes ?: 0 } ?: return null
    val assessment=TrafficPolicy.assess(incident.points,incidents)
    return if(assessment.significant(0,0,1)) incident to assessment else null
}

@Composable
internal fun TrafficTester(language:AppLanguage, warnings:suspend (String)->List<TrafficIncident> = { road -> AutobahnClient().warnings(road) }) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    fun runTest() {
        if(busy)return
        busy=true
        result=tr(language,"Creating a fictional drive and checking live reports…","Fiktive Fahrt wird angelegt, aktuelle Meldungen werden geprüft …")
        scope.launch {
            try {
                val now=System.currentTimeMillis()
                val trip=WatchedDrive(TEST_DRIVE,origin="",destination="",departure=now+3600000,arrival=now+7200000,
                    baselineMinutes=0,bufferMinutes=0,polyline="")
                var answered=0
                val match=withTimeoutOrNull(45000) {
                    for(road in listOf("A3","A1","A7")) {
                        val reports=try { warnings(road) } catch(e:CancellationException){throw e}
                            catch(_:Exception){continue}
                        answered++
                        val found=withContext(Dispatchers.Default){testAssessment(reports)}
                        if(found!=null)return@withTimeoutOrNull found
                    }
                    null
                }
                if(match==null) {
                    result=if(answered==3) tr(language,"No matching current jam on A3, A1 or A7.","Aktuell kein geeigneter Stau auf A3, A1 oder A7.")
                        else tr(language,"Live check incomplete. No test warning sent.","Live-Abfrage unvollständig. Keine Testwarnung gesendet.")
                } else {
                    val (incident,assessment)=match
                    fun coords(p:RoadPoint)="${p.lat}, ${p.lon}"
                    val d=trip.copy(origin=coords(incident.points.first()),destination=coords(incident.points.last()))
                    val text=TrafficNotifications.message(language,d,assessment)
                    TrafficNotifications.show(context,language,d,text)
                    result=if(TrafficNotifications.allowed(context)) tr(language,"Test notification sent.","Testwarnung gesendet.")+"\n"+text
                        else tr(language,"Notification blocked in Android settings.","Benachrichtigung in den Android-Einstellungen blockiert.")+"\n"+text
                }
            }catch(e:CancellationException){throw e}catch(_:Exception) {
                result=tr(language,"Live test failed.","Live-Test fehlgeschlagen.")
            }finally {busy=false}
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)runTest() else result=tr(language,"Notification permission required.","Benachrichtigungsberechtigung erforderlich.")
    }
    TextButton(enabled=!busy,onClick={
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(context,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS) else runTest()
    }) {Text(tr(language,"Traffic alert tester","Stau-Tester"))}
    if(result.isNotEmpty())Text(result)
}
