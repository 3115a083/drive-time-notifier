package de.drivetime.notifier.traffic

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import de.drivetime.notifier.data.AppLanguage
import de.drivetime.notifier.routing.PolylineDecoder
import de.drivetime.notifier.ui.tr
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.Overlay
import kotlinx.coroutines.*
import kotlin.math.*

private val regions=setOf("deutschland","germany","bundesrepublik deutschland","nordrhein westfalen","north rhine westphalia",
    "baden württemberg","bayern","bavaria","berlin","brandenburg","bremen","hamburg","hessen","hesse","mecklenburg vorpommern",
    "niedersachsen","lower saxony","rheinland pfalz","saarland","sachsen","sachsen anhalt","schleswig holstein","thüringen")
internal fun shortAddress(raw:String):String {
    val parts=raw.split(Regex("[,;\\n]")).map {it.trim()}.filter {it.isNotBlank()}
    val kept=parts.filterIndexed {i,v-> i==0 || v.lowercase().replace('-',' ') !in regions ||
        (v.lowercase() in setOf("berlin","hamburg","bremen") && parts.getOrNull(i-1)?.contains(Regex("\\b[0-9]{5}\\b"))==true)}
        .distinct().toMutableList()
    val zip=kept.indexOfFirst {it.matches(Regex("[0-9]{5}(?:\\s+.*)?"))}
    if(zip>=0) {
        val city=if(kept[zip].length==5)listOfNotNull(kept[zip],kept.getOrNull(zip+1)).joinToString(" ") else kept[zip]
        val before=kept.take(zip)
        val street=if(before.lastOrNull()?.matches(Regex("[0-9]+[a-zA-Z]?(?:[-/][0-9]+)?"))==true)before.takeLast(2).joinToString(" ") else before.lastOrNull()
        return listOfNotNull(street,city).joinToString(", ")
    }
    return kept.joinToString(", ").ifBlank {raw}
}

internal data class MappedRun(val road:String,val points:List<RoadPoint>,val startKm:Double?,val endKm:Double?)
internal fun orderedRuns(route:List<RoadPoint>,sections:List<MotorwaySection>):List<MappedRun> {
    val index=runCatching {RouteIndex(route)}.getOrNull()
    data class Edge(val road:String,val a:RoadPoint,val b:RoadPoint,val pos:Double?,val length:Double)
    val edges=sections.flatMap {s->s.points.zipWithNext().map {(a,b)->
        val mid=RoadPoint((a.lat+b.lat)/2,(a.lon+b.lon)/2)
        val len=hypot(a.x-b.x,a.y-b.y)
        Edge(s.road,a,b,index?.match(mid,b,80.0)?.position?.minus(len/2)?.coerceAtLeast(0.0),len)
    }}.distinct().sortedWith(compareBy({it.road},{it.pos?:Double.MAX_VALUE}))
    val runs=mutableListOf<MappedRun>()
    var line=mutableListOf<RoadPoint>();var first:Edge?=null;var last:Edge?=null
    fun finish(){val f=first?:return;val l=last?:return;runs+=MappedRun(f.road,line,f.pos?.div(1000),l.pos?.plus(l.length)?.div(1000))}
    for(e in edges){
        if(last?.road!=e.road || last?.b!=e.a) {finish();first=e;line=mutableListOf(e.a)}
        line+=e.b;last=e
    }
    finish();return runs.sortedBy {it.startKm?:Double.MAX_VALUE}
}
internal val roadColors=listOf(0xffbb4812.toInt(),0xff007e72.toInt(),0xff7545ac.toInt(),0xff1261ac.toInt())
internal fun colorFor(road:String)=roadColors[(road.drop(1).toIntOrNull()?:0)%roadColors.size]
internal data class JourneyGeometry(val route:List<RoadPoint>,val runs:List<MappedRun>)
@Composable
internal fun journeyGeometry(d:WatchedDrive):JourneyGeometry? {
    return produceState<JourneyGeometry?>(null,d.polyline,d.sections) {
        value=withContext(Dispatchers.Default){
            val points=runCatching {PolylineDecoder.decode(d.polyline).map {RoadPoint(it.latitude,it.longitude)}}.getOrDefault(emptyList())
            JourneyGeometry(points,orderedRuns(points,d.sections))
        }
    }.value
}
@Composable
internal fun JourneyMap(g:JourneyGeometry,l:AppLanguage) {
    if(g.route.size<2){Text(tr(l,"No saved route geometry.","Kein gespeicherter Streckenverlauf."));return}
    val c=LocalContext.current
    val map=remember(g){
        de.drivetime.notifier.ui.GestureMap(c).apply {
            setUseDataConnection(false);setMultiTouchControls(true)
            val density=resources.displayMetrics.density
            fun line(points:List<RoadPoint>,color:Int,dp:Float) {
                overlays.add(Polyline().apply {setPoints(points.map {GeoPoint(it.lat,it.lon)})
                    outlinePaint.color=color;outlinePaint.strokeWidth=dp*density})
            }
            line(g.route,0xff637889.toInt(),2f)
            g.runs.forEach {line(it.points,colorFor(it.road),3.5f)}
            // A single screen-sized chevron stays small at every zoom level.
            val path=g.runs.maxByOrNull {it.points.size}?.points?:g.route
            val i=(path.size-1)/2;val a=path[i];val b=path[i+1]
            overlays.add(object:Overlay(){
                override fun draw(canvas:android.graphics.Canvas,view:MapView,shadow:Boolean) {
                    if(shadow)return
                    val p=view.projection.toPixels(GeoPoint(a.lat,a.lon),null)
                    val q=view.projection.toPixels(GeoPoint(b.lat,b.lon),null)
                    val angle=Math.toDegrees(atan2((a.y-b.y),(b.x-a.x))).toFloat()
                    canvas.save();canvas.translate((p.x+q.x)/2f,(p.y+q.y)/2f);canvas.rotate(angle)
                    val k=4*density
                    val shape=android.graphics.Path().apply {moveTo(-k,-k);lineTo(k,0f);lineTo(-k,k)}
                    val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {style=android.graphics.Paint.Style.STROKE;strokeWidth=3*density;color=android.graphics.Color.WHITE}
                    canvas.drawPath(shape,paint);paint.strokeWidth=1.5f*density;paint.color=android.graphics.Color.BLACK;canvas.drawPath(shape,paint);canvas.restore()
                }
            })
            val bounds=org.osmdroid.util.BoundingBox.fromGeoPoints(g.route.map {GeoPoint(it.lat,it.lon)})
            addOnLayoutChangeListener(object:android.view.View.OnLayoutChangeListener{
                override fun onLayoutChange(v:android.view.View,left:Int,top:Int,right:Int,bottom:Int,ol:Int,ot:Int,orr:Int,ob:Int) {
                    if(right>left && bottom>top){removeOnLayoutChangeListener(this);post {zoomToBoundingBox(bounds,false,(20*density).toInt())}}
                }
            })
            contentDescription=tr(l,"Route with highlighted motorway sections","Route mit markierten Autobahnabschnitten")
        }
    }
    DisposableEffect(map){map.onResume();onDispose{map.onPause();map.onDetach()}}
    key(map){AndroidView(factory={map},modifier=Modifier.fillMaxWidth().height(208.dp).clipToBounds())}
}
