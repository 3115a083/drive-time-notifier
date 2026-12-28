package de.drivetime.notifier.traffic

import java.io.ByteArrayInputStream
import java.time.OffsetDateTime
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import kotlin.math.*

internal enum class WeatherHazard(val de:String,val en:String) {
    ICE("Glätte","Icy roads"), FROST("Frost","Frost"), SNOW("Schneefall","Snow"), RAIN("Starker Regen","Heavy rain");
    companion object {
        fun from(event:String):WeatherHazard? {
            val name=event.uppercase()
            return when {
                "GLÄTTE" in name || "GLATTEIS" in name || "EISREGEN" in name -> ICE
                "SCHNEE" in name -> SNOW
                "FROST" in name -> FROST
                "STARKREGEN" in name || "DAUERREGEN" in name || "STARKER REGEN" in name -> RAIN
                else -> null
            }
        }
    }
}

// Index polygon edges by latitude. CAP coordinates are latitude,longitude.
internal class WarningRing(points:List<RoadPoint>) {
    private val rows=mutableMapOf<Int,MutableList<Pair<RoadPoint,RoadPoint>>>()
    private fun row(lat:Double)=floor(lat*20).toInt()
    init {
        require(points.size in 3..120000)
        var entries=0
        points.forEachIndexed { i,a->
            val b=points[(i+1)%points.size]
            val edge=a to b
            for(r in row(min(a.lat,b.lat))..row(max(a.lat,b.lat))) {
                require(++entries<=500000)
                rows.getOrPut(r){mutableListOf()}.add(edge)
            }
        }
    }
    fun contains(p:RoadPoint):Boolean {
        var inside=false
        for((a,b) in rows[row(p.lat)].orEmpty()) {
            if((a.lat>p.lat)!=(b.lat>p.lat) &&
                p.lon < (b.lon-a.lon)*(p.lat-a.lat)/(b.lat-a.lat)+a.lon)inside=!inside
        }
        return inside
    }
}

internal data class WarningArea(val outer:WarningRing,val exclusions:List<WarningRing>)
internal data class RouteWarning(val hazard:WeatherHazard,val onset:Long,val expires:Long,val areas:List<WarningArea>)

internal object WeatherAlerts {
    private fun Element.children(tag:String):List<Element> {
        val nodes=getElementsByTagNameNS("*",tag)
        return List(nodes.length){nodes.item(it) as Element}
    }
    private fun Element.value(tag:String)=children(tag).firstOrNull()?.textContent?.trim().orEmpty()
    private fun ring(raw:String)=WarningRing(raw.trim().split(Regex("\\s+")).map {
        RoadPoint(it.substringBefore(',').toDouble(),it.substringAfter(',').toDouble())
    })
    fun parse(bytes:ByteArray):List<RouteWarning> {
        val parser=DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware=true
            isExpandEntityReferences=false
        }.newDocumentBuilder()
        val warnings=mutableListOf<RouteWarning>()
        var count=0
        var remaining=24L*1024*1024
        ZipInputStream(ByteArrayInputStream(bytes)).use {zip->
            while(true){
                val file=zip.nextEntry?:break
                require(++count<=2000 && file.name.endsWith(".xml",true))
                val output=java.io.ByteArrayOutputStream()
                val chunk=ByteArray(8192)
                while(true){
                    val n=zip.read(chunk)
                    if(n<0)break
                    remaining-=n
                    require(remaining>=0 && output.size()+n<=8388608)
                    output.write(chunk,0,n)
                }
                val xml=output.toString("UTF-8")
                require(!xml.contains("<!DOCTYPE",true) && !xml.contains("<!ENTITY",true))
                val root=parser.parse(org.xml.sax.InputSource(xml.reader())).documentElement
                require(root.localName=="alert" && root.namespaceURI=="urn:oasis:names:tc:emergency:cap:1.2")
                if(root.value("status")!="Actual" || root.value("msgType") !in setOf("Alert","Update"))continue
                for(info in root.children("info")){
                    val hazard=WeatherHazard.from(info.value("event"))?:continue
                    val start=info.value("onset").ifEmpty {info.value("effective")}.ifEmpty {root.value("sent")}
                    val areas=info.children("area").flatMap {area->
                        val holes=area.children("geocode").filter {it.value("valueName")=="EXCLUDE_POLYGON"}
                            .map {ring(it.value("value"))}
                        area.children("polygon").map {WarningArea(ring(it.textContent),holes)}
                    }
                    if(areas.isNotEmpty())warnings+=RouteWarning(hazard,OffsetDateTime.parse(start).toInstant().toEpochMilli(),
                        OffsetDateTime.parse(info.value("expires")).toInstant().toEpochMilli(),areas)
                }
            }
        }
        require(count>0 || bytes.take(4)==listOf<Byte>(80,75,5,6))
        return warnings
    }

    fun match(route:List<RoadPoint>,departure:Long,duration:Long,alerts:List<RouteWarning>):Set<WeatherHazard>{
        require(route.size in 2..40000 && duration>0)
        val lengths=route.zipWithNext {a,b->hypot(a.x-b.x,a.y-b.y)}
        val total=lengths.sum()
        require(total in 1.0..5000000.0)
        val result=linkedSetOf<WeatherHazard>()
        val relevant=alerts.filter {it.expires>departure && it.onset<=departure+duration}
        var distance=0.0
        for((i,len) in lengths.withIndex()){
            val a=route[i];val b=route[i+1]
            val steps=max(1,ceil(len/100).toInt())
            for(j in (if(i==0)0 else 1)..steps){
                val f=j.toDouble()/steps
                val at=departure+((distance+len*f)/total*duration).toLong()
                val point=RoadPoint(a.lat+(b.lat-a.lat)*f,a.lon+(b.lon-a.lon)*f)
                for(alert in relevant){
                    if(alert.hazard in result || at !in alert.onset until alert.expires)continue
                    if(alert.areas.any {area->area.outer.contains(point) && area.exclusions.none {it.contains(point)}})
                        result.add(alert.hazard)
                }
            }
            distance+=len
        }
        return result
    }
}
